package offlinepoker

import offlinepoker.engine.BattleshipBot
import offlinepoker.engine.BotLevel
import offlinepoker.engine.Checkers
import offlinepoker.engine.ConnectFour
import offlinepoker.engine.Duel
import offlinepoker.engine.DuelBot
import offlinepoker.engine.Fleet
import offlinepoker.engine.IllegalMoveException
import offlinepoker.engine.Ludo
import offlinepoker.engine.LudoBot
import offlinepoker.engine.Reversi
import offlinepoker.engine.Ship
import offlinepoker.engine.Yams
import offlinepoker.engine.YamsBot
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class FamilyGamesTest {
    private val random = Random(7)

    private fun count(position: Duel, depth: Int): Long =
        if (depth == 0) 1 else position.moves.sumOf { count(position.play(it), depth - 1) }

    /** The known numbers of possible games, which only come out right if every rule is right. */
    @Test
    fun everyMoveIsGenerated() {
        fun check(position: Duel, vararg counts: Long) =
            counts.forEachIndexed { i, expected -> assertEquals(expected, count(position, i + 1), "${position::class.simpleName} ${i + 1}") }
        check(ConnectFour(), 7, 49, 343, 2401, 16807, 117649, 823536)
        check(Reversi(), 4, 12, 56, 244, 1396, 8200, 55092)
        check(Checkers(), 9, 81, 658, 4265, 27117, 167140)
    }

    @Test
    fun fourInARow() {
        var game: Duel = ConnectFour()
        for (column in listOf(0, 1, 0, 1, 0, 1, 0)) game = game.play(game.moves.first { it[0] % 7 == column })
        assertEquals(1 to 4, game.winner to game.highlight.size)
        assertTrue(game.over)
    }

    @Test
    fun checkersTakeTheMostAndFlyAsKings() {
        fun board(vararg pieces: Pair<Int, Int>) = IntArray(100).also { for ((cell, piece) in pieces) it[cell] = piece }
        // One piece to the left, or two to the right.
        val choice = Checkers(board(65 to 1, 54 to -1, 56 to -1, 38 to -1))
        assertEquals(listOf("65-47-29"), choice.moves.map(Duel::code))
        assertEquals(listOf(56, 38), choice.taken(choice.moves[0]))
        val king = Checkers(board(90 to 2, 45 to -1))
        assertEquals(setOf("90-36", "90-27", "90-18", "90-9"), king.moves.map(Duel::code).toSet())
        // A man only becomes a king where it stops, and it may take backwards.
        val through = Checkers(board(21 to 1, 12 to -1, 14 to -1))
        assertEquals(listOf("21-3-25"), through.moves.map(Duel::code))
        assertEquals(1, through.play(through.moves[0]).board[25])
    }

    private fun match(start: () -> Duel, strong: BotLevel, weak: BotLevel, games: Int): Double = (0 until games).sumOf { i ->
        var game = start()
        val side = if (i % 2 == 0) 1 else -1
        while (!game.over) game = game.play(DuelBot.choose(game, if (game.turn == side) strong else weak, random))
        (game.winner * side + 1) / 2.0
    } / games

    @Test
    fun betterBotsWinTheirDuels() {
        for (start in listOf(::ConnectFour, ::Reversi, ::Checkers)) {
            val result = match({ if (start === ::ConnectFour) ConnectFour() else if (start === ::Reversi) Reversi() else Checkers() }, BotLevel.NORMAL, BotLevel.EASY, 20)
            println("${start.name}: normal against easy $result")
            assertTrue(result >= 0.7, "$result")
        }
    }

    @Test
    fun battleships() {
        assertFailsWith<IllegalMoveException> { Fleet(List(5) { Ship(it * 10, 3, false) }) }
        assertFailsWith<IllegalMoveException> { Fleet(listOf(5, 4, 3, 3, 2).mapIndexed { i, size -> Ship(i * 10 + 7, size, false) }) }
        val averages = BotLevel.entries.map { level ->
            List(60) {
                val fleet = Fleet.random(random)
                while (!fleet.destroyed) fleet.fire(BattleshipBot.choose(fleet.known(), level, random))
                fleet.shots.size
            }.average()
        }
        println("Battleship, shots needed: $averages")
        assertTrue(averages[2] < averages[1] && averages[1] < averages[0] && averages[2] < 50)
    }

    @Test
    fun yamsScores() {
        fun score(line: Yams.Line, vararg dice: Int) = Yams.score(line, dice.toList())
        assertEquals(9, score(Yams.Line.THREES, 3, 3, 3, 1, 2))
        assertEquals(listOf(20, 0), listOf(score(Yams.Line.THREE_OF_A_KIND, 5, 5, 5, 1, 4), score(Yams.Line.FOUR_OF_A_KIND, 5, 5, 5, 1, 4)))
        assertEquals(listOf(25, 0), listOf(score(Yams.Line.FULL_HOUSE, 2, 2, 3, 3, 3), score(Yams.Line.FULL_HOUSE, 2, 2, 3, 3, 4)))
        assertEquals(listOf(30, 0), listOf(score(Yams.Line.SMALL_STRAIGHT, 2, 3, 4, 5, 5), score(Yams.Line.LARGE_STRAIGHT, 2, 3, 4, 5, 5)))
        assertEquals(listOf(40, 50), listOf(score(Yams.Line.LARGE_STRAIGHT, 2, 3, 4, 5, 6), score(Yams.Line.YAMS, 4, 4, 4, 4, 4)))
        val averages = BotLevel.entries.map { level ->
            val games = if (level == BotLevel.HARD) 60 else 200
            val game = Yams(games) { random.nextInt(6) + 1 }
            while (!game.over) {
                val open = Yams.Line.entries.filter { it !in game.sheets[game.current] }
                game.roll(game.current, emptySet())
                while (game.rollsLeft > 0) {
                    val kept = YamsBot.keep(open, game.dice, game.rollsLeft, level, random)
                    if (kept.size == 5) break
                    game.roll(game.current, kept)
                }
                game.write(game.current, YamsBot.bestLine(open, game.dice))
            }
            (0 until games).map(game::total).average()
        }
        println("Yams, average totals: $averages")
        assertTrue(averages[2] > 215 && averages[1] > averages[0])
    }

    @Test
    fun horsesRunHome() {
        val dice = ArrayDeque(listOf(3, 6, 5, 6, 1))
        val game = Ludo(2, 1, { dice.removeFirst() })
        assertEquals(false, game.roll(0), "a six is needed to leave the stable")
        game.pass()
        game.roll(1)
        game.move(1, 0)
        assertEquals(1, game.current, "a six plays again")
        game.roll(1)
        game.move(1, 0)
        assertEquals(5 + 28, game.cell(1, game.horses[1][0]))
        // Landing on another horse sends it home.
        game.roll(0)
        game.horses[0][0] = 32 - 6 + 0
        game.move(0, 0)
        game.roll(0)
        assertEquals(listOf(1), game.move(0, 0))
        assertEquals(-1, game.horses[1][0])

        val wins = (0 until 600).count { i ->
            val match = Ludo(4, 2, { random.nextInt(6) + 1 }, i % 4)
            while (match.winner < 0) {
                if (match.roll(match.current)) match.move(match.current, LudoBot.choose(match, if (match.current == 0) BotLevel.HARD else BotLevel.EASY, random))
                else match.pass()
            }
            match.winner == 0
        }
        println("Petits chevaux, a hard bot wins $wins of 600 games against three easy ones")
        assertTrue(wins > 190)
    }
}
