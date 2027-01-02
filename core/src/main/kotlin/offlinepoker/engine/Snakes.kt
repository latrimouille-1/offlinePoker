package offlinepoker.engine

import java.util.Random

/** Snakes in a closed field. The last one alive wins. Directions are up, right, down and left. */
class Snakes(val width: Int, val height: Int, val players: Int, private val random: Random) {
    /** From the head to the tail. */
    val bodies: List<ArrayDeque<Int>>
    val directions = IntArray(players)
    val alive = BooleanArray(players) { true }
    private val growing = IntArray(players)
    private val queues = List(players) { ArrayDeque<Int>() }
    val food = mutableSetOf<Int>()

    /** How far the walls have moved in. */
    var margin = 0
        private set

    /** The players in the order of their deaths. Those who die together are in the same list. */
    val deaths = mutableListOf<List<Int>>()
    val over get() = alive.count { it } <= 1

    init {
        // Facing each other on the left and right sides.
        bodies = List(players) { player ->
            val left = player % 2 == 0
            val rows = (players + 1 - player % 2) / 2
            val y = height * (player / 2 * 2 + 1) / (rows * 2)
            directions[player] = if (left) 1 else 3
            ArrayDeque(List(4) { i -> y * width + if (left) 5 - i else width - 6 + i })
        }
        repeat(players) { addFood() }
    }

    fun next(cell: Int, direction: Int): Int {
        val x = cell % width + DX[direction]
        val y = cell / width + DY[direction]
        return if (x < margin || y < margin || x >= width - margin || y >= height - margin) -1 else y * width + x
    }

    /** Turns are kept in order, so that two quick swipes make a U-turn. */
    fun turn(player: Int, direction: Int) {
        val queue = queues[player]
        val last = queue.lastOrNull() ?: directions[player]
        if (direction !in 0..3 || direction % 2 == last % 2 || queue.size >= 2) return
        queue.addLast(direction)
    }

    private fun addFood() {
        val taken = bodies.orEmpty().flatten().toSet() + food
        repeat(50) {
            val x = margin + 1 + random.nextInt(maxOf(1, width - 2 * margin - 2))
            val y = margin + 1 + random.nextInt(maxOf(1, height - 2 * margin - 2))
            if (y * width + x !in taken) {
                food += y * width + x
                return
            }
        }
    }

    fun occupied(): BooleanArray {
        val cells = BooleanArray(width * height)
        for (player in 0 until players) if (alive[player]) for (cell in bodies[player]) cells[cell] = true
        return cells
    }

    fun step() {
        val heads = IntArray(players) { player ->
            if (!alive[player]) return@IntArray -1
            queues[player].removeFirstOrNull()?.let { directions[player] = it }
            next(bodies[player].first(), directions[player])
        }
        for (player in 0 until players) {
            if (!alive[player]) continue
            if (heads[player] in food) growing[player] += 3
            if (growing[player] > 0) growing[player]-- else bodies[player].removeLast()
        }
        val cells = occupied()
        val dead = (0 until players).filter { player ->
            alive[player] && (heads[player] < 0 || cells[heads[player]] || (0 until players).any { it != player && alive[it] && heads[it] == heads[player] })
        }
        for (player in 0 until players) if (alive[player] && player !in dead) bodies[player].addFirst(heads[player])
        bury(dead)
        val eaten = heads.filter { it in food }.toSet()
        food -= eaten
        repeat(eaten.size) { addFood() }
    }

    /** Moves the walls in by one cell. */
    fun shrink() {
        if (margin * 2 + 6 >= minOf(width, height)) return
        margin++
        fun outside(cell: Int) = cell % width < margin || cell / width < margin || cell % width >= width - margin || cell / width >= height - margin
        bury((0 until players).filter { alive[it] && outside(bodies[it].first()) })
        val lost = food.filter(::outside)
        food -= lost.toSet()
        repeat(lost.size) { addFood() }
        // What is left outside is cut.
        for (body in bodies) while (body.size > 1 && outside(body.last())) body.removeLast()
    }

    fun kill(player: Int) = bury(listOf(player).filter { alive[it] })

    private fun bury(dead: List<Int>) {
        if (dead.isEmpty()) return
        for (player in dead) alive[player] = false
        deaths += dead
    }

    companion object {
        val DX = intArrayOf(0, 1, 0, -1)
        val DY = intArrayOf(-1, 0, 1, 0)
    }
}

object SnakeBot {
    fun choose(game: Snakes, player: Int, level: BotLevel, random: Random): Int {
        val current = game.directions[player]
        if (random.nextInt(100) < when (level) { BotLevel.EASY -> 8; BotLevel.NORMAL -> 2; BotLevel.HARD -> 0 }) return current
        val head = game.bodies[player].first()
        val cells = game.occupied()
        // Cells that another head could reach at the same time.
        val risky = (0 until game.players).filter { it != player && game.alive[it] }
            .flatMap { other -> (0..3).map { game.next(game.bodies[other].first(), it) } }.toSet()
        val depth = when (level) { BotLevel.EASY -> 15; BotLevel.NORMAL -> 60; BotLevel.HARD -> 250 }
        var best = current
        var bestScore = Int.MIN_VALUE
        for (direction in listOf(current, (current + 1) % 4, (current + 3) % 4)) {
            val cell = game.next(head, direction)
            if (cell < 0 || cells[cell]) continue
            val room = room(game, cells, cell, depth)
            val need = minOf(depth, game.bodies[player].size + 5)
            val distance = game.food.minOfOrNull { kotlin.math.abs(it % game.width - cell % game.width) + kotlin.math.abs(it / game.width - cell / game.width) } ?: 0
            val score = (if (room >= need) 1000 else room * 10) - distance * 2 - (if (cell in risky) 300 else 0) + random.nextInt(2)
            if (score > bestScore) {
                bestScore = score
                best = direction
            }
        }
        return best
    }

    private fun room(game: Snakes, cells: BooleanArray, start: Int, limit: Int): Int {
        val seen = hashSetOf(start)
        val queue = ArrayDeque(listOf(start))
        while (queue.isNotEmpty() && seen.size < limit) {
            val cell = queue.removeFirst()
            for (direction in 0..3) {
                val next = game.next(cell, direction)
                if (next >= 0 && !cells[next] && seen.add(next)) queue.addLast(next)
            }
        }
        return seen.size
    }
}
