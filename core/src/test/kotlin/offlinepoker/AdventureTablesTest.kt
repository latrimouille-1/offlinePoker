package offlinepoker

import offlinepoker.engine.BotLevel
import offlinepoker.engine.HeroBot
import offlinepoker.engine.Heroes
import offlinepoker.engine.StarBot
import offlinepoker.engine.StarCard
import offlinepoker.engine.Stars
import offlinepoker.engine.ToyBot
import offlinepoker.engine.Toys
import offlinepoker.server.Casino
import offlinepoker.server.GameType
import offlinepoker.server.Settings
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@Suppress("UNCHECKED_CAST")
class AdventureTablesTest {
    private var time = 0L
    private val casino = Casino("key", { time })
    private val ana = casino.join("Ana")
    private val bob = casino.join("Bob")
    private fun state(token: String) = casino.awaitState(token, null, 0, 0)

    private fun open(game: GameType) {
        casino.openCasino(Settings())
        val options = mapOf("first" to state(ana)["you"].toString(), "second" to state(bob)["you"].toString(), "team" to "4")
        casino.openTable(game, options::get)
    }

    /** Plays until the end, where the host skips everyone's turn and [look] sees every step. */
    private fun finish(game: GameType, look: () -> Unit = {}) {
        open(game)
        var steps = 0
        while (state(ana)["phase"] != "RESULT") {
            assertTrue(steps++ < 6000, "$game does not end")
            time += 2500
            casino.tick()
            look()
            val state = state(ana)
            if (state["phase"] != "RESULT" && (state["actions"] ?: state(bob)["actions"]) != null) casino.skipTurn(mapOf("turn" to state["turn"].toString())::get)
        }
        val entries = casino.sessionLog()["entries"] as List<Map<String, Any?>>
        assertEquals(1, entries.size)
        assertEquals(game, entries[0]["game"])
        casino.next(ana)
        assertTrue(state(ana)["phase"] != "RESULT")
    }

    @Test fun valleyTable() = finish(GameType.VALLEY) { assertTrue("missionCounts" in state(ana)) }

    @Test fun starsTable() = finish(GameType.STARS) {
        val sizes = state(bob)["handSizes"] as List<Int>
        assertEquals(sizes[(state(bob)["seats"] as List<*>).indexOf(state(bob)["you"])], (state(bob)["hand"] as List<*>).size)
    }

    @Test fun toysTable() = finish(GameType.TOYS) { assertEquals((state(ana)["racks"] as List<Int>)[0], (state(ana)["rack"] as List<*>).size) }

    @Test fun ruinsTable() = finish(GameType.RUINS) {
        val rooms = state(ana)["rooms"] as List<Map<String, Any?>?>
        for (monster in state(ana)["monsters"] as List<List<Any>>) {
            assertTrue((monster[1] as Int) in rooms.indices)
        }
    }

    @Test fun hordeTable() = finish(GameType.HORDE)

    @Test
    fun companyHidesHandsAndAnswers() {
        casino.addBots(2)
        open(GameType.HEROES)
        var answered = 0
        repeat(3000) {
            if (state(ana)["phase"] == "RESULT") return@repeat
            time += 400
            casino.tick()
            for (token in listOf(ana, bob)) {
                val state = state(token)
                val mine = (state["seats"] as List<*>).indexOf(state["you"])
                // Only one's own hand is sent, and whether others could answer stays secret.
                assertEquals(((state["companies"] as List<Map<String, Any?>>)[mine]["cards"]), (state["hand"] as List<*>).size)
                fun act(vararg params: Pair<String, String>) = casino.act(token, (params.toMap() + ("turn" to state["turn"].toString()))::get)
                if (state["answer"] == true) {
                    answered++
                    assertTrue("answers" !in state)
                    act("type" to "PASS")
                    assertEquals(false, state(token)["answer"])
                    assertEquals(state["turn"], state(token)["turn"])
                } else if (state["actions"] != null) act("type" to if ((state["actionsLeft"] as Int) > 0) "DRAW" else "END")
            }
        }
        assertEquals("RESULT", state(ana)["phase"])
        assertTrue(answered > 0)
    }

    @Test
    fun hiddenRoomsAreNotSent() {
        open(GameType.RUINS)
        val state = state(ana)
        val rooms = state["rooms"] as List<Map<String, Any?>?>
        assertEquals(1, rooms.count { it != null })
        assertEquals(emptyList<Any>(), state["monsters"])
        assertNotNull(state["party"])
    }

    /** The bots must do the same whatever the others hold. */
    @Test
    fun botsDoNotKnowTheHandsOfTheOthers() {
        for (seed in 1L..300L) {
            val toys = List(2) { Toys(Random(seed)) }
            toys[1].racks[1 - toys[1].turn].let { rack -> repeat(rack.size) { rack[it] = Toys.Toy.DINOSAUR } }
            val moves = toys.map { ToyBot.choose(it, BotLevel.HARD, Random(1)) }
            assertEquals(moves[0], moves[1])

            val stars = List(2) { Stars(3, Random(seed)) }
            stars[1].sides.forEachIndexed { i, side -> if (i != stars[1].current) repeat(side.hand.size) { side.hand[it] = StarCard.AMARU } }
            val turns = stars.map { game ->
                val random = Random(2)
                val seat = game.side
                while (StarBot.act(game, BotLevel.HARD, random)) Unit
                Triple(seat.discard.toList(), game.gold, game.sides.map { it.life })
            }
            assertEquals(turns[0], turns[1])

            val heroes = List(2) { Heroes(4, Random(seed)) }
            heroes[1].seats.forEachIndexed { i, seat -> if (i != heroes[1].current) repeat(seat.hand.size) { seat.hand[it] = Heroes.Card(Heroes.Kind.CHALLENGE) } }
            val played = heroes.map { game ->
                val hand = game.seat.hand.toList()
                HeroBot.act(game, BotLevel.HARD, Random(3))
                Triple(game.played?.card, game.actions, hand)
            }
            assertEquals(played[0].first, played[1].first)
            assertEquals(played[0].second, played[1].second)
        }
    }
}
