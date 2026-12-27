package offlinepoker

import offlinepoker.engine.BlackjackAction.*
import offlinepoker.engine.BlackjackHand
import offlinepoker.engine.BlackjackResult
import offlinepoker.engine.BlackjackRound
import offlinepoker.engine.BlackjackRound.Bet
import offlinepoker.engine.BlackjackStrategy
import offlinepoker.engine.Card
import offlinepoker.engine.IllegalMoveException
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BlackjackTest {
    /** One player: the cards are dealt player, dealer, player, dealer (hidden), then as drawn. */
    private fun round(cards: String, bet: Int = 100, stack: Int = 1000) =
        BlackjackRound(listOf(Bet("a", bet, stack)), Card.parseAll(cards))

    private fun BlackjackRound.finish() = apply { while (!finished) advanceDealer() }
    private val BlackjackRound.net get() = players[0].net

    @Test
    fun countsAces() {
        fun total(cards: String) = BlackjackHand.total(Card.parseAll(cards))
        assertEquals(21, total("Ah Ks"))
        assertEquals(12, total("Ah As"))
        assertEquals(17, total("Ah 6s"))
        assertEquals(17, total("Ah 6s Kd"))
        assertTrue(BlackjackHand.isSoft(Card.parseAll("Ah 6s")))
        assertFalse(BlackjackHand.isSoft(Card.parseAll("Ah 6s Kd")))
    }

    @Test
    fun blackjackPaysThreeToTwoAndEndsTheTurn() {
        val round = round("Ah 9s Kd 8c", bet = 15)
        assertEquals(null, round.actor)
        assertEquals(22, round.finish().net)
        assertEquals(2, round.dealer.size, "the dealer does not draw against a blackjack")
    }

    @Test
    fun dealerBlackjackBeatsEverythingButABlackjack() {
        assertEquals(-100, round("Th Ks Td Ac").also { assertEquals(null, it.actor) }.finish().net)
        assertEquals(0, round("Ah Ks Td Ac").finish().net)
    }

    @Test
    fun bustingLosesEvenIfTheDealerWouldBust() {
        val round = round("Th 6s 6d Tc Kh Kd")
        round.act("a", HIT)
        assertEquals(-100, round.finish().net)
        assertEquals(BlackjackResult.BUST, round.players[0].hands[0].result)
        assertEquals(2, round.dealer.size)
    }

    @Test
    fun dealerDrawsTo17AndStandsOnSoft17() {
        val drawing = round("Th 6s 9d Tc 5h")
        drawing.act("a", STAND)
        assertEquals(-100, drawing.finish().net) // 19 against 21.
        val soft = round("Th 6s 8d Ac 4h")
        soft.act("a", STAND)
        assertEquals(100, soft.finish().net) // 18 against a soft 17.
    }

    @Test
    fun doublingTakesASingleCard() {
        val round = round("6h 6s 5d Tc Th Kd")
        round.act("a", DOUBLE)
        assertEquals(null, round.actor)
        assertEquals(200, round.finish().net)
    }

    @Test
    fun splitHandsArePlayedAndPaidSeparately() {
        // 8-8 becomes 8-3 and 8-T. The first hand is doubled.
        val round = round("8h 6s 8d Tc 3h Td 9h Kd")
        round.act("a", SPLIT)
        assertEquals(2, round.players[0].hands.size)
        round.act("a", DOUBLE)
        assertEquals(1, round.handIndex)
        round.act("a", STAND)
        assertEquals(300, round.finish().net) // The dealer busts with 26.
    }

    @Test
    fun splitAcesGetOneCardAndNoBlackjackBonus() {
        val round = round("Ah 6s Ad Tc Kh 5d Kd")
        round.act("a", SPLIT)
        assertEquals(null, round.actor)
        assertEquals(200, round.finish().net)
    }

    @Test
    fun cannotBetMoreThanOwned() {
        val round = round("8h 6s 8d Tc 3h", bet = 100, stack = 150)
        assertEquals(setOf(HIT, STAND), round.legalActions())
        assertFailsWith<IllegalMoveException> { round.act("a", DOUBLE) }
        assertFailsWith<IllegalMoveException> { round.act("b", HIT) }
    }

    /** With these rules, the best strategy is known to lose about 0.4 % of the initial bet. */
    @Test
    fun houseEdgeIsRealistic() {
        val random = Random(8)
        val shoe = BlackjackRound.shoe().toTypedArray()
        val rounds = 1_500_000
        var net = 0L
        repeat(rounds) {
            for (i in 0 until 40) {
                val j = i + random.nextInt(shoe.size - i)
                shoe[i] = shoe[j].also { shoe[j] = shoe[i] }
            }
            val round = BlackjackRound(listOf(Bet("a", 2, 1000)), shoe.take(40))
            while (round.actor != null) {
                round.act("a", BlackjackStrategy.best(round.currentHand!!, round.dealer[0], round.legalActions()))
            }
            net += round.finish().net
        }
        val edge = net * 100.0 / (2.0 * rounds)
        println("Blackjack, best strategy: $edge % of the bet")
        // The standard error is 0.09.
        assertTrue(edge in -0.75..-0.1, "$edge")
    }
}
