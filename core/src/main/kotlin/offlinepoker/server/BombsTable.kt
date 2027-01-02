package offlinepoker.server

import offlinepoker.engine.BombBot
import offlinepoker.engine.BombMaze
import offlinepoker.engine.Snakes

class BombsTable(casino: TableContext) : ArenaTable(casino, 8) {
    private lateinit var game: BombMaze

    init {
        start()
    }

    override fun begin() {
        game = BombMaze(seats.size, casino.random)
        countDown()
    }

    override fun play(seat: Int, params: Params) {
        if (elapsed < 0) return
        when (params("type")) {
            "WALK" -> game.people[seat].wanted = params("direction")?.toIntOrNull()?.takeIf { it in -1..3 } ?: illegal()
            "BOMB" -> game.drop(seat)
            else -> illegal()
        }
    }

    override fun run() {
        for (seat in seats.indices) {
            val person = game.people[seat]
            if (!person.alive || !playsAlone(seat) || person.target != person.cell) continue
            val (direction, bomb) = BombBot.choose(game, seat, casino.settings.botLevel, casino.random)
            if (bomb) game.drop(seat)
            person.wanted = direction
        }
        game.step(STEP_MS.toInt())
        frameChanged()
        if (game.over) finishAfter(game.deaths)
    }

    override fun picture(viewer: Member?) = mapOf(
        "cells" to game.cells.joinToString("") { it.ordinal.toString() },
        "falls" to game.cells.indices.filter(game::isAboutToFall),
        "bombs" to game.bombs.map { listOf(it.cell, it.left) },
        "flames" to game.flames.keys.toList(),
        // Places are in hundredths of a cell.
        "people" to game.people.map { person ->
            fun along(size: (Int) -> Int) = ((size(person.cell) * (1 - person.progress) + size(person.target) * person.progress) * 100).toInt()
            if (!person.alive) null
            else listOf(along { it % BombMaze.WIDTH }, along { it / BombMaze.WIDTH }, person.bombs, person.fire, person.speed)
        },
    )

    override fun describe(viewer: Member?) = super.describe(viewer) + mapOf("width" to BombMaze.WIDTH, "height" to BombMaze.HEIGHT)
}
