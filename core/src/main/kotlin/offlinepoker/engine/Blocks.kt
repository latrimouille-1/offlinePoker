package offlinepoker.engine

import java.util.Random

/** The board of a bot that piles up blocks. People play on their own phone with the same rules. */
class Blocks {
    val cells = IntArray(WIDTH * HEIGHT)

    /** Drops a shape in a column, and returns the number of full rows, or -1 if there is no room. */
    fun drop(shape: Int, rotation: Int, column: Int): Int {
        val squares = squares(shape, rotation)
        val row = landing(cells, squares, column)
        if (row < 0) return -1
        for ((x, y) in squares) cells[(row + y) * WIDTH + column + x] = shape + 1
        return clear(cells)
    }

    /** Pushes everything up with a row that has a hole. Returns false if the pile goes over the top. */
    fun raise(hole: Int): Boolean {
        val fits = (0 until WIDTH).all { cells[it] == 0 }
        cells.copyInto(cells, 0, WIDTH)
        for (x in 0 until WIDTH) cells[(HEIGHT - 1) * WIDTH + x] = if (x == hole) 0 else GARBAGE
        return fits
    }

    override fun toString() = cells.joinToString("")

    companion object {
        const val WIDTH = 10
        const val HEIGHT = 20
        const val GARBAGE = 8

        /** Rows sent to another player for each number of rows cleared at once. */
        val ATTACKS = intArrayOf(0, 0, 1, 2, 4)

        private val SHAPES = listOf("0,1 1,1 2,1 3,1", "1,0 2,0 1,1 2,1", "1,0 0,1 1,1 2,1", "1,0 2,0 0,1 1,1", "0,0 1,0 1,1 2,1", "0,0 0,1 1,1 2,1", "2,0 0,1 1,1 2,1")
            .map { text -> text.split(' ').map { it.split(',').let { (x, y) -> x.toInt() to y.toInt() } } }

        private val ROTATED = SHAPES.map { shape ->
            generateSequence(shape) { squares -> squares.map { (x, y) -> -y to x } }.take(4).map { squares ->
                val left = squares.minOf { it.first }
                val top = squares.minOf { it.second }
                squares.map { (x, y) -> x - left to y - top }
            }.toList()
        }

        fun squares(shape: Int, rotation: Int) = ROTATED[shape][rotation]

        fun landing(cells: IntArray, squares: List<Pair<Int, Int>>, column: Int): Int {
            fun fits(row: Int) = squares.all { (x, y) -> row + y < HEIGHT && column + x < WIDTH && cells[(row + y) * WIDTH + column + x] == 0 }
            var row = -1
            while (fits(row + 1)) row++
            return row
        }

        fun clear(cells: IntArray): Int {
            var to = HEIGHT - 1
            for (from in HEIGHT - 1 downTo 0) {
                if ((0 until WIDTH).all { cells[from * WIDTH + it] != 0 }) continue
                if (from != to) cells.copyInto(cells, to * WIDTH, from * WIDTH, (from + 1) * WIDTH)
                to--
            }
            if (to >= 0) cells.fill(0, 0, (to + 1) * WIDTH)
            return to + 1
        }
    }
}

object BlocksBot {
    /** The best place for a shape, as its rotation and column. */
    fun choose(board: Blocks, shape: Int, level: BotLevel, random: Random): Pair<Int, Int> {
        val noise = when (level) { BotLevel.EASY -> 6.0; BotLevel.NORMAL -> 2.0; BotLevel.HARD -> 0.0 }
        var best = 0 to 0
        var bestScore = Double.NEGATIVE_INFINITY
        for (rotation in 0..3) {
            val squares = Blocks.squares(shape, rotation)
            for (column in 0..Blocks.WIDTH - 1 - squares.maxOf { it.first }) {
                val row = Blocks.landing(board.cells, squares, column)
                if (row < 0) continue
                val cells = board.cells.copyOf()
                for ((x, y) in squares) cells[(row + y) * Blocks.WIDTH + column + x] = 1
                val lines = Blocks.clear(cells)
                val score = judge(cells) + 3.4 * lines + noise * random.nextDouble()
                if (score > bestScore) {
                    bestScore = score
                    best = rotation to column
                }
            }
        }
        return best
    }

    /** Low and flat piles without holes are good. */
    private fun judge(cells: IntArray): Double {
        var holes = 0
        val heights = IntArray(Blocks.WIDTH) { x ->
            val top = (0 until Blocks.HEIGHT).firstOrNull { cells[it * Blocks.WIDTH + x] != 0 } ?: Blocks.HEIGHT
            holes += (top until Blocks.HEIGHT).count { cells[it * Blocks.WIDTH + x] == 0 }
            Blocks.HEIGHT - top
        }
        val bumps = (1 until Blocks.WIDTH).sumOf { kotlin.math.abs(heights[it] - heights[it - 1]) }
        return -0.51 * heights.sum() - 3.6 * holes - 0.9 * bumps - if (heights.max() > 15) 10.0 else 0.0
    }
}
