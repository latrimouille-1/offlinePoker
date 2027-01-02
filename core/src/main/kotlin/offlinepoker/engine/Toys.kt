package offlinepoker.engine

import java.util.Random

/** A duel of toys on a board of linked bases. Side 0 starts from the bottom, and side 1 from the top. */
class Toys(private val random: Random) {
    /** What each toy does when it is placed. */
    enum class Toy(val strength: Int) {
        /** Takes two more toys. */
        DOLL(1),

        /** Lets another toy be placed at once. */
        CAPTAIN(2),

        /** Removes a toy next to it. */
        TANK(3),

        /** Does not need to be linked to its headquarters. */
        PARACHUTIST(4),

        /** Makes the rival lose a toy of their rack. */
        ROBOT(5),

        /** Takes one more toy. */
        BEAR(6),
        DINOSAUR(7),

        /** Covers everything, and is covered by everything. */
        DUCK(0),
    }

    class Base(val x: Int, val y: Int) {
        /** The toys from the lowest to the highest, with their sides. */
        val stack = mutableListOf<Pair<Int, Toy>>()
        val owner get() = stack.lastOrNull()?.first ?: -1
        val toy get() = stack.lastOrNull()?.second
    }

    /** Medals for the one who holds all the [bases] around. */
    class Region(val bases: List<Int>, val medals: Int) {
        var owner = -1
    }

    enum class Phase { PLAY, REMOVE, OVER }

    /** The last two bases are the headquarters of side 0 and side 1. */
    val bases: List<Base>
    val links: List<List<Int>>
    val regions: List<Region>
    val target: Int
    private val reserves: List<ArrayDeque<Toy>>
    val racks = List(2) { mutableListOf<Toy>() }
    var turn = random.nextInt(2)
        private set
    var phase = Phase.PLAY
        private set

    /** Where the tank that removes a toy is. */
    var tank = -1
        private set

    /** Whether the one who plays must place another toy, or stop. */
    var again = false
        private set
    var winner = -1
        private set
    var last: Event? = null
        private set

    class Event(val side: Int, val toy: Toy?, val base: Int, val removed: Toy? = null, val medals: Int = 0)

    init {
        // A grid of 4 by 5, without a few bases that are chosen on both sides alike.
        val grid = (0 until ROWS * COLUMNS).toMutableSet()
        fun mirror(i: Int) = ROWS * COLUMNS - 1 - i
        val removable = (COLUMNS until ROWS * COLUMNS / 2).filter { it != mirror(it) }
        repeat(random.nextInt(2) + 1) {
            val hole = removable.random(random)
            grid -= hole
            grid -= mirror(hole)
        }
        val order = grid.sorted()
        val places = order.map { Base(it % COLUMNS, it / COLUMNS) }
        bases = places + Base(-1, ROWS) + Base(-1, -1)
        fun at(x: Int, y: Int) = order.indexOf(y * COLUMNS + x).takeIf { x in 0 until COLUMNS && y in 0 until ROWS && it >= 0 }
        links = bases.indices.map { i ->
            val (x, y) = bases[i].x to bases[i].y
            when (i) {
                home(0) -> (1..2).mapNotNull { at(it, ROWS - 1) }
                home(1) -> (1..2).mapNotNull { at(it, 0) }
                else -> listOfNotNull(
                    at(x - 1, y), at(x + 1, y), at(x, y - 1), at(x, y + 1),
                    home(0).takeIf { y == ROWS - 1 && x in 1..2 }, home(1).takeIf { y == 0 && x in 1..2 },
                )
            }
        }
        val squares = (0 until ROWS - 1).flatMap { y -> (0 until COLUMNS - 1).map { x -> x to y } }
            .associateWith { (x, y) -> listOfNotNull(at(x, y), at(x + 1, y), at(x + 1, y + 1), at(x, y + 1)) }.filterValues { it.size == 4 }
        val medals = mutableMapOf<Pair<Int, Int>, Int>()
        for ((x, y) in squares.keys) medals.getOrPut(x to y) {
            (1 + random.nextInt(3)).also { medals[COLUMNS - 2 - x to ROWS - 2 - y] = it }
        }
        regions = squares.map { (place, around) -> Region(around, medals.getValue(place)) }
        target = (regions.sumOf { it.medals } * 3 / 5).coerceIn(4, 9)
        reserves = List(2) { ArrayDeque(Toy.entries.flatMap { toy -> List(3) { toy } }.shuffled(random).take(20)) }
        draw(turn, 3)
        draw(1 - turn, 4)
    }

