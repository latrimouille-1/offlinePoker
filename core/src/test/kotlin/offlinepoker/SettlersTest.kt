package offlinepoker

import offlinepoker.engine.BotLevel
import offlinepoker.engine.IllegalMoveException
import offlinepoker.engine.Island
import offlinepoker.engine.Settlers
import offlinepoker.engine.Settlers.Move
import offlinepoker.engine.Settlers.Phase
import offlinepoker.engine.SettlersBot
import offlinepoker.server.Casino
import offlinepoker.server.GameType
import offlinepoker.server.Settings
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

@Suppress("UNCHECKED_CAST")
class SettlersTest {
    private fun play(game: Settlers, random: Random, levels: (Int) -> BotLevel = { BotLevel.NORMAL }, until: (Settlers) -> Boolean) {
        var steps = 0
        while (!until(game)) {
            assertTrue(steps++ < 20_000, "the game does not end")
            val seat = game.waited[0]
            game.play(seat, SettlersBot.choose(game, seat, levels(seat), random))
        }
    }

    private fun describe(move: Move) = "${move.type} ${move.a} ${move.b} ${move.give?.toList()} ${move.get?.toList()}"

    @Test
    fun theIslandHasTheRightShape() {
        assertEquals(listOf(19, 54, 72, 30), listOf(Island.hexes.size, Island.corners.size, Island.edges.size, Island.coast.size))
        assertTrue(Island.coast.indices.all { i ->
            val (a, b) = Island.edges[Island.coast[i]] to Island.edges[Island.coast[(i + 1) % 30]]
            a.toList().intersect(b.toList().toSet()).size == 1
        })
        val game = Settlers(4, Random(1))
        assertEquals(18, game.numbers.count { it > 0 })
        assertEquals(9, game.ports.size)
        assertEquals(18, game.ports.flatMap { Island.edges[it.first].toList() }.toSet().size)
    }

    @Test
    fun gamesKeepTheRules() {
        val random = Random(4)
        val turns = List(60) { round ->
            val game = Settlers(3 + round % 2, random)
            play(game, random) {
                for (resource in 0..4) assertTrue(it.inBank(resource) in 0..19 && it.hands.all { hand -> hand[resource] >= 0 })
                for (corner in it.villages.indices) if (it.villages[corner] >= 0) assertTrue(Island.neighbors(corner).all { next -> it.villages[next] < 0 })
                it.phase == Phase.OVER
            }
            assertTrue(game.points(game.winner) >= 10)
            assertTrue((0 until game.players).all { game.roadsLeft(it) >= 0 && game.villagesLeft(it) >= 0 && game.townsLeft(it) >= 0 })
            game.turns
        }
        println("Settlers, turns per game: ${turns.average()} on average, ${turns.max()} at most")
    }

    @Test
    fun hardBotsWinMoreOften() {
        val random = Random(8)
        val won = (0 until 150).count { round ->
            val game = Settlers(3, random)
            play(game, random, { if (it == round % 3) BotLevel.HARD else BotLevel.EASY }) { it.phase == Phase.OVER }
            game.winner == round % 3
        }
        println("Settlers, a hard bot wins $won of 150 games against two easy ones")
        assertTrue(won > 65)
    }

