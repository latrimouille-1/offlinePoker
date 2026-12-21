package offlinepoker.engine

enum class Suit(val code: Char) { CLUBS('c'), DIAMONDS('d'), HEARTS('h'), SPADES('s') }

/** [rank] goes from 2 to 14, where 11 = jack, 12 = queen, 13 = king and 14 = ace. */
data class Card(val rank: Int, val suit: Suit) {
    init {
        require(rank in 2..14)
    }

    /** Two-character code such as "Ts" or "Ah". */
    override fun toString() = "${RANKS[rank - 2]}${suit.code}"

    companion object {
        private const val RANKS = "23456789TJQKA"

        fun parse(code: String) =
            Card(RANKS.indexOf(code[0]) + 2, Suit.entries.first { it.code == code[1] })

        fun parseAll(codes: String) = codes.trim().split(" ").map(::parse)

        fun fullDeck() = Suit.entries.flatMap { suit -> (2..14).map { Card(it, suit) } }
    }
}
