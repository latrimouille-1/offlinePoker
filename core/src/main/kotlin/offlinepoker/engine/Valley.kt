package offlinepoker.engine

import java.util.Random

/** A valley of hexagons to rebuild. Each player places one tile per turn, and always has one in hand. */
class Valley(val players: Int, private val random: Random) {
    enum class Kind { FREE, CORN, SUN, CITY, FORT, TEMPLE }

    /** Kinds of tiles. Houses go to the cities, and the others to the fields. */
    enum class Crop { CORN, SUN, HOUSE }

    /** [value] is the number of houses. */
    data class Tile(val crop: Crop, val value: Int = 1)

    class Space(val row: Int, val column: Int) {
        var kind = Kind.FREE
        var city = -1
        var owner = -1
        var tile: Tile? = null
        val open get() = tile == null && kind != Kind.FORT && kind != Kind.TEMPLE
    }

    /** What is worth [points] at the end. */
    enum class Mission(val points: Int) {
        BIG_CORN(6), BIG_SUN(6), CITIES(7), FORTS(7), TEMPLES(6), HOUSES(6), SIDES(8), ENDS(8)
    }

    val rows = if (players == 2) 8 else if (players == 3) 9 else 10
    val spaces = (0 until rows).flatMap { row -> (0 until COLUMNS).map { Space(row, it) } }
    val neighbors: List<List<Int>> = spaces.map { space ->
        val shift = space.row % 2
        listOf(0 to -1, 0 to 1, -1 to shift - 1, -1 to shift, 1 to shift - 1, 1 to shift)
            .map { (row, column) -> space.row + row to space.column + column }
            .filter { (row, column) -> row in 0 until rows && column in 0 until COLUMNS }
            .map { (row, column) -> row * COLUMNS + column }
    }
    val cities: Int
    private val supplies: List<ArrayDeque<Tile>>
    val hands = arrayOfNulls<Tile>(players)
    val scores = IntArray(players)
    val missions = List(players) { mutableListOf<Mission>() }

    /** Who holds each fort. */
    val forts = mutableMapOf<Int, Int>()

    /** Cities whose houses have been counted. */
    val finished = mutableSetOf<Int>()
    var current = 0
        private set
    var over = false
        private set

    init {
        val sizes = when (players) { 2 -> listOf(3, 4, 4, 5); 3 -> listOf(3, 4, 4, 5, 5); else -> listOf(3, 4, 4, 4, 5, 5) }
        cities = sizes.size
        while (!draw(sizes)) Unit
        val fields = spaces.count { it.open && it.kind != Kind.CITY }
        supplies = List(players) {
            val houses = List(sizes.sum() / players) { i -> Tile(Crop.HOUSE, i % 3 + 1) }
            val crops = List(fields / players) { i -> Tile(if (i % 2 == 0) Crop.CORN else Crop.SUN) }
            ArrayDeque((houses + crops).shuffled(random))
        }
        for (player in 0 until players) hands[player] = supplies[player].removeFirst()
        next(-1)
    }

    /** Draws a map at random, or returns false if something did not fit. */
    private fun draw(sizes: List<Int>): Boolean {
        for (space in spaces) {
            space.kind = Kind.FREE
            space.city = -1
        }
        fun near(space: Int) = neighbors[space].map { spaces[it] }
        for (kind in listOf(Kind.FORT, Kind.TEMPLE)) repeat(players + 2) {
            val space = spaces.indices.filter { i ->
                spaces[i].kind == Kind.FREE && neighbors[i].size >= 5 && near(i).none { it.kind != Kind.FREE }
            }.ifEmpty { return false }.random(random)
            spaces[space].kind = kind
        }
        for ((city, size) in sizes.withIndex()) {
            val members = mutableListOf<Int>()
            while (members.size < size) {
                val from = if (members.isEmpty()) spaces.indices.toList() else members.flatMap { neighbors[it] }
                val space = from.filter { i -> spaces[i].kind == Kind.FREE && near(i).none { it.kind == Kind.CITY && it.city != city } }
                    .ifEmpty { return false }.random(random)
                spaces[space].kind = Kind.CITY
                spaces[space].city = city
                members += space
            }
        }
        val fields = spaces.filter { it.kind == Kind.FREE }.shuffled(random)
        fields.take(fields.size / 4).forEach { it.kind = Kind.CORN }
        fields.takeLast(fields.size / 4).forEach { it.kind = Kind.SUN }
        return true
    }