    /** The choices of a bot are the same whatever the others hold, as long as they hold as many cards. */
    @Test
    fun botsNeverKnowTheHandsOfTheOthers() {
        var compared = 0
        for (seed in 1L..12L) {
            val random = Random(seed)
            val game = Settlers(4, random)
            for (step in 0 until 400) {
                if (game.phase == Phase.OVER) break
                val seat = game.waited[0]
                val before = describe(SettlersBot.choose(game, seat, BotLevel.HARD, Random(step.toLong())))
                // The bank must stay the same too, since its piles are in sight.
                val others = (0 until 4).filter { it != seat }
                val hands = others.associateWith { game.hands[it].copyOf() }
                val cards = others.associateWith { game.cards[it].toList() }
                for (a in 0..3) {
                    val (one, two) = others.shuffled(Random(step + a.toLong()))
                    val x = (0..4).firstOrNull { game.hands[one][it] > 0 } ?: continue
                    val y = (0..4).lastOrNull { game.hands[two][it] > 0 } ?: continue
                    game.hands[one][x]--
                    game.hands[two][x]++
                    game.hands[two][y]--
                    game.hands[one][y]++
                }
                for (other in others) if (game.cards[other].isNotEmpty()) game.cards[other][0] = Settlers.Card.POINT
                assertEquals(before, describe(SettlersBot.choose(game, seat, BotLevel.HARD, Random(step.toLong()))))
                compared++
                for (other in others) {
                    hands.getValue(other).copyInto(game.hands[other])
                    game.cards[other].clear()
                    game.cards[other] += cards.getValue(other)
                }
                game.play(seat, SettlersBot.choose(game, seat, BotLevel.HARD, random))
            }
        }
        assertTrue(compared > 2000)
    }

    @Test
    fun tradesAndRoads() {
        val random = Random(3)
        val game = Settlers(3, random)
        play(game, random) { it.phase == Phase.MAIN }
        val me = game.actor
        val other = (me + 1) % 3
        for (hand in game.hands) hand.fill(0)
        game.hands[me][0] = 4
        game.hands[other][4] = 1
        fun refused(seat: Int, move: Move) = assertFailsWith<IllegalMoveException> { game.play(seat, move) }
        refused(me, Move("OFFER", give = intArrayOf(5, 0, 0, 0, 0), get = intArrayOf(0, 0, 0, 0, 1)))
        refused(me, Move("OFFER", give = intArrayOf(1, 0, 0, 0, 0), get = intArrayOf(1, 0, 0, 0, 0)))
        game.play(me, Move("OFFER", give = intArrayOf(2, 0, 0, 0, 0), get = intArrayOf(0, 0, 0, 0, 1)))
        refused(me, Move("END"))
        refused(me, Move("TRADE", other))
        refused((me + 2) % 3, Move("ANSWER", 1))
        game.play((me + 2) % 3, Move("ANSWER", 0))
        game.play(other, Move("ANSWER", 1))
        game.play(me, Move("TRADE", other))
        assertEquals(listOf(2, 0, 0, 0, 1), game.hands[me].toList())
        refused(me, Move("BANK", 0, 1))
        game.hands[me][0] = 20
        game.hands[me][1] = 10
        while (game.longestRoad != me) {
            val length = game.roadLength(me)
            val edge = game.roadSpots(me).firstOrNull { edge ->
                game.roads[edge] = me
                (game.roadLength(me) > length).also { game.roads[edge] = -1 }
            } ?: break
            game.play(me, Move("ROAD", edge))
        }
        assertEquals(game.roadLength(me) >= 5, game.longestRoad == me)
    }

    @Test
    fun handsStaySecretAtTheTable() {
        var time = 1_000_000L
        val casino = Casino("key", { time })
        val token = casino.join("Ana")
        casino.addBots(3)
        casino.openCasino(Settings())
        casino.openTable(GameType.SETTLERS)
        var played = 0
        for (i in 0 until 40_000) {
            val state = casino.awaitState(token, null, 0, 0)
            if (state["phase"] == "RESULT") break
            val outside = casino.awaitState(null, null, 0, 0)
            assertNull(outside["hand"])
            assertNull(outside["cards"])
            assertEquals((state["hand"] as List<Int>).sum(), (state["seats"] as List<Map<String, Any?>>).first { it["id"] == state["you"] }["hand"])
            // Someone who never does anything else than let the host skip the turn.
            if (state["actions"] != null) {
                casino.skipTurn(mapOf("turn" to state["turn"].toString())::get)
                played++
            }
            time += 250
            casino.tick()
        }
        assertEquals("RESULT", casino.awaitState(null, null, 0, 0)["phase"])
        assertTrue(played > 20)
    }
}
