package offlinepoker.engine

import java.util.Random

/**
 * Petits chevaux: bring every horse around the track and up the ladder. A horse is at -1 in its stable, then at 0
 * to 55 on the track, counted from its own start, and then at 56 to 61 on its ladder, where 61 is home.
 */
class Ludo(
    val players: Int,
    horses: Int,
    private val rollDie: () -> Int,
    first: Int = 0,
) {
    val horses = List(players) { IntArray(horses) { -1 } }
    var current = first
        private set

    /** The roll to play, or 0 if the dice has to be rolled. */
    var die = 0
        private set
    var winner = -1
        private set

    /** Corner of the board that each player starts from: two players sit opposite each other. */
    fun corner(player: Int) = if (players == 2) player * 2 else player

    /** The cell of the track for a horse, from 0 to 55, or -1 if it is elsewhere. */
    fun cell(player: Int, progress: Int) = if (progress !in 0..55) -1 else (progress + corner(player) * 14) % 56

    fun target(player: Int, horse: Int, die: Int): Int? {
        val from = horses[player][horse]
        val to = if (from < 0) (if (die == 6) 0 else return null) else from + die
        if (to > HOME || (to != HOME && horses[player].any { it == to })) return null
        return to
    }

    val movable get() = if (die == 0) emptyList() else horses[current].indices.filter { target(current, it, die) != null }

    /** Returns false if nothing can be played with the result, which ends the turn. */
    fun roll(player: Int): Boolean {
        if (winner >= 0 || player != current || die != 0) illegal()
        die = rollDie()
        return movable.isNotEmpty()
    }

    /** To be called after a roll that nobody can play. */
    fun pass() {
        if (die == 0 || movable.isNotEmpty()) illegal()
        endTurn()
    }

    /** Returns the players whose horse is sent back to the stable. */
    fun move(player: Int, horse: Int): List<Int> {
        if (winner >= 0 || player != current || horse !in movable) illegal()
        val to = target(player, horse, die)!!
        horses[player][horse] = to
        val victims = mutableListOf<Int>()
        val cell = cell(player, to)
        if (cell >= 0) for (other in 0 until players) if (other != player) for (i in horses[other].indices) {
            if (cell(other, horses[other][i]) == cell) {
                horses[other][i] = -1
                victims += other
            }
        }
        if (horses[player].all { it == HOME }) winner = player else endTurn()
        return victims
    }

    private fun endTurn() {
        if (die != 6) current = (current + 1) % players
        die = 0
    }

    private fun illegal(): Nothing = throw IllegalMoveException("ILLEGAL_MOVE")

    companion object {
        const val HOME = 61
    }
}

object LudoBot {
    fun choose(game: Ludo, level: BotLevel, random: Random): Int {
        val player = game.current
        if (level == BotLevel.EASY) return game.movable[random.nextInt(game.movable.size)]
        /** Enemy horses that could reach this cell with their next roll. */
        fun danger(progress: Int): Int {
            val cell = game.cell(player, progress)
            if (cell < 0) return 0
            return (0 until game.players).filter { it != player }.sumOf { other ->
                game.horses[other].count { it >= 0 && (1..6).any { die -> it + die <= 55 && game.cell(other, it + die) == cell } } +
                    (if (cell == game.cell(other, 0) && game.horses[other].any { it < 0 }) 1 else 0)
            }
        }
        return game.movable.maxBy { horse ->
            val from = game.horses[player][horse]
            val to = game.target(player, horse, game.die)!!
            val cell = game.cell(player, to)
            var score = to * 0.3
            if (from < 0) score += 25.0
            if (to >= 56 && from < 56) score += 20.0
            if (to == Ludo.HOME) score += 25.0
            for (other in 0 until game.players) if (other != player && cell >= 0) {
                for (progress in game.horses[other]) if (game.cell(other, progress) == cell) score += 20 + progress
            }
            if (level == BotLevel.HARD) score += (danger(from) - danger(to)) * (8 + maxOf(from, 0) * 0.3)
            score
        }
    }
}
