package offlinepoker

import offlinepoker.engine.BotLevel
import offlinepoker.engine.Seven
import offlinepoker.engine.SevenBot
import offlinepoker.engine.SevenCard
import offlinepoker.engine.SevenCard.Kind
import offlinepoker.server.Casino
import offlinepoker.server.GameType
import offlinepoker.server.Settings
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SevenTest {
    private fun numbers(vararg values: Int) = values.map { SevenCard(Kind.NUMBER, it) }

    @Test
    fun decksAreComplete() {
        assertEquals(94, Seven.deck(false).size)
        assertEquals(79, Seven.deck(false).count { it.isNumber })
        val revenge = Seven.deck(true)
        assertEquals(108, revenge.size)
        assertEquals(listOf(1, 7, 13), listOf(0, 7, 13).map { value -> revenge.count { it.isNumber && it.value == value } })
        assertEquals(listOf(6, 10), listOf(revenge.count { it.isModifier }, revenge.count { it.isAction }))
    }

    @Test
    fun handsAreCounted() {
        assertEquals(2 * 15 + 4, Seven.score(numbers(12, 3) + SevenCard(Kind.PLUS, 4) + SevenCard(Kind.TIMES), false))
        assertEquals(21 + 15, Seven.score(numbers(0, 1, 2, 3, 4, 5, 6), true))
        assertEquals(0, Seven.score(numbers(0, 12, 11), true))
        assertEquals(12, Seven.score(numbers(0, 12), false))
        assertEquals(7 - 4, Seven.score(numbers(12, 3) + SevenCard(Kind.HALF) + SevenCard(Kind.MINUS, 4), true))
        assertEquals(0, Seven.score(numbers(1) + SevenCard(Kind.MINUS, 10), true))
        val lucky = SevenCard(Kind.LUCKY, 13)
        assertEquals(listOf(true, false, false, true), listOf(
            numbers(13, 13), numbers(13) + lucky, numbers(12, 13), numbers(13, 13) + lucky,
        ).map(Seven::hasDouble))
    }

    /** Plays a game between bots, and checks that no card is ever lost. */
    private fun play(revenge: Boolean, levels: List<BotLevel>, random: Random, seen: MutableSet<Any>): Seven {
        val game = Seven(levels.size, revenge, 200, random)
        var steps = 0
        while (!game.over) {
            assertTrue(steps++ < 20_000)
            val seat = game.decider
            when {
                game.roundOver -> {
                    for (i in levels.indices) if (game.status[i] != Seven.Status.BUSTED) assertTrue(!Seven.hasDouble(game.hands[i]))
                    game.nextRound()
                }
                game.busy -> game.step()
                game.toUse != null -> game.use(seat, SevenBot.choose(game, levels[seat], random))
                SevenBot.hits(game, seat, levels[seat], random) -> game.hit(seat)
                else -> game.stay(seat)
            }
            game.last?.let { seen += it.effect; if (it.effect == Seven.Effect.USED) seen += it.card.kind }
            assertTrue(game.hands.sumOf { it.size } + game.cardsLeft <= if (revenge) 108 else 94)
        }
        return game
    }

    @Test
    fun gamesEndAndBotsPlayWell() {
        for (revenge in listOf(false, true)) {
            val random = Random(5)
            val seen = mutableSetOf<Any>()
            var rounds = 0
            val wins = (0 until 400).count { i ->
                val strong = i % 2
                val game = play(revenge, List(2) { if (it == strong) BotLevel.HARD else BotLevel.EASY }, random, seen)
                rounds += game.round
                game.totals.indexOfFirst { it == game.totals.max() } == strong
            }
            repeat(60) { play(revenge, List(3 + it % 6) { BotLevel.NORMAL }, random, seen) }
            println("Seven, revenge $revenge: hard beats easy $wins/400, ${rounds / 400.0} rounds, $seen")
            assertTrue(wins > 215)
            val kinds = if (revenge) listOf(Kind.FOUR, Kind.MORE, Kind.SWAP, Kind.STEAL, Kind.DISCARD, Kind.MINUS, Kind.HALF) else listOf(Kind.FREEZE, Kind.THREE, Kind.SECOND)
            assertTrue(seen.containsAll(kinds + listOf(Seven.Effect.BUST, Seven.Effect.SEVEN)))
        }
    }

    /** What is hidden in the deck must not change what bots do, apart from the cards that are left. */
    @Test
    fun botsDoNotKnowTheOrderOfTheDeck() {
        val game = Seven(3, true, 200, Random(1))
        assertEquals(game.unseen, game.unseen.sortedWith(compareBy({ it.kind }, { it.value })))
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun gamesGoToTheLog() {
        var time = 1_000_000L
        val casino = Casino("key", { time })
        val token = casino.join("Ana")
        fun state() = casino.awaitState(token, null, 0, 0)
        fun entries() = casino.sessionLog()["entries"] as List<Map<String, Any?>>
        fun lines(i: Int) = entries()[i]["lines"] as List<Map<String, Any?>>
        casino.openCasino(Settings())
        casino.openTable(GameType.SEVEN_REVENGE, mapOf("target" to "100")::get)
        var steps = 0
        while (state()["phase"] != "RESULT") {
            assertTrue(steps++ < 5000)
            time += 2500
            casino.tick()
            if (state()["phase"] == "ROUND") casino.next(token)
            else if (state()["actions"] != null) casino.skipTurn(mapOf("turn" to state()["turn"].toString())::get)
        }
        assertEquals(1, entries().size)
        assertEquals(1, lines(0).count { it["won"] == true })
        assertEquals((state()["totals"] as List<Int>).sortedDescending(), lines(0).map { it["score"] })
        casino.backToHall()

        // A draw has no winner, and a second game at the same table has its own entry.
        casino.openTable(GameType.CONNECT_FOUR)
        fun resign() = casino.act(token, mapOf("turn" to state()["turn"].toString(), "type" to "RESIGN")::get)
        casino.backToHall()
        casino.openTable(GameType.CONNECT_FOUR, mapOf("first" to state()["you"].toString())::get)
        resign()
        casino.next(token)
        assertEquals(2, entries().size)
        resign()
        assertEquals(3, entries().size)
        assertEquals(listOf("bot", "Ana"), lines(0).map { if (it["bot"] == null) it["name"] else "bot" })
        casino.backToHall()
        assertEquals(3, entries().size)
    }
}
