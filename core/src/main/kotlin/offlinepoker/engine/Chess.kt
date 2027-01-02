package offlinepoker.engine

import java.util.Random
import kotlin.math.abs

/**
 * A chess position. Squares go from 0 (a1) to 63 (h8). Pieces are 1 to 6 for pawn, knight, bishop, rook,
 * queen and king, and negative for Black.
 */
class ChessPosition(
    val board: IntArray,
    val whiteToMove: Boolean,
    /** Bits for the castlings still allowed: White short, White long, Black short, Black long. */
    val castling: Int,
    /** The square behind a pawn that has just advanced by two, if it can be taken there, or -1. */
    val enPassant: Int,
    /** Moves by either side since the last capture or pawn move. */
    val quietMoves: Int,
) {
    private val side get() = if (whiteToMove) 1 else -1

    fun isInCheck(white: Boolean = whiteToMove): Boolean {
        val king = board.indexOf(if (white) KING else -KING)
        return king >= 0 && isAttacked(king, byWhite = !white)
    }

    fun isAttacked(square: Int, byWhite: Boolean): Boolean {
        val s = if (byWhite) 1 else -1
        val file = square and 7
        val rank = square shr 3
        fun at(f: Int, r: Int) = if (f in 0..7 && r in 0..7) board[r * 8 + f] else 0
        if (at(file - 1, rank - s) == PAWN * s || at(file + 1, rank - s) == PAWN * s) return true
        for (i in 0 until 8) {
            if (at(file + LEAPS[i * 2], rank + LEAPS[i * 2 + 1]) == KNIGHT * s) return true
            val df = DIRECTIONS[i * 2]
            val dr = DIRECTIONS[i * 2 + 1]
            val slider = if (i < 4) ROOK else BISHOP
            var f = file + df
            var r = rank + dr
            var distance = 1
            while (f in 0..7 && r in 0..7) {
                val piece = board[r * 8 + f]
                if (piece != 0) {
                    if (piece == slider * s || piece == QUEEN * s || (distance == 1 && piece == KING * s)) return true
                    break
                }
                f += df
                r += dr
                distance++
            }
        }
        return false
    }

    /** Moves that follow the movement of each piece, but may leave one's own king in check. */
    internal fun roughMoves(capturesOnly: Boolean = false): IntArray {
        val moves = IntArray(256)
        var count = 0
        fun add(from: Int, to: Int) {
            if (!capturesOnly || board[to] != 0) moves[count++] = from or (to shl 6)
        }
        for (from in 0..63) {
            val piece = board[from] * side
            if (piece <= 0) continue
            val file = from and 7
            val rank = from shr 3
            when (piece) {
                PAWN -> {
                    fun advance(to: Int) {
                        if (to shr 3 == 0 || to shr 3 == 7) {
                            for (promotion in QUEEN downTo KNIGHT) moves[count++] = from or (to shl 6) or (promotion shl 12)
                        } else moves[count++] = from or (to shl 6)
                    }
                    val ahead = from + 8 * side
                    if (board[ahead] == 0 && (!capturesOnly || ahead shr 3 == 0 || ahead shr 3 == 7)) {
                        advance(ahead)
                        if (!capturesOnly && rank == (if (whiteToMove) 1 else 6) && board[ahead + 8 * side] == 0) advance(ahead + 8 * side)
                    }
                    for (df in intArrayOf(-1, 1)) {
                        if (file + df !in 0..7) continue
                        val to = ahead + df
                        if (board[to] * side < 0 || to == enPassant) advance(to)
                    }
                }
                KNIGHT -> for (i in 0 until 8) {
                    val f = file + LEAPS[i * 2]
                    val r = rank + LEAPS[i * 2 + 1]
                    if (f in 0..7 && r in 0..7 && board[r * 8 + f] * side <= 0) add(from, r * 8 + f)
                }
                else -> for (i in (if (piece == BISHOP) 4 else 0) until (if (piece == ROOK) 4 else 8)) {
                    var f = file + DIRECTIONS[i * 2]
                    var r = rank + DIRECTIONS[i * 2 + 1]
                    while (f in 0..7 && r in 0..7 && board[r * 8 + f] * side <= 0) {
                        add(from, r * 8 + f)
                        if (piece == KING || board[r * 8 + f] != 0) break
                        f += DIRECTIONS[i * 2]
                        r += DIRECTIONS[i * 2 + 1]
                    }
                }
            }
        }
        if (!capturesOnly) {
            val home = if (whiteToMove) 0 else 56
            val rights = if (whiteToMove) castling else castling shr 2
            // The king may not castle out of, through or into check. The last case is checked with all other moves.
            fun free(vararg files: Int) = files.all { board[home + it] == 0 }
            if (rights and 3 != 0 && !isInCheck()) {
                if (rights and 1 != 0 && free(5, 6) && !isAttacked(home + 5, !whiteToMove)) add(home + 4, home + 6)
                if (rights and 2 != 0 && free(1, 2, 3) && !isAttacked(home + 3, !whiteToMove)) add(home + 4, home + 2)
            }
        }
        return moves.copyOf(count)
    }

    fun legalMoves(): List<Int> = roughMoves().filter { !play(it).isInCheck(whiteToMove) }

    fun play(move: Int): ChessPosition {
        val from = move and 63
        val to = move shr 6 and 63
        val promotion = move shr 12
        val next = board.copyOf()
        val piece = board[from]
        val kind = abs(piece)
        next[from] = 0
        next[to] = if (promotion != 0) promotion * side else piece
        if (kind == PAWN && to == enPassant) next[to - 8 * side] = 0
        if (kind == KING && abs(to - from) == 2) {
            val rookFrom = if (to > from) to + 1 else to - 2
            next[(from + to) / 2] = next[rookFrom]
            next[rookFrom] = 0
        }
        var behind = -1
        if (kind == PAWN && abs(to - from) == 16) {
            val file = to and 7
            val enemy = -PAWN * side
            if ((file > 0 && board[to - 1] == enemy) || (file < 7 && board[to + 1] == enemy)) behind = (from + to) / 2
        }
        return ChessPosition(
            next, !whiteToMove, castling and kept(from) and kept(to), behind,
            if (kind == PAWN || board[to] != 0) 0 else quietMoves + 1,
        )
    }

    /** Castling rights that survive a move from or to this square. */
    private fun kept(square: Int) = when (square) {
        0 -> 13
        4 -> 12
        7 -> 14
        56 -> 7
        60 -> 3
        63 -> 11
        else -> 15
    }

    /** Two positions with the same key are the same for the rule on repetitions. */
    fun key(): String = buildString(68) {
        for (piece in board) append('g' + piece)
        append(whiteToMove).append(castling).append(enPassant)
    }

    /** Whether nobody could ever give checkmate. */
    fun isDeadDraw(): Boolean {
        val others = board.indices.filter { board[it] != 0 && abs(board[it]) != KING }
        if (others.size <= 1) return others.all { abs(board[it]) == KNIGHT || abs(board[it]) == BISHOP }
        return others.all { abs(board[it]) == BISHOP } && others.map { ((it shr 3) + it) and 1 }.toSet().size == 1
    }

    companion object {
        const val PAWN = 1
        const val KNIGHT = 2
        const val BISHOP = 3
        const val ROOK = 4
        const val QUEEN = 5
        const val KING = 6
        private val LEAPS = intArrayOf(1, 2, 2, 1, 2, -1, 1, -2, -1, -2, -2, -1, -2, 1, -1, 2)
        private val DIRECTIONS = intArrayOf(0, 1, 1, 0, 0, -1, -1, 0, 1, 1, 1, -1, -1, -1, -1, 1)
        private const val LETTERS = "pnbrqk"

        fun start() = parse("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -")

        /** Reads the usual notation of positions (FEN). */
        fun parse(text: String): ChessPosition {
            val fields = text.split(' ')
            val board = IntArray(64)
            fields[0].split('/').forEachIndexed { i, row ->
                var square = (7 - i) * 8
                for (c in row) {
                    if (c.isDigit()) square += c - '0'
                    else board[square++] = (LETTERS.indexOf(c.lowercaseChar()) + 1) * (if (c.isUpperCase()) 1 else -1)
                }
            }
            return ChessPosition(
                board, fields[1] == "w", "KQkq".indices.sumOf { if ("KQkq"[it] in fields[2]) 1 shl it else 0 },
                if (fields[3] == "-") -1 else square(fields[3]), fields.getOrNull(4)?.toInt() ?: 0,
            )
        }

        fun square(name: String) = (name[1] - '1') * 8 + (name[0] - 'a')
        fun name(square: Int) = "${'a' + (square and 7)}${'1' + (square shr 3)}"

        /** "e2e4", or "e7e8q" for a promotion. */
        fun code(move: Int) = name(move and 63) + name(move shr 6 and 63) +
            (if (move shr 12 == 0) "" else LETTERS[(move shr 12) - 1].toString())
    }
}

