package offlinepoker.engine

import java.util.Random
import kotlin.math.abs

/**
 * A position in a board game for two where nothing is hidden. Positions never change: playing gives another one.
 * Pieces are positive for the first player and negative for the second.
 */
abstract class Duel {
    abstract val columns: Int
    abstract val board: IntArray

    /** 1 or -1, for whoever plays next. */
    abstract val turn: Int

    /** Each move is the list of cells that it goes through. There are none once the game is over. */
    abstract val moves: List<IntArray>

    /** Who won, or 0 for nobody, once the game is over. */
    abstract val winner: Int
    val over get() = moves.isEmpty()

    /** Cells to highlight at the end. */
    open val highlight: List<Int> get() = emptyList()

    abstract fun play(move: IntArray): Duel

    /** How good the position is for whoever plays next. */
    abstract fun evaluate(): Int

    /** Whether a bot should look further before judging this position. */
    open val unstable get() = false

    fun find(code: String) = moves.firstOrNull { code(it) == code } ?: throw IllegalMoveException("ILLEGAL_MOVE")

    companion object {
        fun code(move: IntArray): String = move.joinToString("-")
    }
}

/** Looks a few moves ahead, in any game for two. */
object DuelBot {
    private const val WIN = 1_000_000

    private object TimeUp : RuntimeException(null, null, false, false) {
        private fun readResolve(): Any = TimeUp
    }

    fun choose(position: Duel, level: BotLevel, random: Random): IntArray = when (level) {
        BotLevel.EASY -> search(position, 1, 0, 60, random)
        BotLevel.NORMAL -> search(position, 4, 0, 12, random)
        BotLevel.HARD -> search(position, 40, 1000, 2, random)
    }

    private fun search(position: Duel, depth: Int, limitMs: Long, blur: Int, random: Random): IntArray {
        var moves = position.moves.shuffled(random)
        if (moves.size == 1) return moves[0]
        val deadline = if (limitMs == 0L) Long.MAX_VALUE else System.nanoTime() + limitMs * 1_000_000
        val blurs = moves.associateWith { random.nextInt(blur * 2 + 1) - blur }
        for (d in 1..depth) {
            val scores = HashMap<IntArray, Int>()
            try {
                var alpha = -WIN * 2
                for (move in moves) {
                    val next = position.play(move)
                    // Moves cut short score this floor at most, and their blur must not put them ahead.
                    val floor = maxOf(alpha - 2 * blur - 1, -WIN * 2)
                    val score = value(position, next, d - 1, floor, WIN * 2, deadline) + blurs.getValue(move)
                    scores[move] = score
                    alpha = maxOf(alpha, score)
                }
            } catch (e: TimeUp) {
                break
            }
            moves = moves.sortedByDescending { scores.getValue(it) }
            if (abs(scores.getValue(moves[0])) > WIN / 2) break
        }
        return moves[0]
    }

    /** The value of [next] for whoever played in [position]: in some games, the same player goes on. */
    private fun value(position: Duel, next: Duel, depth: Int, floor: Int, ceiling: Int, deadline: Long) =
        if (next.turn == position.turn) explore(next, depth, floor, ceiling, deadline)
        else -explore(next, depth, -ceiling, -floor, deadline)

    private fun explore(position: Duel, depth: Int, floor: Int, ceiling: Int, deadline: Long): Int {
        if (System.nanoTime() > deadline) throw TimeUp
        // Sooner wins and later losses are better.
        if (position.over) return position.winner * position.turn * (WIN + depth)
        if (depth <= 0 && (!position.unstable || depth < -8)) return position.evaluate()
        var alpha = floor
        var best = -WIN * 3
        for (move in position.moves) {
            val score = value(position, position.play(move), depth - 1, alpha, ceiling, deadline)
            if (score > best) best = score
            if (score >= ceiling) return score
            if (score > alpha) alpha = score
        }
        return best
    }
}

/** Four in a row, on seven columns and six rows. A move is the cell where the disc lands. */
class ConnectFour(override val board: IntArray = IntArray(42), override val turn: Int = 1, last: Int = -1) : Duel() {
    override val columns get() = 7
    override val highlight = if (last < 0) emptyList() else lineThrough(last)
    override val winner = if (highlight.isEmpty()) 0 else -turn
    override val moves: List<IntArray> by lazy {
        if (winner != 0) emptyList()
        else intArrayOf(3, 2, 4, 1, 5, 0, 6).filter { board[it] == 0 }.map { column ->
            intArrayOf((5 downTo 0).first { board[it * 7 + column] == 0 } * 7 + column)
        }
    }