    fun tilesLeft(player: Int) = supplies[player].size + if (hands[player] == null) 0 else 1

    fun fits(tile: Tile, space: Int) = spaces[space].let {
        it.open && when (tile.crop) {
            Crop.HOUSE -> it.kind == Kind.CITY
            Crop.CORN -> it.kind == Kind.FREE || it.kind == Kind.CORN
            Crop.SUN -> it.kind == Kind.FREE || it.kind == Kind.SUN
        }
    }

    fun places(player: Int) = hands[player]?.let { tile -> spaces.indices.filter { fits(tile, it) } }.orEmpty()

    /** The tiles of the same kind and player linked to [space]. */
    fun group(space: Int): Set<Int> {
        val (owner, crop) = spaces[space].owner to spaces[space].tile?.crop
        val found = mutableSetOf(space)
        val queue = ArrayDeque(listOf(space))
        while (queue.isNotEmpty()) for (near in neighbors[queue.removeFirst()]) {
            if (spaces[near].owner == owner && spaces[near].tile?.crop == crop && found.add(near)) queue += near
        }
        return found
    }

    /** What is won by placing the tile in hand on [space], for the phones to show it. */
    class Gains(val points: Map<Int, Int>, val fort: Int, val mission: Boolean, val city: Int)

    fun place(player: Int, space: Int): Gains {
        if (over || player != current || space !in places(player)) throw IllegalMoveException("ILLEGAL_MOVE")
        val tile = hands[player]!!
        spaces[space].tile = tile
        spaces[space].owner = player
        val points = mutableMapOf<Int, Int>()
        var closed = -1
        if (tile.crop != Crop.HOUSE) points[player] = group(space).size
        else if (spaces.none { it.city == spaces[space].city && it.open }) {
            closed = spaces[space].city
            finished += closed
            points += cityPoints(closed, player)
        }
        var taken = -1
        var mission = false
        for (near in neighbors[space]) {
            if (spaces[near].kind == Kind.FORT) {
                val holder = strongest(near)
                if (holder >= 0 && holder != forts[near]) {
                    forts[near] = holder
                    taken = near
                }
            }
            if (spaces[near].kind == Kind.TEMPLE && neighbors[near].count { spaces[it].owner == player } == 1) {
                (Mission.entries - missions[player].toSet()).ifEmpty { null }?.let {
                    missions[player] += it.random(random)
                    mission = true
                }
            }
        }
        for ((winner, won) in points) scores[winner] += won
        hands[player] = supplies[player].removeFirstOrNull()
        next(player)
        return Gains(points, taken, mission, closed)
    }

    /** The one with the most tiles around a fort, or its present holder if nobody has more than them. */
    private fun strongest(fort: Int): Int {
        val counts = neighbors[fort].map { spaces[it].owner }.filter { it >= 0 }.groupingBy { it }.eachCount()
        val most = counts.values.maxOrNull() ?: return -1
        val leaders = counts.filterValues { it == most }.keys
        return leaders.singleOrNull() ?: forts[fort] ?: -1
    }

    private fun houses(player: Int, city: Int) = spaces.filter { it.city == city && it.owner == player }.sumOf { it.tile!!.value }

    /** Two points per space for the most houses, and half of it for the second. The one who closes the city loses ties. */
    private fun cityPoints(city: Int, closer: Int): Map<Int, Int> {
        val size = spaces.count { it.city == city }
        val ranks = (0 until players).filter { houses(it, city) > 0 }.groupBy { houses(it, city) * 2 - if (it == closer) 1 else 0 }.toSortedMap(reverseOrder()).values.toList()
        val first = ranks[0].associateWith { size * 2 }
        return if (ranks[0].size > 1 || ranks.size < 2) first else first + ranks[1].associateWith { size }
    }

    /** The turn goes to the next one who can place a tile. Tiles without a space left are put aside. */
    private fun next(player: Int) {
        for (i in 1..players) {
            val other = (player + i) % players
            while (hands[other] != null && places(other).isEmpty()) hands[other] = supplies[other].removeFirstOrNull()
            if (hands[other] != null) {
                current = other
                return
            }
        }
        over = true
        for (other in 0 until players) scores[other] += endPoints(other).sum()
    }