enum class ChessEnd { CHECKMATE, RESIGNATION, STALEMATE, REPETITION, FIFTY_MOVES, MATERIAL, AGREEMENT }

/** A game of chess, which ends by itself as soon as it is decided or drawn. */
class ChessGame(start: ChessPosition = ChessPosition.start()) {
    var position = start
        private set
    val moves = mutableListOf<Int>()
    private val seen = mutableMapOf(start.key() to 1)
    var end: ChessEnd? = null
        private set

    /** True if White won, false if Black did, and null in a draw. */
    var whiteWon: Boolean? = null
        private set
    var legalMoves = start.legalMoves()
        private set

    /** Positions already met, which are to be avoided by whoever is winning. */
    val history: Set<String> get() = seen.keys

    fun play(code: String) = play(legalMoves.firstOrNull { ChessPosition.code(it) == code } ?: throw IllegalMoveException("ILLEGAL_MOVE"))

    fun play(move: Int) {
        if (end != null || move !in legalMoves) throw IllegalMoveException("ILLEGAL_MOVE")
        position = position.play(move)
        moves += move
        legalMoves = position.legalMoves()
        val times = seen.merge(position.key(), 1, Int::plus)!!
        if (legalMoves.isEmpty()) {
            if (position.isInCheck()) finish(ChessEnd.CHECKMATE, !position.whiteToMove) else finish(ChessEnd.STALEMATE, null)
        } else if (position.isDeadDraw()) finish(ChessEnd.MATERIAL, null)
        else if (times >= 3) finish(ChessEnd.REPETITION, null)
        else if (position.quietMoves >= 100) finish(ChessEnd.FIFTY_MOVES, null)
    }