    private fun lineThrough(cell: Int): List<Int> {
        for ((dr, dc) in DIRECTIONS) {
            val line = mutableListOf(cell)
            for (sign in intArrayOf(1, -1)) {
                var r = cell / 7 + dr * sign
                var c = cell % 7 + dc * sign
                while (r in 0..5 && c in 0..6 && board[r * 7 + c] == board[cell]) {
                    line += r * 7 + c
                    r += dr * sign
                    c += dc * sign
                }
            }
            if (line.size >= 4) return line
        }
        return emptyList()
    }

    override fun play(move: IntArray) = ConnectFour(board.copyOf().also { it[move[0]] = turn }, -turn, move[0])

    override fun evaluate(): Int {
        var score = 0
        for (line in LINES) {
            var mine = 0
            var theirs = 0
            for (cell in line) if (board[cell] == turn) mine++ else if (board[cell] != 0) theirs++
            if (theirs == 0) score += WEIGHTS[mine] else if (mine == 0) score -= WEIGHTS[theirs]
        }
        return score
    }

    private companion object {
        val DIRECTIONS = listOf(0 to 1, 1 to 0, 1 to 1, 1 to -1)
        val WEIGHTS = intArrayOf(0, 1, 6, 30, 0)
        val LINES = (0 until 42).flatMap { cell ->
            DIRECTIONS.mapNotNull { (dr, dc) ->
                if (cell / 7 + dr * 3 > 5 || cell % 7 + dc * 3 !in 0..6) null
                else IntArray(4) { cell + it * (dr * 7 + dc) }
            }
        }
    }
}

/** Discs are turned over when they are caught between two others. Whoever cannot play is skipped. */
class Reversi private constructor(override val board: IntArray, turn: Int) : Duel() {
    constructor() : this(IntArray(64).also { it[28] = 1; it[35] = 1; it[27] = -1; it[36] = -1 }, 1)

    override val columns get() = 8
    override val turn: Int
    override val moves: List<IntArray>

    init {
        val own = movesOf(turn)
        this.turn = if (own.isEmpty() && movesOf(-turn).isNotEmpty()) -turn else turn
        moves = if (this.turn == turn) own else movesOf(-turn)
    }

    override val winner get() = Integer.signum(board.sum())

    private fun flips(cell: Int, side: Int): List<Int> {
        if (board[cell] != 0) return emptyList()
        val result = mutableListOf<Int>()
        for (dr in -1..1) for (dc in -1..1) {
            if (dr == 0 && dc == 0) continue
            var r = cell / 8 + dr
            var c = cell % 8 + dc
            val start = result.size
            while (r in 0..7 && c in 0..7 && board[r * 8 + c] == -side) {
                result += r * 8 + c
                r += dr
                c += dc
            }
            if (r !in 0..7 || c !in 0..7 || board[r * 8 + c] != side) while (result.size > start) result.removeAt(result.size - 1)
        }
        return result
    }

    private fun movesOf(side: Int) =
        ORDER.filter { board[it] == 0 && flips(it, side).isNotEmpty() }.map { intArrayOf(it) }

    override fun play(move: IntArray): Duel {
        val next = board.copyOf()
        for (cell in flips(move[0], turn)) next[cell] = turn
        next[move[0]] = turn
        return Reversi(next, -turn)
    }

    override fun evaluate(): Int {
        val empty = board.count { it == 0 }
        if (empty < 8) return board.sum() * turn * 10
        var score = (moves.size - movesOf(-turn).size) * 6
        for (i in 0..63) if (board[i] != 0) score += board[i] * turn * weight(i)
        return score
    }

    /** Corners cannot be turned over, and the cells next to an empty one give it away. */
    private fun weight(cell: Int): Int {
        val r = minOf(cell / 8, 7 - cell / 8)
        val c = minOf(cell % 8, 7 - cell % 8)
        if (r == 0 && c == 0) return 80
        if (r <= 1 && c <= 1) {
            val corner = (if (cell / 8 < 4) 0 else 56) + (if (cell % 8 < 4) 0 else 7)
            return if (board[corner] == 0) (if (r == 1 && c == 1) -40 else -18) else 5
        }
        return if (r == 0 || c == 0) 8 else 0
    }

    private companion object {
        val ORDER = (0..63).sortedBy { minOf(it / 8, 7 - it / 8) * minOf(it % 8, 7 - it % 8) }
    }
}

