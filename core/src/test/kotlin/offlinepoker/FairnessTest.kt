package offlinepoker

import offlinepoker.engine.ActionType
import offlinepoker.engine.Card
import offlinepoker.engine.HandCategory
import offlinepoker.engine.HandCategory.*
import offlinepoker.engine.HandEvaluator
import offlinepoker.server.Casino
import offlinepoker.server.Settings
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Plays many hands at a real table, with the real shuffle, and compares the cards with exact odds.
 * Tolerances are six standard deviations, so a fair game practically never fails.
 */
@Suppress("UNCHECKED_CAST")
class FairnessTest {
    private class Deal(val hands: List<List<Card>>, val board: List<Card>)

    private fun playHands(count: Int): List<Deal> {
        val casino = Casino("key")
        val tokens = List(4) { casino.join("Player $it") }
        fun state(token: String) = casino.awaitState(token, null, 0, 0)
        casino.startPoker(Settings(startingStack = 1_000_000, smallBlind = 1))
        return List(count) {
            while (true) {
                val states = tokens.map(::state)
                val actor = states.indexOfFirst { it["actions"] != null }
                if (actor < 0) break
                val canCheck = (states[actor]["actions"] as Map<String, Any?>)["canCheck"] == true
                casino.play(tokens[actor], if (canCheck) ActionType.CHECK else ActionType.CALL, 0, states[actor]["turn"] as Long)
            }
            val end = state(tokens[0])
            assertEquals("HAND_OVER", end["phase"].toString())
            val hands = (end["players"] as List<Map<String, Any?>>).map { player ->
                (player["cards"] as List<String>).map(Card::parse)
            }
            val board = (end["board"] as List<String>).map(Card::parse)
            casino.next(tokens[0])
            Deal(hands, board)
        }
    }

    private fun assertRate(label: String, hits: Int, total: Int, expected: Double) {
        val rate = hits.toDouble() / total
        println("%-24s dealt %7.3f %%   exact %7.3f %%".format(label, rate * 100, expected * 100))
        val tolerance = 6 * sqrt(expected * (1 - expected) / total)
        assertTrue(abs(rate - expected) < tolerance, "$label: $rate instead of $expected")
    }

    @Test
    fun cardsMatchTheExactOdds() {
        val deals = playHands(40_000)
        for (deal in deals) {
            val visible = deal.hands.flatten() + deal.board
            assertEquals(visible.size, visible.toSet().size, "a card was dealt twice")
        }

        // Exact odds of the best hand out of seven cards. One seat only: hands share the board.
        val odds = mapOf(
            HIGH_CARD to 0.174119, PAIR to 0.438225, TWO_PAIR to 0.234955, THREE_OF_A_KIND to 0.048299,
            STRAIGHT to 0.046194, FLUSH to 0.030255, FULL_HOUSE to 0.025961, FOUR_OF_A_KIND to 0.001681,
            STRAIGHT_FLUSH to 0.000311,
        )
        for (seat in 0..3) {
            println("Seat $seat")
            val counts = deals.groupingBy { HandEvaluator.evaluate(it.hands[seat] + it.board).category }.eachCount()
            for (category in HandCategory.entries) {
                assertRate("  $category", counts[category] ?: 0, deals.size, odds.getValue(category))
            }
            assertRate("  pocket pair", deals.count { it.hands[seat][0].rank == it.hands[seat][1].rank }, deals.size, 3.0 / 51)
            assertRate("  suited", deals.count { it.hands[seat][0].suit == it.hands[seat][1].suit }, deals.size, 12.0 / 51)
        }

        println("Whole table")
        for (card in Card.fullDeck()) {
            assertRate("  $card on the board", deals.count { card in it.board }, deals.size, 5.0 / 52)
        }
        // A given card dealt to seat 0 must not come back more often in the following hand.
        val repeats = deals.zipWithNext().count { (a, b) -> a.hands[0][0] in b.hands[0] }
        assertRate("  card dealt again", repeats, deals.size - 1, 2.0 / 52)
    }
}