    fun resign(white: Boolean) {
        if (end == null) finish(ChessEnd.RESIGNATION, !white)
    }

    fun agreeOnDraw() {
        if (end == null) finish(ChessEnd.AGREEMENT, null)
    }

    private fun finish(how: ChessEnd, winner: Boolean?) {
        end = how
        whiteWon = winner
        legalMoves = emptyList()
    }
}

/** Looks a few moves ahead, and keeps the line that wins the most material and the best squares. */
object ChessBot {
    private const val MATE = 1_000_000
    private val VALUES = intArrayOf(0, 100, 320, 330, 500, 900, 0)

    private class TimeUp : RuntimeException(null, null, false, false)

    fun choose(position: ChessPosition, history: Set<String>, level: BotLevel, random: Random): Int = when (level) {
        // Beginners look one move ahead, and misjudge what they see.
        BotLevel.EASY -> search(position, history, 1, 0, 160, random)
        BotLevel.NORMAL -> search(position, history, 3, 0, 25, random)
        BotLevel.HARD -> search(position, history, 12, 1300, 4, random)
    }

    /** How good the position is for the side to move, in hundredths of a pawn. */
    fun outlook(position: ChessPosition) = quiet(position, -MATE, MATE, Long.MAX_VALUE, 0)

    private fun search(position: ChessPosition, history: Set<String>, depth: Int, limitMs: Long, blur: Int, random: Random): Int {
        val deadline = if (limitMs == 0L) Long.MAX_VALUE else System.nanoTime() + limitMs * 1_000_000
        var moves = position.legalMoves().shuffled(random)
        if (moves.size == 1) return moves[0]
        val blurs = moves.associateWith { random.nextInt(blur * 2 + 1) - blur }
        moves = moves.sortedByDescending { gain(position, it) }
        var best = moves[0]
        for (d in 1..depth) {
            var alpha = -MATE * 2
            val scores = HashMap<Int, Int>()
            try {
                for (move in moves) {
                    val next = position.play(move)
                    // Moves cut short score this floor at most, and their blur must not put them ahead.
                    val floor = alpha - 2 * blur - 1
                    val score = (if (next.key() in history) 0
                    else -negamax(next, d - 1, -MATE * 2, -maxOf(floor, -MATE * 2), deadline, 1)) + blurs.getValue(move)
                    scores[move] = score
                    if (score > alpha) alpha = score
                }
            } catch (e: TimeUp) {
                // A deeper look that could not be finished still counts if it found better than the previous best.
                scores.maxByOrNull { it.value }?.let { if (best in scores) best = it.key }
                break
            }
            best = moves.maxBy { scores.getValue(it) }
            moves = listOf(best) + (moves - best)
            if (abs(scores.getValue(best)) > MATE - 1000) break
        }
        return best
    }