/**
 * International draughts, on a board of ten by ten. Taking is compulsory, and so is taking the most pieces.
 * Kings (2 or -2) move as far as they want.
 */
class Checkers(
    override val board: IntArray = IntArray(100) { if ((it / 10 + it) % 2 == 0) 0 else if (it < 40) -1 else if (it >= 60) 1 else 0 },
    override val turn: Int = 1,
    /** Moves by either side with kings only and without a capture. */
    private val quiet: Int = 0,
) : Duel() {
    override val columns get() = 10
    override val winner get() = if (quiet >= 50) 0 else -turn
    private val captures: List<IntArray> by lazy { findCaptures() }
    override val moves: List<IntArray> by lazy { if (quiet >= 50) emptyList() else captures.ifEmpty { simpleMoves() } }
    override val unstable get() = captures.isNotEmpty()

    private fun simpleMoves(): List<IntArray> {
        val result = mutableListOf<IntArray>()
        for (from in 0..99) {
            if (board[from] * turn <= 0) continue
            val king = abs(board[from]) == 2
            for ((dr, dc) in DIAGONALS) {
                if (!king && dr != -turn) continue
                var r = from / 10 + dr
                var c = from % 10 + dc
                while (r in 0..9 && c in 0..9 && board[r * 10 + c] == 0) {
                    result += intArrayOf(from, r * 10 + c)
                    if (!king) break
                    r += dr
                    c += dc
                }
            }
        }
        return result
    }

    private fun findCaptures(): List<IntArray> {
        val best = mutableListOf<IntArray>()
        var most = 1
        val work = board.copyOf()
        val path = mutableListOf<Int>()

        fun follow(at: Int, king: Boolean, taken: Int) {
            var ended = true
            for ((dr, dc) in DIAGONALS) {
                var r = at / 10 + dr
                var c = at % 10 + dc
                if (king) while (r in 0..9 && c in 0..9 && work[r * 10 + c] == 0) { r += dr; c += dc }
                if (r !in 0..9 || c !in 0..9) continue
                val victim = r * 10 + c
                // Pieces already jumped over stay until the end, and may not be jumped twice.
                if (work[victim] * turn >= 0 || abs(work[victim]) > 2) continue
                r += dr
                c += dc
                val piece = work[victim]
                while (r in 0..9 && c in 0..9 && work[r * 10 + c] == 0) {
                    ended = false
                    work[victim] = TAKEN * turn
                    path += r * 10 + c
                    follow(r * 10 + c, king, taken + 1)
                    path.removeAt(path.size - 1)
                    work[victim] = piece
                    if (!king) break
                    r += dr
                    c += dc
                }
            }
            if (ended && taken >= most) {
                if (taken > most) best.clear()
                most = taken
                best += path.toIntArray()
            }
        }
        for (from in 0..99) if (board[from] * turn > 0) {
            work[from] = 0
            path += from
            follow(from, abs(board[from]) == 2, 0)
            path.clear()
            work[from] = board[from]
        }
        return best
    }

    /** The pieces jumped over by [move]. */
    fun taken(move: IntArray): List<Int> = move.toList().zipWithNext().mapNotNull { (from, to) ->
        val step = Integer.signum(to / 10 - from / 10) * 10 + Integer.signum(to % 10 - from % 10)
        generateSequence(from + step) { it + step }.takeWhile { it != to }.firstOrNull { board[it] * turn < 0 }
    }

    override fun play(move: IntArray): Duel {
        val next = board.copyOf()
        val piece = board[move[0]]
        val to = move.last()
        val taken = taken(move)
        for (cell in taken) next[cell] = 0
        next[move[0]] = 0
        next[to] = if (to / 10 == (if (turn == 1) 0 else 9)) 2 * turn else piece
        return Checkers(next, -turn, if (taken.isEmpty() && abs(piece) == 2) quiet + 1 else 0)
    }

    override fun evaluate(): Int {
        var score = 0
        for (i in 0..99) {
            val piece = board[i]
            if (piece == 0) continue
            val row = if (piece > 0) 9 - i / 10 else i / 10
            val value = if (abs(piece) == 2) 300 else 100 + row * 2 + (if (i % 10 in 2..7) 3 else 0) + (if (row == 0) 4 else 0)
            score += if (piece > 0) value else -value
        }
        return score * turn
    }

    private companion object {
        const val TAKEN = 9
        val DIAGONALS = listOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1)
    }
}
