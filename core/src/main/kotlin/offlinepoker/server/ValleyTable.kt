package offlinepoker.server

import offlinepoker.engine.Valley

class ValleyTable(casino: TableContext) : SeatedTable(casino, 2, 4) {
    private lateinit var game: Valley
    private var last: Map<String, Any?>? = null

    init {
        start()
    }

    override val over get() = game.over
    override val outcome get() = if (over) Outcome.best(seated, game.scores.toList()) else null

    override fun begin() {
        game = Valley(seats.size, casino.random)
        last = null
        moved()
    }

    private fun place(space: Int) {
        val player = game.current
        val gains = game.place(player, space)
        last = mapOf(
            "seat" to player, "space" to space, "points" to gains.points.entries.map { listOf(it.key, it.value) },
            "fort" to (gains.fort >= 0), "mission" to gains.mission, "city" to (gains.city >= 0),
        )
        moved()
    }

    override fun act(member: Member, params: Params) {
        if (over || seatOf(member) != game.current) throw GameException("NOT_YOUR_TURN")
        legally { place(params("space")?.toIntOrNull() ?: -1) }
    }

    override fun skipTurn() {
        if (over) throw GameException("WRONG_PHASE")
        place(game.botPlace(casino.settings.botLevel))
    }

    override fun tick(): Thought? {
        if (!over && casino.now() >= continuesAt && playsAlone(game.current)) skipTurn()
        return null
    }

    override fun describe(viewer: Member?): Map<String, Any?> {
        val seat = seatOf(viewer)
        fun tile(tile: Valley.Tile?) = tile?.let { listOf(it.crop.name, it.value) }
        return mapOf(
            "phase" to if (over) "RESULT" else "PLAYING",
            "seats" to seats,
            "actor" to if (over) null else seats[game.current],
            "rows" to game.rows,
            "spaces" to game.spaces.map { listOf(it.kind.name, it.city, it.owner, tile(it.tile)) },
            "forts" to game.forts.entries.map { listOf(it.key, it.value) },
            "scores" to game.scores.toList(),
            "left" to seats.indices.map(game::tilesLeft),
            "missionCounts" to game.missions.map { it.size },
            // Missions stay secret until the end.
            "missions" to if (seat < 0) emptyList() else game.missions[seat].map { listOf(it.name, it.points, game.fulfils(seat, it)) },
            "endPoints" to if (over) seats.indices.map(game::endPoints) else null,
            "last" to last,
            "hand" to if (seat >= 0) tile(game.hands[seat]) else null,
            "actions" to if (!over && seat == game.current) game.places(seat) else null,
        )
    }
}
