package offlinepoker.engine

import java.util.Random

/** A maze of pillars and crates, where players drop bombs. The last one alive wins. */
class BombMaze(val players: Int, private val random: Random) {
    enum class Cell { FREE, WALL, CRATE, MORE_BOMBS, MORE_FIRE, MORE_SPEED }

    class Player(var cell: Int) {
        /** The cell being walked to, or the current one. */
        var target = cell
        /** From 0 to 1, on the way to [target]. */
        var progress = 0.0
        var alive = true
        var bombs = 1
        var fire = 2
        var speed = 0

        /** What the player asks for: a direction, or -1. */
        var wanted = -1
        /** The cell where the player is hit. */
        val near get() = if (progress >= 0.5) target else cell
    }

    class Bomb(val cell: Int, val owner: Int, val fire: Int, var left: Int)

    val cells = Array(WIDTH * HEIGHT) { i ->
        if (i % WIDTH % 2 == 1 && i / WIDTH % 2 == 1) Cell.WALL else if (random.nextInt(100) < 72) Cell.CRATE else Cell.FREE
    }
    val people: List<Player>
    val bombs = mutableListOf<Bomb>()

    /** Time left for the flames in each burning cell. */
    val flames = mutableMapOf<Int, Int>()
    val deaths = mutableListOf<List<Int>>()
    var elapsed = 0
        private set
    private val falling = spiral()
    val over get() = people.count { it.alive } <= 1

    init {
        val starts = listOf(0, WIDTH * HEIGHT - 1, WIDTH - 1, WIDTH * (HEIGHT - 1), 6 * WIDTH, 7 * WIDTH - 1, 4, WIDTH * (HEIGHT - 1) + 6)
        people = List(players) { Player(starts[it]) }
        for (start in starts.take(players)) {
            cells[start] = Cell.FREE
            for (direction in 0..3) next(start, direction).let { if (it >= 0 && cells[it] != Cell.WALL) cells[it] = Cell.FREE }
        }
    }

    fun next(cell: Int, direction: Int): Int {
        val x = cell % WIDTH + Snakes.DX[direction]
        val y = cell / WIDTH + Snakes.DY[direction]
        return if (x < 0 || y < 0 || x >= WIDTH || y >= HEIGHT) -1 else y * WIDTH + x
    }

    fun isFree(cell: Int) = cell >= 0 && cells[cell] != Cell.WALL && cells[cell] != Cell.CRATE && bombs.none { it.cell == cell }

    fun drop(player: Int) {
        val person = people[player]
        val cell = person.near
        if (!person.alive || bombs.count { it.owner == player } >= person.bombs || bombs.any { it.cell == cell }) return
        bombs += Bomb(cell, player, person.fire, FUSE_MS)
    }

    /** The cells reached by a bomb, itself included. */
    fun blast(cell: Int, fire: Int): List<Int> = buildList {
        add(cell)
        for (direction in 0..3) {
            var at = cell
            for (i in 1..fire) {
                at = next(at, direction)
                if (at < 0 || cells[at] == Cell.WALL) break
                add(at)
                if (cells[at] == Cell.CRATE) break
            }
        }
    }

    fun step(ms: Int) {
        elapsed += ms
        for (person in people) if (person.alive) walk(person, ms)
        flames.entries.removeIf { entry -> entry.setValue(entry.value - ms); entry.value <= 0 }
        for (bomb in bombs) bomb.left -= ms
        explode()
        while (elapsed >= SUDDEN_DEATH_MS + (FALLEN_MS * (fallen + 1)) && fallen < falling.size) cells[falling[fallen++]] = Cell.WALL
        val dead = people.indices.filter { people[it].alive && (people[it].near in flames || cells[people[it].near] == Cell.WALL) }
        for (player in dead) people[player].alive = false
        if (dead.isNotEmpty()) deaths += dead
    }

    private var fallen = 0

    /** The next cells that turn into walls. */
    fun isAboutToFall(cell: Int) = elapsed > SUDDEN_DEATH_MS - 4000 && falling.subList(fallen, minOf(fallen + 14, falling.size)).contains(cell)

    private fun walk(person: Player, ms: Int) {
        // One can turn back in the middle of the way.
        if (person.target != person.cell && person.wanted >= 0 && next(person.target, person.wanted) == person.cell) {
            val cell = person.cell
            person.cell = person.target
            person.target = cell
            person.progress = 1 - person.progress
        }
        if (person.target == person.cell) {
            if (person.wanted < 0) return
            val next = next(person.cell, person.wanted)
            if (!isFree(next)) return
            person.target = next
            person.progress = 0.0
        }
        if (person.progress < 0.5 && !isFree(person.target)) {
            // Something appeared on the way.
            person.target = person.cell
            person.progress = 0.0
            return
        }
        person.progress += ms.toDouble() / (230 - 25 * person.speed)
        if (person.progress < 1) return
        person.cell = person.target
        person.progress = 0.0
        when (cells[person.cell]) {
            Cell.MORE_BOMBS -> person.bombs = minOf(person.bombs + 1, 6)
            Cell.MORE_FIRE -> person.fire = minOf(person.fire + 1, 8)
            Cell.MORE_SPEED -> person.speed = minOf(person.speed + 1, 4)
            else -> return
        }
        cells[person.cell] = Cell.FREE
    }