    private fun negamax(position: ChessPosition, depth: Int, floor: Int, ceiling: Int, deadline: Long, ply: Int): Int {
        if (depth <= 0) return quiet(position, floor, ceiling, deadline, 0)
        if (deadline != Long.MAX_VALUE && System.nanoTime() > deadline) throw TimeUp()
        if (position.quietMoves >= 100) return 0
        var alpha = floor
        var any = false
        for (move in ordered(position, position.roughMoves())) {
            val next = position.play(move)
            if (next.isInCheck(position.whiteToMove)) continue
            any = true
            val score = -negamax(next, depth - 1, -ceiling, -alpha, deadline, ply + 1)
            if (score >= ceiling) return score
            if (score > alpha) alpha = score
        }
        if (!any) return if (position.isInCheck()) ply - MATE else 0
        return alpha
    }

    /** Plays the captures out, so as not to stop in the middle of an exchange. */
    private fun quiet(position: ChessPosition, floor: Int, ceiling: Int, deadline: Long, depth: Int): Int {
        if (deadline != Long.MAX_VALUE && System.nanoTime() > deadline) throw TimeUp()
        val now = evaluate(position)
        if (now >= ceiling || depth >= 8) return now
        var alpha = maxOf(floor, now)
        for (move in ordered(position, position.roughMoves(capturesOnly = true))) {
            // Too little to win back what is missing.
            if (now + VALUES[abs(position.board[move shr 6 and 63])] + VALUES[move shr 12] + 200 < alpha) continue
            val next = position.play(move)
            if (next.isInCheck(position.whiteToMove)) continue
            val score = -quiet(next, -ceiling, -alpha, deadline, depth + 1)
            if (score >= ceiling) return score
            if (score > alpha) alpha = score
        }
        return alpha
    }

    /** The most valuable captures by the least valuable pieces come first. */
    private fun gain(position: ChessPosition, move: Int): Int {
        val taken = VALUES[abs(position.board[move shr 6 and 63])]
        return (if (taken > 0) taken * 10 - VALUES[abs(position.board[move and 63])] + 1000 else 0) + VALUES[move shr 12] * 10
    }

    private fun ordered(position: ChessPosition, moves: IntArray): IntArray {
        // Sorted as single numbers: the gain first, then the move.
        val keys = LongArray(moves.size) { (-gain(position, moves[it]).toLong() shl 16) or moves[it].toLong() }
        keys.sort()
        return IntArray(moves.size) { (keys[it] and 0xffff).toInt() }
    }

    private fun evaluate(position: ChessPosition): Int {
        val board = position.board
        var heavy = 0
        for (piece in board) if (abs(piece) in ChessPosition.KNIGHT..ChessPosition.QUEEN) heavy += VALUES[abs(piece)]
        val endgame = heavy < 2600
        var score = 0
        for (square in 0..63) {
            val piece = board[square]
            if (piece == 0) continue
            val white = piece > 0
            val file = square and 7
            val rank = if (white) square shr 3 else 7 - (square shr 3)
            // 0 on the edges, 3 in the center.
            val center = minOf(file, 7 - file, minOf(rank, 7 - rank))
            val kind = abs(piece)
            val place = when (kind) {
                ChessPosition.PAWN -> if (endgame) rank * rank * 3 else rank * 4 + (if (file in 3..4) rank * 6 else 0)
                ChessPosition.KNIGHT -> center * 14 - 20
                ChessPosition.BISHOP -> center * 7 - (if (rank == 0) 12 else 0)
                ChessPosition.ROOK -> (if (rank == 6) 20 else 0) + (if (file in 3..4) 6 else 0)
                ChessPosition.QUEEN -> center * 3
                else -> if (endgame) center * 12 else (if (file == 6 || file == 2) 30 else 0) - rank * 20 - (if (file in 3..5) 8 else 0)
            }
            score += if (white) VALUES[kind] + place else -VALUES[kind] - place
        }
        return if (position.whiteToMove) score else -score
    }
}
