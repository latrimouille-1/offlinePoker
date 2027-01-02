package offlinepoker.engine

import java.util.Random

/** A ship on the grid of ten by ten, from its top left cell. */
data class Ship(val cell: Int, val size: Int, val vertical: Boolean) {
    val cells get() = List(size) { cell + it * (if (vertical) 10 else 1) }
    val fits get() = cell in 0..99 && (if (vertical) cell / 10 else cell % 10) + size <= 10
}

/** The grid of one player: their ships, and the shots fired by the other. */
class Fleet(ships: List<Ship>) {
    val ships = ships.toList()
    val shots = linkedSetOf<Int>()

    init {
        val cells = ships.flatMap { it.cells }
        if (ships.map { it.size }.sortedDescending() != SIZES || ships.any { !it.fits } || cells.toSet().size != cells.size) {
            throw IllegalMoveException("ILLEGAL_MOVE")
        }
    }

    fun isHit(cell: Int) = ships.any { cell in it.cells }
    fun isSunk(ship: Ship) = shots.containsAll(ship.cells)
    val sunk get() = ships.filter(::isSunk)
    val destroyed get() = ships.all(::isSunk)

    /** Returns whether a ship was hit. */
    fun fire(cell: Int): Boolean {
        if (cell !in 0..99 || !shots.add(cell)) throw IllegalMoveException("ILLEGAL_MOVE")
        return isHit(cell)
    }

    /** What the other player knows about this grid. */
    fun known() = Target(shots.filterNot(::isHit).toSet(), shots.filter(::isHit).toSet() - sunk.flatMap { it.cells }.toSet(), sunk.flatMap { it.cells }.toSet(), (ships - sunk.toSet()).map { it.size })

    companion object {
        val SIZES = listOf(5, 4, 3, 3, 2)

        fun random(random: Random): Fleet {
            val ships = mutableListOf<Ship>()
            for (size in SIZES) {
                while (true) {
                    val ship = Ship(random.nextInt(100), size, random.nextBoolean())
                    if (!ship.fits || ships.any { other -> other.cells.any { it in ship.cells } }) continue
                    ships += ship
                    break
                }
            }
            return Fleet(ships)
        }
    }
}

/** A grid as seen by the one who fires at it. Bots receive nothing else. */
class Target(val misses: Set<Int>, val openHits: Set<Int>, val sunk: Set<Int>, val left: List<Int>)

object BattleshipBot {
    /** Counts how many ways the remaining ships could cover each cell. */
    fun choose(target: Target, level: BotLevel, random: Random): Int {
        val free = (0..99).filter { it !in target.misses && it !in target.openHits && it !in target.sunk }
        if (target.openHits.isEmpty() && level == BotLevel.EASY) return free.random(random)
        val weights = IntArray(100)
        for (size in target.left) for (cell in 0..99) for (vertical in listOf(false, true)) {
            val ship = Ship(cell, size, vertical)
            if (!ship.fits || ship.cells.any { it in target.misses || it in target.sunk }) continue
            val hits = ship.cells.count { it in target.openHits }
            if (target.openHits.isNotEmpty() && hits == 0) continue
            val weight = if (hits == 0) 1 else if (level == BotLevel.EASY) 1 else hits * hits * 20
            for (c in ship.cells) weights[c] += weight
        }
        if (target.openHits.isEmpty() && level == BotLevel.NORMAL) return free.filter { weights[it] > 0 }.ifEmpty { free }.random(random)
        val best = free.maxOf { weights[it] }
        return free.filter { weights[it] == best }.random(random)
    }
}

private fun <T> List<T>.random(random: Random) = this[random.nextInt(size)]
