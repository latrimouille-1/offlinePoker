package offlinepoker

import offlinepoker.engine.BotLevel
import offlinepoker.engine.ChessBot
import offlinepoker.engine.ChessEnd
import offlinepoker.engine.ChessGame
import offlinepoker.engine.ChessPosition
import offlinepoker.engine.IllegalMoveException
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ChessTest {
    private fun count(position: ChessPosition, depth: Int): Long =
        if (depth == 0) 1 else position.legalMoves().sumOf { count(position.play(it), depth - 1) }

    /** The known numbers of possible games, which only come out right if every rule is right. */
    @Test
    fun everyMoveIsGenerated() {
        fun check(position: String, vararg counts: Long) = counts.forEachIndexed { i, expected ->
            assertEquals(expected, count(ChessPosition.parse(position), i + 1), "$position, depth ${i + 1}")
        }
        check("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -", 20, 400, 8902, 197281)
        // Castling, en passant, promotions and pins.
        check("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -", 48, 2039, 97862)
        check("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -", 14, 191, 2812, 43238)
        check("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq -", 6, 264, 9467)
        check("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ -", 44, 1486, 62379)
    }

    private fun play(moves: String, start: ChessPosition = ChessPosition.start()) =
        ChessGame(start).apply { moves.split(' ').forEach(::play) }

    @Test
    fun endsOfTheGame() {
        val mate = play("f2f3 e7e5 g2g4 d8h4")
        assertEquals(ChessEnd.CHECKMATE to false, mate.end to mate.whiteWon)
        assertFailsWith<IllegalMoveException> { mate.play("a2a3") }

        val stalemate = play("g5g6", ChessPosition.parse("7k/5K2/8/6Q1/8/8/8/8 w - -"))
        assertEquals(ChessEnd.STALEMATE to null, stalemate.end to stalemate.whiteWon)

        val repetition = play("g1f3 g8f6 f3g1 f6g8 g1f3 g8f6 f3g1 f6g8")
        assertEquals(ChessEnd.REPETITION, repetition.end)
        assertEquals(ChessEnd.MATERIAL, play("e1e2", ChessPosition.parse("4k3/8/8/8/8/8/4r3/4K1N1 w - -")).end)
        assertEquals(ChessEnd.FIFTY_MOVES, play("a1a2", ChessPosition.parse("4k3/8/8/8/8/8/8/R3K3 w - - 99")).end)
        assertFailsWith<IllegalMoveException> { play("e2e5") }
    }

    @Test
    fun botsFindCheckmatesAndHangingPieces() {
        fun best(position: String, level: BotLevel) =
            ChessPosition.code(ChessBot.choose(ChessPosition.parse(position), emptySet(), level, Random(1)))
        assertEquals("a1a8", best("6k1/5ppp/8/8/8/8/8/R5K1 w - -", BotLevel.NORMAL))
        // Mate in two, with a rook sacrifice on the last rank.
        val game = ChessGame(ChessPosition.parse("r5k1/5ppp/8/8/8/8/3R1PPP/3R2K1 w - -"))
        while (game.end == null) game.play(ChessBot.choose(game.position, game.history, BotLevel.HARD, Random(2)))
        assertEquals(ChessEnd.CHECKMATE to true, game.end to game.whiteWon)
        assertTrue(game.moves.size <= 3)
        assertEquals("d4d5", best("4k3/8/8/3q4/3R4/8/8/4K3 w - -", BotLevel.NORMAL))
    }

    @Test
    fun betterBotsWin() {
        val random = Random(3)
        fun score(strong: BotLevel, weak: BotLevel, games: Int): Double = (0 until games).sumOf { i ->
            val game = ChessGame()
            while (game.end == null && game.moves.size < 160) {
                val level = if (game.position.whiteToMove == (i % 2 == 0)) strong else weak
                game.play(ChessBot.choose(game.position, game.history, level, random))
            }
            when (game.whiteWon) { null -> 0.5; (i % 2 == 0) -> 1.0; else -> 0.0 }
        } / games
        val normal = score(BotLevel.NORMAL, BotLevel.EASY, 12)
        println("Chess, normal against easy bots: $normal")
        assertTrue(normal > 0.75, "$normal")
    }
}
