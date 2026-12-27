package offlinepoker.engine

import java.util.Random
import kotlin.math.exp

/** A race between six horses of unequal strength. The odds offered match their real chances, less 5 %. */
class HorseRace(private val chances: List<Double>) {
    /** What a winning bet returns, in tenths and including the bet itself: 34 means 3.4 times the bet. */
    val winOdds = chances.map(::odds)

    /** The same for finishing first or second. */
    val placeOdds = chances.indices.map { odds(placeChance(it)) }

    init {
        require(chances.size == HORSES)
    }

    fun placeChance(horse: Int): Double {
        val chance = chances[horse]
        return chance + chances.filterIndexed { i, _ -> i != horse }.sumOf { it * chance / (1 - it) }
    }

    /** The horses in finishing order, numbered from 0. */
    fun run(random: Random): List<Int> {
        val left = chances.indices.toMutableList()
        return List(chances.size) {
            var point = random.nextDouble() * left.sumOf { chances[it] }
            val horse = left.firstOrNull { point -= chances[it]; point < 0 } ?: left.last()
            left -= horse
            horse
        }
    }

    /** Chips won or lost overall. "g1" backs horse 1 to win, and "p1" to finish first or second. */
    fun net(bets: Map<String, Int>, order: List<Int>): Long = bets.entries.sumOf { (spot, amount) ->
        val horse = spot[1] - '1'
        val toWin = spot[0] == 'g'
        val wins = if (toWin) order[0] == horse else horse in order.take(2)
        val odds = if (toWin) winOdds[horse] else placeOdds[horse]
        if (wins) amount.toLong() * (odds - 10) / 10 else -amount.toLong()
    }

    private fun odds(chance: Double) = (9.5 / chance).toInt().coerceAtLeast(11)

    companion object {
        const val HORSES = 6
        val spots = listOf("g", "p").flatMap { kind -> (1..HORSES).map { "$kind$it" } }

        fun random(random: Random): HorseRace {
            val strengths = List(HORSES) { exp(random.nextGaussian().coerceIn(-1.5, 1.5) * 0.6) }
            return HorseRace(strengths.map { it / strengths.sum() })
        }
    }
}