    private fun explode() {
        val queue = ArrayDeque(bombs.filter { it.left <= 0 })
        val crates = mutableSetOf<Int>()
        while (queue.isNotEmpty()) {
            val bomb = queue.removeFirst()
            if (!bombs.remove(bomb)) continue
            for (cell in blast(bomb.cell, bomb.fire)) {
                flames[cell] = FLAME_MS
                if (cells[cell] == Cell.CRATE) crates += cell
                else if (cells[cell] != Cell.FREE) cells[cell] = Cell.FREE
                bombs.filter { it.cell == cell }.forEach(queue::addLast)
            }
        }
        for (cell in crates) {
            cells[cell] = when (random.nextInt(100)) {
                in 0..12 -> Cell.MORE_BOMBS
                in 13..25 -> Cell.MORE_FIRE
                in 26..34 -> Cell.MORE_SPEED
                else -> Cell.FREE
            }
        }
    }

    fun kill(player: Int) {
        if (!people[player].alive) return
        people[player].alive = false
        deaths += listOf(player)
    }

    /** All the cells, from the outside to the middle. */
    private fun spiral(): List<Int> = buildList {
        for (ring in 0..minOf(WIDTH, HEIGHT) / 2) {
            val right = WIDTH - 1 - ring
            val bottom = HEIGHT - 1 - ring
            for (x in ring..right) add(ring * WIDTH + x)
            for (y in ring + 1..bottom) add(y * WIDTH + right)
            for (x in right - 1 downTo ring) add(bottom * WIDTH + x)
            for (y in bottom - 1 downTo ring + 1) add(y * WIDTH + ring)
        }
    }.distinct()

    companion object {
        const val WIDTH = 11
        const val HEIGHT = 13
        const val FUSE_MS = 2500
        const val FLAME_MS = 450
        const val SUDDEN_DEATH_MS = 90_000
        const val FALLEN_MS = 350
    }
}

object BombBot {
    /** What a bot does when it stands in the middle of a cell: a direction or -1, and whether it drops a bomb. */
    fun choose(game: BombMaze, player: Int, level: BotLevel, random: Random): Pair<Int, Boolean> {
        val me = game.people[player]
        val careless = when (level) { BotLevel.EASY -> 12; BotLevel.NORMAL -> 2; BotLevel.HARD -> 0 }
        if (random.nextInt(100) < careless) return random.nextInt(5) - 1 to false
        val danger = danger(game, null)
        val step = 230 - 25 * me.speed
        val routes = routes(game, me.cell, danger, step)
        fun safe(cell: Int) = cell !in danger && cell !in game.flames && !game.isAboutToFall(cell)
        if (!safe(me.cell)) return toward(routes, routes.keys.firstOrNull(::safe)) to false

        val rivals = game.people.filter { it.alive && it !== me }.map { it.near }
        fun worth(cell: Int): Int {
            val reach = game.blast(cell, me.fire)
            return reach.count { game.cells[it] == BombMaze.Cell.CRATE } + 4 * reach.count { it in rivals }
        }
        val mayDrop = game.bombs.count { it.owner == player } < me.bombs
        if (mayDrop && worth(me.cell) > 0) {
            // Only with a way out.
            val after = danger(game, BombMaze.Bomb(me.cell, player, me.fire, BombMaze.FUSE_MS))
            val wayOut = routes(game, me.cell, after, step).keys.firstOrNull { it !in after && safe(it) }
            if (wayOut != null) return toward(routes(game, me.cell, after, step), wayOut) to true
        }
        val goal = routes.entries.filter { safe(it.key) && it.key != me.cell }.maxByOrNull { (cell, route) ->
            val bonus = if (game.cells[cell] in BONUSES) 6 else 0
            (bonus + minOf(worth(cell), 5)) * 10 - route.size * 6 + random.nextInt(4)
        }?.key
        if (level == BotLevel.EASY && random.nextInt(3) == 0) return -1 to false
        val direction = toward(routes, goal)
        // Waiting is better than walking into flames.
        return (if (direction >= 0 && !safe(game.next(me.cell, direction))) -1 else direction) to false
    }

    private val BONUSES = setOf(BombMaze.Cell.MORE_BOMBS, BombMaze.Cell.MORE_FIRE, BombMaze.Cell.MORE_SPEED)

    /** When each threatened cell burns. Bombs set each other off. */
    private fun danger(game: BombMaze, added: BombMaze.Bomb?): Map<Int, Int> {
        val times = mutableMapOf<Int, Int>()
        for (bomb in (game.bombs + listOfNotNull(added)).sortedBy { it.left }) {
            val time = minOf(bomb.left, times[bomb.cell] ?: Int.MAX_VALUE)
            for (cell in game.blast(bomb.cell, bomb.fire)) times.merge(cell, time, ::minOf)
        }
        return times
    }

    /** The shortest way to each cell that can be reached without burning. */
    private fun routes(game: BombMaze, start: Int, danger: Map<Int, Int>, step: Int): Map<Int, List<Int>> {
        val routes = linkedMapOf(start to emptyList<Int>())
        val queue = ArrayDeque(listOf(start))
        while (queue.isNotEmpty()) {
            val cell = queue.removeFirst()
            val route = routes.getValue(cell)
            for (direction in 0..3) {
                val next = game.next(cell, direction)
                if (!game.isFree(next) || next in routes) continue
                val from = route.size * step
                val burns = danger[next]
                if (burns != null && from < burns + BombMaze.FLAME_MS + 100 && from + 2 * step > burns) continue
                if (from < (game.flames[next] ?: -1)) continue
                routes[next] = route + direction
                queue.addLast(next)
            }
        }
        return routes
    }

    private fun toward(routes: Map<Int, List<Int>>, goal: Int?) = routes[goal]?.firstOrNull() ?: -1
}
