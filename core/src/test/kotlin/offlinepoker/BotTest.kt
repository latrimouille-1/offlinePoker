package offlinepoker

import offlinepoker.engine.ActionType
import offlinepoker.engine.Bot
import offlinepoker.engine.BotLevel
import offlinepoker.engine.Card
import offlinepoker.engine.Hand
import offlinepoker.engine.LegalActions
import offlinepoker.engine.Move
import offlinepoker.engine.TurnView
import offlinepoker.server.GameException
import offlinepoker.server.Casino
import offlinepoker.server.Settings
import java.util.Random
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@Suppress("UNCHECKED_CAST")
class BotTest {
    private fun view(cards: String, board: String = "", call: Int, pot: Int, strengths: List<Int>) = TurnView(
        Card.parseAll(cards), if (board.isEmpty()) emptyList() else Card.parseAll(board), pot, call, 10, 1000,
        LegalActions(call == 0, call, true, maxOf(20, call * 2), 1000), strengths,
    )

    @Test
    fun estimatesMatchKnownOdds() {
        val bot = Bot(0.5, Random(1))
        fun check(expected: Double, cards: String, opponents: Int) {
            val chances = bot.winningChances(view(cards, call = 0, pot = 30, strengths = List(opponents) { 1 }), 20_000)
            assertTrue(abs(chances - expected) < 0.02, "$cards against $opponents: $chances")
        }
        check(0.852, "Ah Ad", 1)
        check(0.346, "7h 2d", 1)
        check(0.670, "Ah Ks", 1)
        check(0.639, "Ah Ad", 3)
    }

    @Test
    fun foldsBadHandsAndKeepsGoodOnes() {
        val bot = Bot(0.5, Random(2))
        fun rate(view: TurnView, vararg types: ActionType) =
            List(200) { bot.decide(view, BotLevel.HARD) }.count { it.type in types } / 200.0
        assertTrue(rate(view("7h 2d", call = 300, pot = 330, strengths = listOf(4, 1)), ActionType.FOLD) > 0.95)
        assertTrue(rate(view("Ah Ad", call = 300, pot = 330, strengths = listOf(4)), ActionType.FOLD) < 0.02)
        val nuts = view("Ah Kh", "Qh Jh Th 2c 3d", 100, 300, listOf(3))
        assertEquals(1.0, rate(nuts, ActionType.RAISE, ActionType.CALL))
    }

    /** Average result of seat 0, in big blinds per 100 hands. */
    private fun duel(hands: Int, players: Int, seat0: (TurnView) -> Move, others: (TurnView) -> Move): Double {
        val random = Random(3)
        var won = 0L
        var deck = emptyList<Card>()
        repeat(hands) { number ->
            // Heads-up, each deal is played from both sides, which cancels most of the luck.
            if (players > 2 || number % 2 == 0) deck = Card.fullDeck().shuffled(random)
            val hand = Hand(List(players) { "$it" to 2000 }, number % players, 10, 20, deck)
            while (!hand.finished) {
                val actor = hand.actor
                if (actor == null) {
                    hand.advanceRunout()
                    continue
                }
                val view = TurnView.of(hand)
                val move = if (actor.id == "0") seat0(view) else others(view)
                hand.act(actor.id, move.type, move.raiseTo) // Throws if the move is illegal.
            }
            assertEquals(players * 2000, hand.players.sumOf { it.stack })
            won += hand.players[0].stack - 2000
        }
        return won / 20.0 / hands * 100
    }

    private fun player(level: BotLevel): (TurnView) -> Move {
        val bot = Bot(0.5, Random(4))
        return { bot.decide(it, level) }
    }

    @Test
    fun botsBeatAPlayerWhoAlwaysCalls() {
        val result = duel(2500, 2, player(BotLevel.NORMAL)) {
            Move(if (it.legal.canCheck) ActionType.CHECK else ActionType.CALL)
        }
        println("NORMAL against always calling: $result bb/100")
        assertTrue(result > 50, "$result")
    }

