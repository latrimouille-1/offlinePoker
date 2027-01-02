package offlinepoker.server

import offlinepoker.engine.BattleshipBot
import offlinepoker.engine.BotLevel
import offlinepoker.engine.Fleet
import offlinepoker.engine.Ship

/** Each player hides a fleet, then fires at the other's until it is all sunk. A hit gives another shot. */
class BattleshipTable(casino: TableContext, first: String?, second: String?) : PairTable(casino, first, second) {
    private val fleets = mutableMapOf<String, Fleet>()
    private val ready = mutableSetOf<String>()
    private var actorId = firstId
    private var loser: String? = null
    private var gaveUp = false
    private var lastShot: Pair<String, Int>? = null

    init {
        begin()
        moved()
    }

    override val over get() = loser != null
    override val winnerId get() = loser?.let(::other)
    private val placing get() = ready.size < 2

    override fun begin() {
        for (id in listOf(firstId, secondId)) fleets[id] = Fleet.random(casino.random)
        ready.clear()
        ready += listOf(firstId, secondId).filter { member(it)?.isBot == true }
        actorId = firstId
        loser = null
        gaveUp = false
        lastShot = null
    }

    override fun forfeit(id: String) {
        loser = id
        gaveUp = true
    }

    override fun act(member: Member, params: Params) {
        if (over || !plays(member.id)) throw GameException("WRONG_PHASE")
        when (params("type")) {
            "READY" -> {
                if (!placing || member.id in ready) throw GameException("WRONG_PHASE")
                // Each ship is written as its cell, its size and v or h.
                val ships = params("fleet").orEmpty().split(',').map { code ->
                    val match = Regex("(\\d{1,2})-(\\d)-([vh])").matchEntire(code) ?: throw GameException("ILLEGAL_MOVE")
                    val (cell, size, direction) = match.destructured
                    Ship(cell.toInt(), size.toInt(), direction == "v")
                }
                legally { fleets[member.id] = Fleet(ships) }
                ready += member.id
            }
            "FIRE" -> {
                if (placing || member.id != actorId) throw GameException("NOT_YOUR_TURN")
                legally { fire(params("cell")?.toIntOrNull() ?: -1) }
            }
            "RESIGN" -> forfeit(member.id)
            else -> throw GameException("ILLEGAL_MOVE")
        }
        moved()
    }

    private fun fire(cell: Int) {
        val enemy = other(actorId)
        val hit = fleets.getValue(enemy).fire(cell)
        lastShot = enemy to cell
        if (fleets.getValue(enemy).destroyed) loser = enemy else if (!hit) actorId = enemy
    }

    override fun skipTurn() {
        if (over) throw GameException("WRONG_PHASE")
        // Whoever has not placed their ships gets a random fleet.
        if (placing) ready += listOf(firstId, secondId)
        else fire(BattleshipBot.choose(fleets.getValue(other(actorId)).known(), BotLevel.NORMAL, casino.random))
        moved()
    }

    override fun tick(): Thought? {
        if (over || placing || casino.now() < continuesAt || member(actorId)?.isBot != true) return null
        fire(BattleshipBot.choose(fleets.getValue(other(actorId)).known(), casino.settings.botLevel, casino.random))
        moved()
        return null
    }

    override fun describe(viewer: Member?): Map<String, Any?> {
        fun cells(ship: Ship) = mapOf("cell" to ship.cell, "size" to ship.size, "vertical" to ship.vertical)
        val waiting = listOf(firstId, secondId).filter { it !in ready }
        return describePair() + mapOf(
            "phase" to if (over) "RESULT" else if (placing) "PLACING" else "PLAYING",
            "actor" to if (over) null else if (placing) waiting.first() else actorId,
            "ready" to ready.toList(),
            "grids" to listOf(firstId, secondId).associateWith { id ->
                val fleet = fleets.getValue(id)
                // Only their owner sees ships that are still afloat.
                val visible = if (over || viewer?.id == id) fleet.ships else fleet.sunk
                mapOf(
                    "ships" to visible.map(::cells),
                    "hits" to fleet.shots.filter(fleet::isHit),
                    "misses" to fleet.shots.filterNot(fleet::isHit),
                    "sunk" to fleet.sunk.map(::cells),
                    "left" to (fleet.ships - fleet.sunk.toSet()).map { it.size },
                )
            },
            "lastShot" to lastShot?.let { mapOf("grid" to it.first, "cell" to it.second) },
            "winner" to winnerId,
            "resigned" to gaveUp,
            "actions" to if (!over && (if (placing) viewer?.id in waiting else viewer?.id == actorId)) listOf("PLAY") else null,
        )
    }
}
