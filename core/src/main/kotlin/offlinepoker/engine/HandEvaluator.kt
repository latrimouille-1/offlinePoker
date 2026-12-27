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

    /**
     * Same ranking as [evaluate], as a number to compare. It creates no objects, because bots call it
     * thousands of times per decision.
     */
    fun score(first: List<Card>, second: List<Card>): Int {
        var counts = 0L // Four bits per rank.
        var suitCounts = 0 // Four bits per suit.
        var suitRanks = 0L // Sixteen bits per suit.
        for (i in 0 until first.size + second.size) {
            val card = if (i < first.size) first[i] else second[i - first.size]
            val suit = card.suit.ordinal
            counts += 1L shl 4 * card.rank
            suitCounts += 1 shl 4 * suit
            suitRanks = suitRanks or (1L shl 16 * suit + card.rank)
        }
        var ranks = 0
        for (suit in 0..3) ranks = ranks or (suitRanks ushr 16 * suit).toInt().and(0xFFFF)

        var flush = 0
        for (suit in 0..3) if (suitCounts ushr 4 * suit and 15 >= 5) flush = (suitRanks ushr 16 * suit).toInt() and 0xFFFF
        if (flush != 0) straightHigh(flush).let { if (it > 0) return pack(HandCategory.STRAIGHT_FLUSH, it) }

        var four = 0
        var three = 0
        var pair = 0
        var secondPair = 0
        for (rank in 14 downTo 2) {
            when ((counts ushr 4 * rank and 15).toInt()) {
                4 -> four = rank
                3 -> if (three == 0) three = rank else if (pair < rank) pair = rank
                2 -> if (pair == 0) pair = rank else if (secondPair == 0) secondPair = rank
            }
        }
        if (four > 0) return pack(HandCategory.FOUR_OF_A_KIND, four, kickers(ranks, 1, four))
        if (three > 0 && pair > 0) return pack(HandCategory.FULL_HOUSE, three, pair)
        if (flush != 0) return pack(HandCategory.FLUSH, 0, kickers(flush, 5))
        straightHigh(ranks).let { if (it > 0) return pack(HandCategory.STRAIGHT, it) }
        if (three > 0) return pack(HandCategory.THREE_OF_A_KIND, three, kickers(ranks, 2, three))
        if (secondPair > 0) {
            return pack(HandCategory.TWO_PAIR, pair, secondPair shl 4 or kickers(ranks, 1, pair, secondPair))
        }
        if (pair > 0) return pack(HandCategory.PAIR, pair, kickers(ranks, 3, pair))
        return pack(HandCategory.HIGH_CARD, 0, kickers(ranks, 5))
    }

    private fun pack(category: HandCategory, main: Int, rest: Int = 0) = category.ordinal shl 24 or (main shl 20) or rest

    private fun kickers(ranks: Int, count: Int, used: Int = 0, alsoUsed: Int = 0): Int {
        var left = ranks and (1 shl used).inv() and (1 shl alsoUsed).inv()
        var result = 0
        repeat(count) {
            if (left != 0) {
                val top = 31 - Integer.numberOfLeadingZeros(left)
                result = result shl 4 or top
                left = left xor (1 shl top)
            } else result = result shl 4
        }
        return result
    }

    private fun straightHigh(ranks: Int): Int {
        val withLowAce = if (ranks and (1 shl 14) != 0) ranks or 2 else ranks
        for (high in 14 downTo 5) if (withLowAce shr high - 4 and 31 == 31) return high
        return 0
    }

    private fun straightHigh(cards: List<Card>): Int? {
        val ranks = cards.map { it.rank }.toMutableSet()
        if (14 in ranks) ranks += 1 // The ace also plays low, in A-2-3-4-5.
        return (14 downTo 5).firstOrNull { high -> (high - 4..high).all { it in ranks } }
    }
}
