package offlinepoker

import offlinepoker.engine.ActionType.*
import offlinepoker.engine.Card
import offlinepoker.engine.Hand
import offlinepoker.engine.IllegalMoveException
import offlinepoker.engine.Street
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HandTest {
    /** Builds a deck giving each player, in seat order, the given cards, followed by the board. */
    private fun rig(dealer: Int, holeCards: List<String>, board: String): List<Card> {
        val hands = holeCards.map(Card::parseAll)
        val order = (1..hands.size).map { hands[(dealer + it) % hands.size] }
        val community = Card.parseAll(board)
        val used = hands.flatten() + community
        val burn = Card.fullDeck().filter { it !in used }
        return order.map { it[0] } + order.map { it[1] } +
            burn[0] + community.take(3) + burn[1] + community[3] + burn[2] + community[4]
    }

    private fun hand(vararg stacks: Int, dealer: Int = 0, deck: List<Card> = Card.fullDeck().shuffled(Random(1))) =
        Hand(stacks.mapIndexed { i, stack -> "$i" to stack }, dealer, 10, 20, deck)

    private fun Hand.runOut() { while (awaitingRunout) advanceRunout() }

    @Test
    fun blindsAndTurnOrderWithThreePlayers() {
        val hand = hand(1000, 1000, 1000)
        assertEquals(listOf(0, 10, 20), hand.players.map { it.bet })
        assertEquals("0", hand.actor?.id)
        hand.act("0", CALL)
        hand.act("1", CALL)
        assertEquals("2", hand.actor?.id, "the big blind keeps the option to raise")
        assertTrue(hand.legalActions()!!.canRaise)
        hand.act("2", CHECK)
        assertEquals(Street.FLOP, hand.street)
        assertEquals("1", hand.actor?.id)
    }

    @Test
    fun headsUpDealerPostsSmallBlindAndActsLastAfterTheFlop() {
        val hand = hand(1000, 1000)
        assertEquals(listOf(10, 20), hand.players.map { it.bet })
        assertEquals("0", hand.actor?.id)
        hand.act("0", CALL)
        hand.act("1", CHECK)
        assertEquals("1", hand.actor?.id)
    }

    @Test
    fun everyoneFoldingGivesThePotWithoutRevealingCards() {
        val hand = hand(1000, 1000, 1000)
        hand.act("0", RAISE, 60)
        hand.act("1", FOLD)
        hand.act("2", FOLD)
        assertTrue(hand.finished)
        assertFalse(hand.cardsRevealed)
        assertEquals(listOf(1030, 990, 980), hand.players.map { it.stack })
        assertEquals(50, hand.pots.single().amount, "the uncalled part of the raise is returned")
    }

    @Test
    fun minimumRaiseFollowsTheLastRaise() {
        val hand = hand(1000, 1000, 1000)
        assertEquals(40, hand.legalActions()!!.minRaiseTo)
        assertFailsWith<IllegalMoveException> { hand.act("0", RAISE, 39) }
        assertFailsWith<IllegalMoveException> { hand.act("1", CALL) }
        assertFailsWith<IllegalMoveException> { hand.act("0", CHECK) }
        hand.act("0", RAISE, 100)
        assertEquals(180, hand.legalActions()!!.minRaiseTo)
    }

    @Test
    fun shortAllInDoesNotReopenTheBetting() {
        val hand = hand(1000, 130, 1000)
        hand.act("0", RAISE, 100)
        hand.act("1", RAISE, 130)
        assertTrue(hand.legalActions()!!.canRaise, "player 2 has not acted yet")
        hand.act("2", CALL)
        assertEquals("0", hand.actor?.id)
        assertFalse(hand.legalActions()!!.canRaise)
        assertEquals(30, hand.legalActions()!!.callAmount)
    }

    @Test
    fun sidePotsGoToTheRightPlayers() {
        val deck = rig(0, listOf("Ah Ad", "Kh Kd", "Qh Qd"), "2c 3c 7s 8s Td")
        val hand = hand(100, 300, 1000, deck = deck)
        hand.act("0", RAISE, 100)
        hand.act("1", RAISE, 300)
        hand.act("2", CALL)
        assertTrue(hand.awaitingRunout && hand.cardsRevealed)
        hand.runOut()
        assertEquals(listOf(300, 400), hand.pots.map { it.amount })
        assertEquals(listOf(listOf("0"), listOf("1")), hand.pots.map { it.winners })
        assertEquals(listOf(300, 400, 700), hand.players.map { it.stack })
    }

    @Test
    fun oddChipGoesLeftOfTheButton() {
        val deck = rig(0, listOf("2h 3d", "Ah Kd", "Ac Ks"), "Qc Jc 7s 8s 4d")
        val hand = hand(1000, 1000, 1000, deck = deck)
        hand.act("0", RAISE, 45)
        hand.act("1", CALL)
        hand.act("2", CALL)
        hand.act("1", CHECK)
        hand.act("2", CHECK)
        hand.act("0", RAISE, 20)
        hand.act("1", RAISE, 41)
        hand.act("2", CALL)
        hand.act("0", FOLD)
        repeat(2) {
            hand.act("1", CHECK)
            hand.act("2", CHECK)
        }
        // 135 before the flop, then 41 + 41 + 20.
        assertEquals(237, hand.pots.single().amount)
        assertEquals(listOf(119, 118), hand.players.drop(1).map { it.won })
    }

    @Test
    fun bigBlindShorterThanTheSmallBlindIsRefundedCorrectly() {
        val hand = hand(1000, 5)
        assertTrue(hand.awaitingRunout)
        assertEquals(995, hand.players[0].stack)
        hand.runOut()
        assertEquals(10, hand.pots.single().amount)
    }

    @Test
    fun callingAnAllInEndsTheBetting() {
        val hand = hand(1000, 500)
        hand.act("0", RAISE, 1000)
        assertFalse(hand.legalActions()!!.canRaise)
        hand.act("1", CALL)
        assertTrue(hand.awaitingRunout)
        assertEquals(500, hand.players[0].stack)
    }

    @Test
    fun leavingPlayerIsFoldedOutOfTurn() {
        val hand = hand(1000, 1000, 1000)
        hand.forceFold("2")
        assertEquals("0", hand.actor?.id)
        hand.forceFold("1")
        assertTrue(hand.finished)
        assertEquals(1030, hand.players[0].stack)
    }

    @Test
    fun randomGamesAlwaysFinishAndNeverCreateOrLoseChips() {
        val random = Random(42)
        repeat(30_000) {
            val stacks = List(random.nextInt(2, 9)) { if (random.nextBoolean()) random.nextInt(1, 60) else random.nextInt(1, 3000) }
            val hand = Hand(
                stacks.mapIndexed { i, stack -> "$i" to stack },
                random.nextInt(stacks.size), 10, 20, Card.fullDeck().shuffled(random),
            )
            var moves = 0
            while (!hand.finished) {
                assertTrue(moves++ < 500, "endless hand")
                assertEquals(stacks.sum(), hand.players.sumOf { it.stack + it.totalBet })
                if (hand.awaitingRunout) {
                    hand.advanceRunout()
                    continue
                }
                if (random.nextInt(60) == 0) {
                    hand.forceFold("${random.nextInt(stacks.size)}")
                    continue
                }
                val player = hand.actor!!
                val legal = hand.legalActions()!!
                assertTrue(player.stack > 0 && !player.folded)
                when {
                    legal.canRaise && random.nextInt(4) == 0 ->
                        hand.act(player.id, RAISE, random.nextInt(legal.minRaiseTo, legal.maxRaiseTo + 1))
                    legal.canCheck -> hand.act(player.id, CHECK)
                    random.nextInt(4) == 0 -> hand.act(player.id, FOLD)
                    else -> hand.act(player.id, CALL)
                }
            }
            assertEquals(stacks.sum(), hand.players.sumOf { it.stack })
            assertTrue(hand.players.all { it.stack >= 0 })
            assertEquals(hand.potTotal, hand.pots.sumOf { it.amount })
        }
    }
}
