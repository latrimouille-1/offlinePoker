package offlinepoker

import offlinepoker.engine.BotLevel
import offlinepoker.server.Casino
import offlinepoker.server.GameException
import offlinepoker.server.GameType
import offlinepoker.server.Settings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@Suppress("UNCHECKED_CAST")
class TarotTableTest {
    private var time = 1_000_000L
    private val casino = Casino("key", { time })
    private val settings = Settings(botLevel = BotLevel.EASY)

    private fun state(token: String? = null) = casino.awaitState(token, null, 0, 0)
    private fun players(token: String? = null) = state(token)["players"] as List<Map<String, Any?>>
    private fun phase() = state()["phase"].toString()
    private fun seated() = players().filter { it["seated"] == true }

    private fun open(players: Int) = casino.openTable(GameType.TAROT, mapOf("tarotPlayers" to "$players")::get)

    /** Plays for everyone who is present with the first move offered, until the deal is over. */
    private fun playDeal(tokens: List<String>, eachStep: (Map<String, Any?>) -> Unit = {}) {
        repeat(3000) {
            if (phase() == "RESULT") return
            for (token in tokens) {
                val s = state(token)
                eachStep(s)
                val actions = s["actions"] as Map<String, Any?>? ?: continue
                val move = when {
                    actions["bids"] != null -> mapOf("type" to "BID", "bid" to (actions["bids"] as List<Any>).let { it[minOf(1, it.size - 1)] }.toString())
                    actions["callable"] != null -> mapOf("type" to "CALL", "card" to (actions["callable"] as List<String>)[0])
                    actions["discardable"] != null -> mapOf(
                        "type" to "DISCARD",
                        "cards" to (actions["discardable"] as List<String>).take(actions["discards"] as Int).joinToString(","),
                    )
                    else -> mapOf("type" to "PLAY", "card" to (actions["cards"] as List<String>)[0])
                }
                casino.act(token, (move + ("turn" to s["turn"].toString()))::get)
            }
            time += 1000
            casino.tick()
        }
        throw AssertionError("the deal never ends")
    }

    @Test
    fun oneBotPerEmptySeat() {
        val ana = casino.join("Ana")
        casino.openCasino(settings)
        for (size in 3..5) {
            open(size)
            assertEquals(size, seated().size)
            playDeal(listOf(ana))
            val nets = players().mapNotNull { it["net"] as Int? }
            assertEquals(size, nets.size)
            assertEquals(0, nets.sum(), "what some win, the others lose")
            casino.next(ana)
            assertEquals(2, state()["round"])
            casino.backToHall()
        }
        assertEquals("INVALID_SETTINGS", assertFailsWith<GameException> { open(6) }.code)
    }

    private fun others() = state()["otherPoints"] as List<Map<String, Any?>>
    private fun points() = players().associate { it["name"] to it["points"] as Int }

    @Test
    fun pointsAreSeparateFromChipsAndAddUpToZero() {
        val tokens = listOf("Ana", "Bob").map(casino::join)
        // A few chips only, which tarot must neither need nor change.
        casino.openCasino(settings.copy(startingStack = 40, smallBlind = 10, rebuysAllowed = false))
        open(3)
        var lowest = 0
        repeat(12) {
            playDeal(tokens)
            assertEquals(0, points().values.sum())
            assertTrue(players().all { it["stack"] == 40 })
            lowest = minOf(lowest, points().values.min())
            casino.next(tokens[0])
        }
        assertTrue(lowest < -40, "points go below zero")

        // The sheet goes on after a visit to the hall, even with another number of players.
        val before = points()
        casino.backToHall()
        open(5)
        assertEquals(before, points().filterKeys { it in before })
        casino.backToHall()
        casino.openTable(GameType.TAROT, mapOf("tarotReset" to "1")::get)
        assertTrue(points().values.all { it == 0 })
        assertEquals(false, state()["tarotStarted"])
    }