    /** Points at the end for the forts, the missions and the houses of unfinished cities. */
    fun endPoints(player: Int) = listOf(
        forts.values.count { it == player } * 5,
        missions[player].filter { fulfils(player, it) }.sumOf { it.points },
        (0 until cities).filter { it !in finished }.sumOf { houses(player, it) },
    )

    fun fulfils(player: Int, mission: Mission): Boolean {
        val own = spaces.indices.filter { spaces[it].owner == player }
        fun biggest(crop: Crop) = own.filter { spaces[it].tile?.crop == crop }.maxOfOrNull { group(it).size } ?: 0
        return when (mission) {
            Mission.BIG_CORN -> biggest(Crop.CORN) >= 5
            Mission.BIG_SUN -> biggest(Crop.SUN) >= 5
            Mission.CITIES -> own.map { spaces[it].city }.filter { it >= 0 }.distinct().size >= 4
            Mission.FORTS -> forts.values.count { it == player } >= 2
            Mission.TEMPLES -> spaces.indices.count { i -> spaces[i].kind == Kind.TEMPLE && neighbors[i].any { it in own } } >= 4
            Mission.HOUSES -> own.sumOf { spaces[it].tile!!.let { tile -> if (tile.crop == Crop.HOUSE) tile.value else 0 } } >= 12
            Mission.SIDES -> own.any { spaces[it].column == 0 } && own.any { spaces[it].column == COLUMNS - 1 }
            Mission.ENDS -> own.any { spaces[it].row == 0 } && own.any { spaces[it].row == rows - 1 }
        }
    }

    /** How good a space looks, for a bot that only knows its own hand and missions. */
    internal fun judge(player: Int, space: Int): Double {
        val tile = hands[player]!!
        var value = 0.0
        val near = neighbors[space].map { spaces[it] }
        if (tile.crop != Crop.HOUSE) {
            val groups = mutableSetOf(space)
            for (i in neighbors[space]) if (spaces[i].owner == player && spaces[i].tile?.crop == tile.crop) groups += group(i)
            value += groups.size + near.count { it.open && it.kind != Kind.CITY } * 0.25
            // Fields that only suit this crop leave more room for the other one.
            if (spaces[space].kind != Kind.FREE) value += 0.3
            value += near.filter { it.owner >= 0 && it.owner != player && it.tile?.crop == tile.crop }.size * 0.2
        } else {
            val city = spaces[space].city
            val members = spaces.filter { it.city == city }
            val mine = houses(player, city) + tile.value
            val rival = (0 until players).filter { it != player }.maxOf { houses(it, city) }
            val last = members.count { it.open } == 1
            value += if (last) (if (mine > rival) members.size * 2.0 else if (mine == rival) 1.0 else -2.0)
            else if (mine > rival) members.size * 0.9 else members.size * 0.45 + 1
        }
        for (i in neighbors[space]) {
            if (spaces[i].kind == Kind.FORT) {
                val counts = neighbors[i].map { spaces[it].owner }.filter { it >= 0 }.groupingBy { it }.eachCount()
                val mine = (counts[player] ?: 0) + 1
                val rival = counts.filterKeys { it != player }.values.maxOrNull() ?: 0
                value += if (forts[i] != player && mine > rival) 3.5 else if (forts[i] == player) 0.8 else 0.6
            }
            if (spaces[i].kind == Kind.TEMPLE && neighbors[i].none { spaces[it].owner == player }) value += 3
        }
        val own = spaces.filter { it.owner == player }
        for (mission in missions[player]) value += when {
            mission == Mission.SIDES && spaces[space].column.let { c -> (c == 0 || c == COLUMNS - 1) && own.none { it.column == c } } -> 3.0
            mission == Mission.ENDS && spaces[space].row.let { r -> (r == 0 || r == rows - 1) && own.none { it.row == r } } -> 3.0
            mission == Mission.CITIES && spaces[space].city >= 0 && own.none { it.city == spaces[space].city } -> 1.5
            else -> 0.0
        }
        return value
    }

    fun botPlace(level: BotLevel): Int {
        val noise = when (level) { BotLevel.EASY -> 5.0; BotLevel.NORMAL -> 1.5; BotLevel.HARD -> 0.1 }
        return places(current).maxBy { judge(current, it) + random.nextDouble() * noise }
    }

    companion object {
        const val COLUMNS = 8
    }
}