    fun home(side: Int) = bases.size - 2 + side
    fun medals(side: Int) = regions.filter { it.owner == side }.sumOf { it.medals }
    fun reserve(side: Int) = reserves[side].size
    val over get() = phase == Phase.OVER
    val canDraw get() = phase == Phase.PLAY && !again && reserves[turn].isNotEmpty() && racks[turn].size < RACK

    private fun draw(side: Int, count: Int) = repeat(count) { if (racks[side].size < RACK) reserves[side].removeFirstOrNull()?.let { racks[side] += it } }

    /** The bases held by [side] and linked to its headquarters, which is one of them. */
    fun linked(side: Int): Set<Int> {
        val found = mutableSetOf(home(side))
        val queue = ArrayDeque(found)
        while (queue.isNotEmpty()) for (next in links[queue.removeFirst()]) if (bases[next].owner == side && found.add(next)) queue += next
        return found
    }

    fun places(side: Int, toy: Toy): List<Int> {
        val reached = linked(side).flatMap { links[it] }.toSet()
        return bases.indices.filter { i ->
            val base = bases[i]
            i != home(side) && (i in reached || (toy == Toy.PARACHUTIST && i < bases.size - 2)) &&
                (base.owner != 1 - side || toy == Toy.DUCK || base.toy == Toy.DUCK || toy.strength > base.toy!!.strength)
        }
    }

    fun canPlace(side: Int) = racks[side].any { places(side, it).isNotEmpty() }

    fun take(side: Int) {
        if (side != turn || !canDraw) illegal()
        draw(side, 2)
        last = Event(side, null, -1)
        endTurn()
    }

    fun place(side: Int, toy: Toy, base: Int) {
        if (side != turn || phase != Phase.PLAY || toy !in racks[side] || base !in places(side, toy)) illegal()
        racks[side] -= toy
        bases[base].stack += side to toy
        again = false
        val before = medals(side)
        for (region in regions) if (region.owner < 0 && region.bases.all { bases[it].owner == side }) region.owner = side
        last = Event(side, toy, base, medals = medals(side) - before)
        if (base == home(1 - side) || medals(side) >= target) return finish(side)
        when (toy) {
            Toy.DOLL -> draw(side, 2)
            Toy.BEAR -> draw(side, 1)
            Toy.CAPTAIN -> again = canPlace(side)
            Toy.ROBOT -> if (racks[1 - side].isNotEmpty()) racks[1 - side].removeAt(random.nextInt(racks[1 - side].size))
            Toy.TANK -> {
                tank = base
                if (preys().isNotEmpty()) phase = Phase.REMOVE
            }
            else -> Unit
        }
        if (phase == Phase.PLAY && !again) endTurn()
    }

    /** The toys that the tank may remove. */
    fun preys() = links[tank].filter { bases[it].owner == 1 - turn }

    fun remove(side: Int, base: Int) {
        if (side != turn || phase != Phase.REMOVE || base !in preys()) illegal()
        val (_, toy) = bases[base].stack.removeLast()
        last = Event(side, Toy.TANK, tank, toy)
        phase = Phase.PLAY
        endTurn()
    }

    /** Stops instead of placing another toy. */
    fun stop(side: Int) {
        if (side != turn || !again) illegal()
        endTurn()
    }

    fun giveUp(side: Int) = finish(1 - side)

    private fun endTurn() {
        again = false
        turn = 1 - turn
        if (canDraw || canPlace(turn)) return
        // Nothing left to do: the medals decide, and the one who is stuck loses ties.
        finish(if (medals(turn) > medals(1 - turn)) turn else 1 - turn)
    }

    private fun finish(side: Int) {
        winner = side
        phase = Phase.OVER
    }

    private fun illegal(): Nothing = throw IllegalMoveException("ILLEGAL_MOVE")

    companion object {
        const val COLUMNS = 4
        const val ROWS = 5
        const val RACK = 8
    }
}