    @Test
    fun statisticsTellTheStoryOfEachDeal() {
        val tokens = listOf("Ana", "Bob").map(casino::join)
        casino.openCasino(settings)
        fun sheet() = casino.tarotStatistics().getValue("players") as List<Map<String, Any?>>
        fun deals() = casino.tarotStatistics().getValue("deals") as List<Map<String, Any?>>
        for (size in listOf(3, 5)) {
            open(size)
            repeat(4) {
                playDeal(tokens)
                casino.next(tokens[0])
            }
            casino.backToHall()
        }
        assertEquals(8, deals().size)
        val totals = IntArray(sheet().size)
        for (deal in deals()) {
            val played = deal["players"] as List<Int>
            val points = deal["points"] as List<Int>
            assertEquals(0, points.sum())
            assertTrue(deal["taker"] in played && deal["bid"] != offlinepoker.engine.TarotBid.PASS)
            assertTrue(deal["partner"] == null || deal["partner"] in played)
            played.zip(points).forEach { (player, gain) -> totals[player] += gain }
        }
        assertEquals(sheet().map { it["points"] }, totals.toList())

        casino.openTable(GameType.TAROT, mapOf("tarotReset" to "1")::get)
        assertEquals(0, deals().size)
    }

    @Test
    fun thoseWhoLeaveStayOnTheSheet() {
        val tokens = listOf("Ana", "Bob").map(casino::join)
        casino.openCasino(settings)
        open(3)
        playDeal(tokens)
        val bobs = points().getValue("Bob")
        casino.kick(players().first { it["name"] == "Bob" }["id"] as String)
        assertEquals(bobs, others().first { it["name"] == "Bob" }["points"])
        assertEquals(0, points().values.sum() + bobs)
        casino.join("bob")
        assertEquals(bobs, points().getValue("bob"))
    }

    @Test
    fun peopleTakeTurnsWhenThereAreTooMany() {
        val tokens = (1..7).map { casino.join("P$it") }
        casino.openCasino(settings)
        open(5)
        val played = mutableMapOf<Any?, Int>()
        repeat(7) {
            assertEquals(5, seated().size)
            seated().forEach { player -> played.merge(player["id"], 1, Int::plus) }
            playDeal(tokens)
            casino.next(tokens[0])
        }
        assertEquals(7, played.size)
        assertTrue(played.values.max() - played.values.min() <= 1, "$played")
    }

    @Test
    fun nobodyReceivesTheCardsOfTheOthers() {
        val tokens = listOf("Ana", "Bob", "Zoe").map(casino::join)
        casino.openCasino(settings)
        open(5)
        playDeal(tokens) { s ->
            val hand = s["hand"] as List<String>
            val mine = (s["players"] as List<Map<String, Any?>>).first { it["id"] == s["you"] }
            assertTrue(mine.keys.none { it == "hand" })
            assertTrue(hand.size <= 18)
            // The partner is only named once the called card is out.
            if (s["partnerKnown"] == false) assertEquals(null, s["partner"])
            if (s["phase"] == "BIDDING") assertEquals(null, s["dog"])
        }
        assertEquals(emptyList<String>(), state()["hand"])
    }

    @Test
    fun aBotFinishesForSomeoneWhoLeaves() {
        val (ana, bob) = listOf("Ana", "Bob").map(casino::join)
        casino.openCasino(settings)
        open(3)
        casino.kick(players().first { it["name"] == "Bob" }["id"] as String)
        assertEquals(3, seated().size)
        playDeal(listOf(ana))
        assertTrue(players().none { it["name"] == "Bob" })
        casino.next(ana)
        assertEquals(3, seated().size)
        assertEquals(null, state(bob)["you"])
    }

    @Test
    fun theHostCanSkipSomeoneAndCancelTheDeal() {
        casino.join("Ana")
        casino.openCasino(settings)
        open(4)
        var skipped = 0
        while (skipped < 3) {
            val s = state()
            if (s["actor"] == players()[0]["id"]) {
                casino.skipTurn(mapOf("turn" to s["turn"].toString())::get)
                skipped++
            }
            time += 1000
            casino.tick()
        }
        casino.backToHall()
        assertTrue(players().all { it["stack"] == 1000 })
    }
}
