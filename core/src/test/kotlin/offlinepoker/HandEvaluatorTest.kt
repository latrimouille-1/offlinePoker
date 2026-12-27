package offlinepoker

import offlinepoker.engine.Card
import offlinepoker.engine.HandCategory
import offlinepoker.engine.HandCategory.*
import offlinepoker.engine.HandEvaluator
import kotlin.math.sign
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HandEvaluatorTest {
    private fun value(cards: String) = HandEvaluator.evaluate(Card.parseAll(cards))

    private fun check(cards: String, category: HandCategory, vararg ranks: Int) {
        val value = value(cards)
        assertEquals(category, value.category, cards)
        assertEquals(ranks.toList(), value.ranks, cards)
    }

    @Test
    fun recognisesEveryCategory() {
        check("Ah Kd 9c 7s 5h 3d 2c", HIGH_CARD, 14, 13, 9, 7, 5)
        check("Ah Ad 9c 7s 5h 3d 2c", PAIR, 14, 9, 7, 5)
        check("Ah Ad 9c 9s 5h 5d 7c", TWO_PAIR, 14, 9, 7)
        check("Ah Ad Ac 9s 5h 3d 2c", THREE_OF_A_KIND, 14, 9, 5)
        check("9h 8d 7c 6s 5h Ad Ac", STRAIGHT, 9)
        check("Ah 9h 7h 5h 3h 2h Kd", FLUSH, 14, 9, 7, 5, 3)
        check("Ah Ad Ac 9s 9h 5d 5c", FULL_HOUSE, 14, 9)
        check("Ah Ad Ac 9s 9h 9d 5c", FULL_HOUSE, 14, 9)
        check("9h 9d 9c 9s Ah Kd Kc", FOUR_OF_A_KIND, 9, 14)
        check("9h 8h 7h 6h 5h Ah Ad", STRAIGHT_FLUSH, 9)
        check("Ah Kh Qh Jh Th 2d 2c", STRAIGHT_FLUSH, 14)
    }

    @Test
    fun aceCanBeLowInAStraight() {
        check("Ah 2d 3c 4s 5h Kd Kc", STRAIGHT, 5)
        check("Ah 2h 3h 4h 5h Kd Kc", STRAIGHT_FLUSH, 5)
        check("Qh Kd Ac 2s 3h 8d 7c", HIGH_CARD, 14, 13, 12, 8, 7)
    }

    @Test
    fun straightAndFlushOnDifferentCardsIsNotAStraightFlush() =
        check("9h 8h 7h 6d 5h 2h 3c", FLUSH, 9, 8, 7, 5, 2)

    @Test
    fun comparesKickersAndIgnoresSuits() {
        assertTrue(value("Ah Ad Kc 7s 5h") > value("Ac As Qc Js Th"))
        assertEquals(0, value("Ah Kd Qc 9s 5h").compareTo(value("Ac Ks Qd 9h 5c")))
    }

    @Test
    fun handlesIncompleteBoards() {
        check("Ah Ad", PAIR, 14)
        check("Ah Kd", HIGH_CARD, 14, 13)
    }

    @Test
    fun fastScoreRanksHandsLikeTheReadableEvaluator() {
        val random = Random(5)
        // Few ranks and suits make rare hands frequent.
        val decks = listOf(
            Card.fullDeck(), Card.fullDeck().filter { it.rank >= 9 }, Card.fullDeck().filter { it.suit.ordinal < 2 },
        )
        repeat(300_000) {
            val cards = decks[it % 3].shuffled(random)
            val size = random.nextInt(2, 8)
            val a = cards.take(size)
            val b = cards.drop(7).take(size)
            val expected = HandEvaluator.evaluate(a).compareTo(HandEvaluator.evaluate(b)).sign
            val actual = HandEvaluator.score(a.take(2), a.drop(2)).compareTo(HandEvaluator.score(b.take(2), b.drop(2))).sign
            assertEquals(expected, actual, "$a / $b")
        }
    }
}
