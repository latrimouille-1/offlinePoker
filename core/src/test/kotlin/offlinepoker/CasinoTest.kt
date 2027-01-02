package offlinepoker

import offlinepoker.engine.Card
import offlinepoker.server.Casino
import offlinepoker.server.GameException
import offlinepoker.server.GameType
import offlinepoker.server.Settings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@Suppress("UNCHECKED_CAST")
class CasinoTest {
    private var time = 1_000_000L
    private var number = 17
    private var shoe = "Th 9h 6s 9d Kd Tc 5h"
    private val casino = Casino(
        "key", { time }, newShoe = { Card.parseAll(shoe) + Card.fullDeck() }, spin = { number },
    )

    private fun state(token: String? = null) = casino.awaitState(token, null, 0, 0)
    private fun phase() = state()["phase"].toString()
    private fun me(token: String) = state(token).let { s ->
        (s["players"] as List<Map<String, Any?>>).first { it["id"] == s["you"] }
    }

    private fun stack(token: String) = me(token)["stack"]
    private fun bet(token: String, vararg params: Pair<String, String>) =
        casino.bet(token, (mapOf("turn" to state()["turn"].toString()) + params)::get)

    private fun act(token: String, type: String) =
        casino.act(token, mapOf("turn" to state()["turn"].toString(), "type" to type)::get)

    private fun error(block: () -> Unit) = assertFailsWith<GameException> { block() }.code

    /** Lets time pass, with everyone still connected. */
    private fun waitFor(phase: String, vararg tokens: String) {
        repeat(200) {
            if (phase() == phase) return
            tokens.forEach(::state)
            time += 1000
            casino.tick()
        }
        throw AssertionError("still ${phase()}")
    }

    @Test
    fun chipsFollowThePlayersFromGameToGame() {
        val (ana, bob) = listOf("Ana", "Bob").map(casino::join)
        casino.openCasino(Settings())
        assertEquals("HALL", phase())

        casino.openTable(GameType.ROULETTE)
        bet(ana, "bets" to "n17:10,red:50")
        assertEquals("BETTING", phase(), "Bob has not bet yet")
        assertEquals(940, stack(ana))
        bet(bob, "choice" to "PASS")
        assertEquals("PLAYING", phase())
        waitFor("RESULT", ana, bob)
        assertEquals(1300, stack(ana)) // Won 350, lost 50.
        assertEquals(1000, stack(bob))

        casino.backToHall()
        casino.openTable(GameType.BLACKJACK)
        bet(ana, "amount" to "100")
        bet(bob, "amount" to "200")
        // Ana has T-9, Bob 9-K, and the dealer 6-T.
        act(ana, "STAND")
        act(bob, "STAND")
        waitFor("RESULT", ana, bob)
        assertEquals(listOf(1200, 800), listOf(stack(ana), stack(bob))) // The dealer drew a 5.

        casino.backToHall()
        casino.openTable(GameType.POKER)
        assertEquals("PLAYING", phase())
        assertEquals(2000, state()["pot"] as Int + stack(ana) as Int + stack(bob) as Int)
    }

    @Test
    fun leavingTheTableMidRoundGivesTheBetsBack() {
        val ana = casino.join("Ana")
        casino.openCasino(Settings())
        casino.openTable(GameType.BLACKJACK)
        bet(ana, "amount" to "500")
        assertEquals("PLAYING", phase())
        assertEquals(500, stack(ana))
        casino.backToHall()
        assertEquals(1000, stack(ana))
    }

    @Test
    fun hiddenCardStaysHidden() {
        shoe = "Th 6s 9d Tc 5h"
        val ana = casino.join("Ana")
        casino.openCasino(Settings())
        casino.openTable(GameType.BLACKJACK)
        bet(ana, "amount" to "10")
        assertEquals(listOf("6s"), state(ana)["dealer"])
        assertEquals(6, state(ana)["dealerTotal"])
    }

    @Test
    fun absentPlayersAreNotWaitedForAndTheHostCanLaunch() {
        val (ana, bob) = listOf("Ana", "Bob").map(casino::join)
        casino.openCasino(Settings())
        casino.openTable(GameType.ROULETTE)
        assertEquals("WRONG_PHASE", error { casino.launch() })
        bet(ana, "bets" to "red:10")
        repeat(10) {
            state(ana)
            time += 1000
            casino.tick()
        }
        assertEquals("PLAYING", phase(), "Bob disconnected")
        waitFor("RESULT", ana)
        casino.next(ana)
        state(bob)
        bet(ana, "bets" to "red:10")
        assertEquals("BETTING", phase())
        casino.launch()
        assertEquals("PLAYING", phase())
    }

