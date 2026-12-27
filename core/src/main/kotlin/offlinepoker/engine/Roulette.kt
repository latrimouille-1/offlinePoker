package offlinepoker.engine

import java.util.Random

/** European roulette: numbers 0 to 36. Every bet but the one on 0 itself loses when 0 comes up. */
object Roulette {
    private val redNumbers = setOf(1, 3, 5, 7, 9, 12, 14, 16, 18, 19, 21, 23, 25, 27, 30, 32, 34, 36)
    private val evenMoney = listOf("red", "black", "even", "odd", "low", "high")
    private val thirds = listOf("d1", "d2", "d3", "c1", "c2", "c3")

    /** Every spot of the table: "n0" to "n36", dozens, columns and even-money bets. */
    val spots = (0..36).map { "n$it" } + thirds + evenMoney

    /** Chips won for each chip bet, in addition to the bet itself. */
    fun odds(spot: String) = when (spot) {
        in evenMoney -> 1
        in thirds -> 2
        else -> 35
    }

    fun wins(spot: String, number: Int) = when (spot) {
        "red" -> number in redNumbers
        "black" -> number != 0 && number !in redNumbers
        "even" -> number != 0 && number % 2 == 0
        "odd" -> number % 2 == 1
        "low" -> number in 1..18
        "high" -> number in 19..36
        "d1", "d2", "d3" -> number != 0 && (number - 1) / 12 == spot[1] - '1'
        "c1", "c2", "c3" -> number != 0 && (number - 1) % 3 == spot[1] - '1'
        else -> spot == "n$number"
    }

    /** Chips won or lost overall. */
    fun net(bets: Map<String, Int>, number: Int): Long =
        bets.entries.sumOf { (spot, amount) -> if (wins(spot, number)) amount.toLong() * odds(spot) else -amount.toLong() }

    /** A bot's bets, for a total of about [budget]. */
    fun randomBets(unit: Int, budget: Int, random: Random): Map<String, Int> {
        val bets = mutableMapOf<String, Int>()
        repeat(minOf(budget / unit, 1 + random.nextInt(4))) {
            val spot = if (random.nextBoolean()) (evenMoney + thirds).random(random) else spots.random(random)
            bets[spot] = (bets[spot] ?: 0) + unit
        }
        return bets
    }

    private fun <T> List<T>.random(random: Random) = get(random.nextInt(size))
}
