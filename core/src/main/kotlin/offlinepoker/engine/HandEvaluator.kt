package offlinepoker.engine

enum class HandCategory {
    HIGH_CARD, PAIR, TWO_PAIR, THREE_OF_A_KIND, STRAIGHT, FLUSH, FULL_HOUSE, FOUR_OF_A_KIND, STRAIGHT_FLUSH
}

/** [ranks] holds the tie-breaking ranks, most significant first. */
data class HandValue(val category: HandCategory, val ranks: List<Int>) : Comparable<HandValue> {
    override fun compareTo(other: HandValue): Int {
        if (category != other.category) return category.compareTo(other.category)
        for (i in 0 until minOf(ranks.size, other.ranks.size)) {
            if (ranks[i] != other.ranks[i]) return ranks[i].compareTo(other.ranks[i])
        }
        return 0
    }
}

object HandEvaluator {
    /** Finds the best hand of up to five cards within [cards] (2 to 7 cards). */
    fun evaluate(cards: List<Card>): HandValue {
        val flushCards = cards.groupBy { it.suit }.values.firstOrNull { it.size >= 5 }
        flushCards?.let { flush ->
            straightHigh(flush)?.let { return HandValue(HandCategory.STRAIGHT_FLUSH, listOf(it)) }
        }

        val counts = cards.groupingBy { it.rank }.eachCount()
        val ranks = counts.keys.sortedDescending()
        fun kickers(count: Int, vararg used: Int) = ranks.filter { it !in used }.take(count)

        ranks.firstOrNull { counts[it] == 4 }?.let {
            return HandValue(HandCategory.FOUR_OF_A_KIND, listOf(it) + kickers(1, it))
        }
        val trips = ranks.firstOrNull { counts[it] == 3 }
        val fullOf = ranks.firstOrNull { it != trips && counts.getValue(it) >= 2 }
        if (trips != null && fullOf != null) {
            return HandValue(HandCategory.FULL_HOUSE, listOf(trips, fullOf))
        }
        flushCards?.let { flush ->
            return HandValue(HandCategory.FLUSH, flush.map { it.rank }.sortedDescending().take(5))
        }
        straightHigh(cards)?.let { return HandValue(HandCategory.STRAIGHT, listOf(it)) }
        if (trips != null) {
            return HandValue(HandCategory.THREE_OF_A_KIND, listOf(trips) + kickers(2, trips))
        }
        val pairs = ranks.filter { counts[it] == 2 }.take(2)
        return when (pairs.size) {
            2 -> HandValue(HandCategory.TWO_PAIR, pairs + kickers(1, pairs[0], pairs[1]))
            1 -> HandValue(HandCategory.PAIR, pairs + kickers(3, pairs[0]))
            else -> HandValue(HandCategory.HIGH_CARD, kickers(5))
        }
    }

    private fun straightHigh(cards: List<Card>): Int? {
        val ranks = cards.map { it.rank }.toMutableSet()
        if (14 in ranks) ranks += 1 // The ace also plays low, in A-2-3-4-5.
        return (14 downTo 5).firstOrNull { high -> (high - 4..high).all { it in ranks } }
    }
}