/** Looks one move ahead. It sees the board and its own rack, but only the size of the other one. */
object ToyBot {
    sealed interface Move
    data object Take : Move
    data object Stop : Move
    data class Place(val toy: Toys.Toy, val base: Int) : Move
    data class Remove(val base: Int) : Move

    // The weights below come from games of the bot against itself.

    private fun steps(game: Toys, side: Int, owners: (Int) -> Int, toys: (Int) -> Toys.Toy?): Double {
        // The cost of the way to the other headquarters, by what stands on it.
        val cost = DoubleArray(game.bases.size) { Double.MAX_VALUE }
        cost[game.home(side)] = 0.0
        val open = game.bases.indices.toMutableSet()
        while (open.isNotEmpty()) {
            val near = open.minBy { cost[it] }
            open -= near
            for (next in game.links[near]) {
                val step = when (owners(next)) { side -> 0.0; -1 -> 1.0; else -> 1.2 + (toys(next)?.strength ?: 0) * 0.15 }
                cost[next] = minOf(cost[next], cost[near] + if (next == game.home(1 - side)) 1.0 else step)
            }
        }
        return cost[game.home(1 - side)]
    }

    /** How good the board is for [side], once [base] has become [owner]'s with [toy]. */
    private fun judge(game: Toys, side: Int, base: Int, owner: Int, toy: Toys.Toy?): Double {
        fun owners(i: Int) = if (i == base) owner else game.bases[i].owner
        fun toys(i: Int) = if (i == base) toy else game.bases[i].toy
        var value = steps(game, 1 - side, ::owners, ::toys) * 2.8 - steps(game, side, ::owners, ::toys) * 1.4
        for (region in game.regions) if (region.owner < 0) {
            val mine = region.bases.count { owners(it) == side }
            val theirs = region.bases.count { owners(it) == 1 - side }
            value += region.medals * (if (mine == 4) 10.5 else if (theirs == 0) mine * mine * 0.5 else 0.0) - region.medals * (if (mine == 0) theirs * theirs * 0.35 else 0.0)
        }
        // With one step left, the rival wins at once.
        if (steps(game, 1 - side, ::owners, ::toys) <= 1.01) value -= 40
        return value
    }

    fun choose(game: Toys, level: BotLevel, random: Random): Move {
        val side = game.turn
        if (game.phase == Toys.Phase.REMOVE) return Remove(game.preys().maxBy { i ->
            val below = game.bases[i].stack.dropLast(1).lastOrNull()
            judge(game, side, i, below?.first ?: -1, below?.second)
        })
        val noise = when (level) { BotLevel.EASY -> 7.0; BotLevel.NORMAL -> 2.5; BotLevel.HARD -> 0.2 }
        val now = judge(game, side, -1, -1, null)
        val moves = game.racks[side].distinct().flatMap { toy -> game.places(side, toy).map { Place(toy, it) } }.associateWith { (toy, base) ->
            val gift = when (toy) {
                Toys.Toy.DOLL -> 2.5
                Toys.Toy.CAPTAIN -> 2.0
                Toys.Toy.TANK -> if (game.links[base].any { game.bases[it].owner == 1 - side }) 3.0 else -0.5
                Toys.Toy.ROBOT -> if (game.racks[1 - side].isEmpty()) -0.5 else 1.5
                Toys.Toy.BEAR -> 0.8
                Toys.Toy.PARACHUTIST, Toys.Toy.DUCK -> -0.8
                Toys.Toy.DINOSAUR -> -0.3
            }
            if (base == game.home(1 - side)) 1000.0 else judge(game, side, base, side, toy) - now + gift + random.nextDouble() * noise
        }
        val best = moves.maxByOrNull { it.value }
        // More toys are useful when there are few of them.
        val need = if (game.canDraw) 11.5 - game.racks[side].size + random.nextDouble() * noise else -100.0
        return if (best != null && best.value >= need) best.key else if (game.canDraw) Take else best?.key ?: Stop
    }

    fun play(game: Toys, move: Move) {
        val side = game.turn
        when (move) {
            Take -> game.take(side)
            Stop -> game.stop(side)
            is Place -> game.place(side, move.toy, move.base)
            is Remove -> game.remove(side, move.base)
        }
    }
}