    @Test
    fun eachLevelBeatsTheOneBelow() {
        // Around +25 is expected, with a standard error of 8. The seeds make the result repeatable.
        for ((better, worse) in listOf(BotLevel.HARD to BotLevel.NORMAL, BotLevel.NORMAL to BotLevel.EASY)) {
            val result = duel(4000, 2, player(better), player(worse))
            println("$better against $worse: $result bb/100")
            assertTrue(result > 0, "$better against $worse: $result")
        }
    }

    private var time = 1_000_000L
    private val casino = Casino("key", clock = { time })
    private fun state(token: String? = null) = casino.awaitState(token, null, 0, 0)
    private fun phase() = state()["phase"].toString()
    private fun players() = state()["players"] as List<Map<String, Any?>>

    private fun playAlone(token: String, hands: Int) {
        var played = 0
        var steps = 0
        while (played < hands && phase() != "GAME_OVER") {
            check(steps++ < 20_000) { "stuck" }
            val mine = state(token)
            when {
                phase() == "HAND_OVER" -> {
                    played++
                    if (players().first { it["id"] == mine["you"] }["stack"] == 0) casino.rebuy(token)
                    casino.next(token)
                }
                mine["actions"] != null -> {
                    val canCheck = (mine["actions"] as Map<String, Any?>)["canCheck"] == true
                    casino.play(token, if (canCheck) ActionType.CHECK else ActionType.CALL, 0, mine["turn"] as Long)
                }
                else -> {
                    time += 3000
                    casino.tick()
                }
            }
        }
    }

    @Test
    fun onePersonCanPlayAloneAndNeverSeesTheBotsCards() {
        val token = casino.join("Ana")
        casino.addBots(8)
        assertEquals(8, players().size)
        assertEquals("TABLE_FULL", assertFailsWith<GameException> { casino.addBots(1) }.code)
        casino.startPoker(Settings())
        val visible = (state(token)["players"] as List<Map<String, Any?>>).filter { it["cards"] != null }
        assertEquals(listOf(state(token)["you"]), visible.map { it["id"] })
        playAlone(token, 40)
        assertTrue(players().all { it["connected"] == true || it["bot"] == null })
    }

    @Test
    fun aLoneBotWithoutChipsRebuysForTheNextHand() {
        val token = casino.join("Ana")
        casino.addBots(1)
        casino.startPoker(Settings(startingStack = 100, smallBlind = 25))
        var hands = 0
        while (true) {
            assertTrue(hands++ < 500, "the bot never lost")
            playAlone(token, 0)
            while (phase() == "PLAYING") {
                val actions = state(token)["actions"] as Map<String, Any?>?
                if (actions == null) {
                    time += 3000
                    casino.tick()
                } else if (actions["canRaise"] == true) {
                    casino.play(token, ActionType.RAISE, actions["maxRaiseTo"] as Int, state()["turn"] as Long)
                } else {
                    casino.play(token, if (actions["canCheck"] == true) ActionType.CHECK else ActionType.CALL, 0, state()["turn"] as Long)
                }
            }
            if (players().first { it["bot"] != null }["stack"] == 0) break
            if (players().first { it["bot"] == null }["stack"] == 0) casino.rebuy(token)
            casino.next(token)
        }
        assertEquals(true, state()["canContinue"], "the button for the next hand must be offered")
        casino.next(token)
        val bot = players().first { it["bot"] != null }
        assertEquals(100, bot["stack"] as Int + bot["bet"] as Int)
        assertEquals("PLAYING", phase())
    }

    @Test
    fun gameWithoutRebuysEndsWhenNoPersonIsLeft() {
        val token = casino.join("Ana")
        casino.addBots(3)
        casino.startPoker(Settings(startingStack = 100, rebuysAllowed = false))
        playAlone(token, Int.MAX_VALUE)
        assertEquals(400, players().sumOf { it["stack"] as Int })
    }

    @Test
    fun botsGiveUpTheirSeatInTheLobby() {
        casino.join("Ana")
        casino.addBots(7)
        casino.join("Bob")
        assertEquals(8, players().size)
        assertEquals(6, players().count { it["bot"] != null })
    }
}
