package offlinepoker.engine

/** Bets on the result of three dice. */
object SicBo {
    /** Chips won for each chip bet on a total. */
    private val totalOdds = mapOf(
        4 to 60, 5 to 30, 6 to 17, 7 to 12, 8 to 8, 9 to 6, 10 to 6, 11 to 6, 12 to 6, 13 to 8, 14 to 12, 15 to 17, 16 to 30, 17 to 60,
    )
    val simpleSpots = listOf("small", "big", "odd", "even")

    /** Totals are "t4" to "t17", single numbers "s1", pairs "w1", triples "x1", and "any" is any triple. */
    val spots = simpleSpots + "any" + (4..17).map { "t$it" } + listOf("s", "w", "x").flatMap { kind -> (1..6).map { "$kind$it" } }

    /** Chips won for each chip bet, or -1 for a lost bet. */
    fun result(spot: String, dice: List<Int>): Int {
        val total = dice.sum()
        val triple = dice.toSet().size == 1
        fun even(wins: Boolean) = if (wins && !triple) 1 else -1
        return when (spot) {
            "small" -> even(total <= 10)
            "big" -> even(total >= 11)
            "odd" -> even(total % 2 == 1)
            "even" -> even(total % 2 == 0)
            "any" -> if (triple) 30 else -1
            else -> {
                val number = spot.drop(1).toInt()
                val matches = dice.count { it == number }
                when (spot[0]) {
                    't' -> if (total == number) totalOdds.getValue(number) else -1
                    's' -> if (matches > 0) matches else -1
                    'w' -> if (matches >= 2) 10 else -1
                    else -> if (matches == 3) 180 else -1
                }
            }
        }
    }

    fun net(bets: Map<String, Int>, dice: List<Int>) = bets.entries.sumOf { (spot, amount) -> amount.toLong() * result(spot, dice) }
}