    @Test
    fun invalidBetsAreRefused() {
        val ana = casino.join("Ana")
        casino.openCasino(Settings())
        assertEquals("NOT_ENOUGH_PLAYERS", error { casino.openTable(GameType.POKER) })
        casino.openTable(GameType.ROULETTE)
        assertEquals("NOT_ENOUGH_CHIPS", error { bet(ana, "bets" to "red:600,n1:600") })
        for (bets in listOf("", "red", "red:0", "red:-50", "n37:10", "red:5", "red:99999999999")) {
            assertEquals("INVALID_BET", error { bet(ana, "bets" to bets) }, bets)
        }
        casino.backToHall()
        casino.openTable(GameType.BLACKJACK)
        assertEquals("NOT_ENOUGH_CHIPS", error { bet(ana, "amount" to "1001") })
        assertEquals("INVALID_BET", error { bet(ana, "amount" to "-10") })
        assertEquals("NOT_YOUR_TURN", error { casino.bet(ana, mapOf("amount" to "10", "turn" to "1")::get) })
    }

    @Test
    fun ruinedPlayerCanRebuyInAnyGame() {
        number = 0
        val ana = casino.join("Ana")
        casino.openCasino(Settings())
        casino.openTable(GameType.ROULETTE)
        bet(ana, "bets" to "red:1000")
        assertEquals("WRONG_PHASE", error { casino.rebuy(ana) }, "the wheel is still spinning")
        waitFor("RESULT", ana)
        assertEquals(0, stack(ana))
        casino.rebuy(ana)
        assertEquals(1000, stack(ana))
        assertEquals(1, me(ana)["rebuys"])
    }

    @Test
    fun removingPlayersNeverBlocksARound() {
        val tokens = listOf("Ana", "Bob", "Zoe").map(casino::join)
        shoe = "2h 2d 2s 6s 3h 3d 3s Tc"
        casino.openCasino(Settings())
        casino.openTable(GameType.BLACKJACK)
        tokens.forEach { bet(it, "amount" to "10") }
        casino.kick(state()["actor"] as String)
        act(tokens[1], "STAND")
        casino.kick(state()["actor"] as String)
        waitFor("RESULT", tokens[1])
        assertEquals(1, (state()["players"] as List<*>).size)
    }

    @Test
    fun botsPlayEveryGameWithSomeoneAlone() {
        val house = Casino("key", { time })
        val ana = house.join("Ana")
        house.addBots(7)
        house.openCasino(Settings())
        // The others need more than bets, and have their own tests.
        val others = setOf(GameType.POKER, GameType.PERUDO, GameType.TAROT, GameType.CHESS, GameType.ESTATES)
        for (game in GameType.entries - others) {
            house.openTable(game)
            var rounds = 0
            var steps = 0
            while (rounds < 60) {
                assertTrue(steps++ < 20_000, "stuck in $game")
                val s = house.awaitState(ana, null, 0, 0)
                val params = mapOf("turn" to s["turn"].toString(), "choice" to "PASS")
                val decided = (s["players"] as List<Map<String, Any?>>).first { it["id"] == s["you"] }["decided"]
                when {
                    s["phase"].toString() == "RESULT" -> {
                        rounds++
                        house.next(ana)
                    }
                    s["phase"].toString() == "BETTING" && decided == false -> house.bet(ana, params::get)
                    else -> {
                        time += 1000
                        house.tick()
                    }
                }
            }
            assertEquals(1000, ((house.awaitState(ana, null, 0, 0)["players"] as List<Map<String, Any?>>)[0])["stack"])
            house.backToHall()
        }
    }

    @Test
    fun gameOptionsAreChosenWithTheGame() {
        val (ana, bob) = listOf("Ana", "Bob").map(casino::join)
        casino.openCasino(Settings())
        assertEquals("INVALID_SETTINGS", error { casino.openTable(GameType.PERUDO, mapOf("perudoDice" to "9")::get) })
        casino.openTable(GameType.PERUDO, mapOf("perudoDice" to "2")::get)
        assertEquals(4, state()["totalDice"])
        // Nobody sees the dice of the others.
        for (token in listOf(ana, bob)) {
            val s = state(token)
            for (player in s["players"] as List<Map<String, Any?>>) {
                assertEquals(player["id"] == s["you"], player["dice"] != null)
            }
        }
        assertTrue((state()["players"] as List<Map<String, Any?>>).all { it["dice"] == null })
    }

