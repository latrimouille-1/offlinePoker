package offlinepoker.engine

import java.util.Random

/** Five dice, three rolls, and thirteen lines to fill. */
class Yams(val players: Int, private val rollDie: () -> Int) {
    enum class Line { ONES, TWOS, THREES, FOURS, FIVES, SIXES, THREE_OF_A_KIND, FOUR_OF_A_KIND, FULL_HOUSE, SMALL_STRAIGHT, LARGE_STRAIGHT, YAMS, CHANCE }

    val sheets = List(players) { sortedMapOf<Line, Int>() }
    var current = 0
        private set
    var dice = emptyList<Int>()
        private set
    var rollsLeft = 3
        private set
    val over get() = sheets.all { it.size == Line.entries.size }

    /** Rolls every die whose position is not in [kept]. */
    fun roll(player: Int, kept: Set<Int>) {
        if (over || player != current || rollsLeft == 0 || kept.size == 5) throw IllegalMoveException("ILLEGAL_MOVE")
        dice = List(5) { if (dice.isNotEmpty() && it in kept) dice[it] else rollDie() }
        rollsLeft--
    }

    fun write(player: Int, line: Line) {
        if (over || player != current || dice.isEmpty() || line in sheets[player]) throw IllegalMoveException("ILLEGAL_MOVE")
        sheets[player][line] = score(line, dice)
        current = (current + 1) % players
        dice = emptyList()
        rollsLeft = 3
    }

    fun upper(player: Int) = sheets[player].filterKeys { it <= Line.SIXES }.values.sum()
    fun total(player: Int) = sheets[player].values.sum() + if (upper(player) >= 63) BONUS else 0

    companion object {
        const val BONUS = 35

        fun score(line: Line, dice: List<Int>): Int {
            val counts = IntArray(7)
            for (die in dice) counts[die]++
            val most = counts.max()
            fun run(length: Int) = (1..7 - length).any { start -> (start until start + length).all { counts[it] > 0 } }
            return when (line) {
                Line.THREE_OF_A_KIND -> if (most >= 3) dice.sum() else 0
                Line.FOUR_OF_A_KIND -> if (most >= 4) dice.sum() else 0
                Line.FULL_HOUSE -> if (most == 5 || (most == 3 && counts.any { it == 2 })) 25 else 0
                Line.SMALL_STRAIGHT -> if (run(4)) 30 else 0
                Line.LARGE_STRAIGHT -> if (run(5)) 40 else 0
                Line.YAMS -> if (most == 5) 50 else 0
                Line.CHANCE -> dice.sum()
                else -> counts[line.ordinal + 1] * (line.ordinal + 1)
            }
        }
    }
}

object YamsBot {
    /** What each line usually brings: writing less than that wastes it. */
    private val PAR = doubleArrayOf(2.1, 5.3, 8.6, 12.2, 15.7, 19.2, 21.7, 13.1, 22.6, 29.5, 32.7, 15.0, 22.0)

    /** Every roll of zero to five dice, sorted, with the number of ways to get it. */
    private val ROLLS: List<Map<List<Int>, Int>> = (0..5).map { count ->
        var rolls = mapOf(emptyList<Int>() to 1)
        repeat(count) {
            val next = HashMap<List<Int>, Int>()
            for ((dice, ways) in rolls) for (face in 1..6) next.merge((dice + face).sorted(), ways, Int::plus)
            rolls = next
        }
        rolls
    }

    private fun worth(line: Yams.Line, dice: List<Int>): Double {
        val score = Yams.score(line, dice)
        // The bonus of the upper part needs three of each.
        val bonus = if (line <= Yams.Line.SIXES) (score - 3 * (line.ordinal + 1)) * 0.5 else 0.0
        return score - PAR[line.ordinal] + bonus
    }

    fun bestLine(open: List<Yams.Line>, dice: List<Int>) = open.maxBy { worth(it, dice) }

    /** The positions of the dice to keep. Keeping them all means writing at once. */
    fun keep(open: List<Yams.Line>, dice: List<Int>, rollsLeft: Int, level: BotLevel, random: Random): Set<Int> {
        val final = HashMap<List<Int>, Double>()
        fun finalValue(sorted: List<Int>) = final.getOrPut(sorted) { open.maxOf { worth(it, sorted) } }
        fun expected(kept: List<Int>, value: (List<Int>) -> Double): Double {
            var sum = 0.0
            var ways = 0
            for ((roll, count) in ROLLS[5 - kept.size]) {
                sum += value((kept + roll).sorted()) * count
                ways += count
            }
            return sum / ways
        }
        fun subsets(sorted: List<Int>) = (0..31).map { mask -> sorted.filterIndexed { i, _ -> mask shr i and 1 == 1 } }.toSet()
        val keptValue = HashMap<List<Int>, Double>()
        val later = HashMap<List<Int>, Double>()
        fun laterValue(sorted: List<Int>) = later.getOrPut(sorted) {
            subsets(sorted).maxOf { kept -> keptValue.getOrPut(kept) { expected(kept, ::finalValue) } }
        }
        // Only the best bots plan both rolls.
        val value: (List<Int>) -> Double = if (rollsLeft >= 2 && level == BotLevel.HARD) ::laterValue else ::finalValue
        val memo = HashMap<List<Int>, Double>()
        val blur = if (level == BotLevel.EASY) 6.0 else 0.0
        return (0..31).map { mask -> (0..4).filter { mask shr it and 1 == 1 }.toSet() }.maxBy { kept ->
            memo.getOrPut(kept.map { dice[it] }.sorted()) { expected(kept.map { dice[it] }.sorted(), value) + random.nextDouble() * blur }
        }
    }
}