    @Test
    fun perudoWinnerTakesAllTheEntries() {
        val tokens = listOf("Ana", "Bob", "Zoe").map(casino::join)
        casino.openCasino(Settings())
        casino.openTable(GameType.PERUDO, mapOf("perudoDice" to "1")::get)
        assertEquals(950, stack(tokens[0]))
        fun play(vararg params: Pair<String, String>) {
            val token = tokens.first { me(it)["id"] == state()["actor"] }
            casino.act(token, (mapOf("turn" to state()["turn"].toString()) + params)::get)
        }
        var rounds = 0
        while (phase() != "RESULT") {
            assertTrue(rounds++ < 20)
            if (phase() == "REVEAL") {
                tokens.forEach(::state)
                time += 4000
                casino.tick()
            } else if (state()["bid"] == null) play("type" to "BID", "count" to "1", "face" to "6")
            else play("type" to "LIAR")
        }
        assertEquals(listOf(950, 950, 1100), tokens.map { stack(it) as Int }.sorted())
        casino.next(tokens[0])
        assertEquals("PLAYING", phase())
        casino.backToHall()
        assertEquals(3000, tokens.sumOf { stack(it) as Int }, "an unfinished game is refunded")
    }

    @Test
    fun drawsStayHiddenUntilTheyAreShown() {
        val ana = casino.join("Ana")
        casino.openCasino(Settings())
        casino.openTable(GameType.SIC_BO)
        bet(ana, "bets" to "small:10")
        assertEquals("PLAYING", phase())
        assertEquals(null, state(ana)["dice"])
        waitFor("RESULT", ana)
        assertEquals(3, (state(ana)["dice"] as List<*>).size)
        casino.backToHall()
        casino.openTable(GameType.BACCARAT)
        bet(ana, "bets" to "tie:10")
        assertEquals(1, (state(ana)["playerCards"] as List<*>).size)
        assertEquals(0, (state(ana)["bankerCards"] as List<*>).size)
        assertEquals(null, state(ana)["winner"])
    }

    @Test
    fun bettingEverythingIsNotBeingRuined() {
        val (ana, _) = listOf("Ana", "Bob").map(casino::join)
        casino.openCasino(Settings())
        casino.openTable(GameType.ROULETTE)
        bet(ana, "bets" to "red:1000")
        assertEquals(0, stack(ana))
        assertEquals(false, state(ana)["canRebuy"])
    }

    @Test
    fun everyoneAnswersTheInsuranceAtTheSameTime() {
        shoe = "Th 9h As 9d Kd Tc"
        val (ana, bob) = listOf("Ana", "Bob").map(casino::join)
        casino.openCasino(Settings())
        casino.openTable(GameType.BLACKJACK)
        bet(ana, "amount" to "100")
        bet(bob, "amount" to "200")
        val turn = state()["turn"].toString()
        assertEquals(listOf(50, 100), listOf(ana, bob).map { state(it)["insuranceOffer"] })
        assertEquals(false, state(ana)["dealerBlackjack"])
        fun answer(token: String, type: String) = casino.act(token, mapOf("turn" to turn, "type" to type)::get)
        answer(ana, "INSURE")
        assertEquals("NOT_YOUR_TURN", error { answer(ana, "INSURE") })
        assertEquals(850, stack(ana))
        assertEquals(null, me(ana)["insuranceNet"], "nobody knows yet")
        answer(bob, "NO_INSURANCE")
        waitFor("RESULT", ana, bob)
        assertEquals(listOf(1000, 800), listOf(stack(ana), stack(bob)))
    }

    @Test
    fun insuranceDoesNotWaitForThoseWhoAreAway() {
        shoe = "Th 9h As 9d Kd 7c"
        val (ana, bob) = listOf("Ana", "Bob").map(casino::join)
        casino.openCasino(Settings())
        casino.openTable(GameType.BLACKJACK)
        bet(ana, "amount" to "100")
        bet(bob, "amount" to "200")
        act(ana, "NO_INSURANCE")
        repeat(10) {
            state(ana)
            time += 1000
            casino.tick()
        }
        assertEquals(emptyList<String>(), state(ana)["insuring"])
        assertEquals(me(ana)["id"], state()["actor"])
    }
}
