package offlinepoker.server

import offlinepoker.engine.SnakeBot
import offlinepoker.engine.Snakes

class SnakesTable(casino: TableContext) : ArenaTable(casino, 8) {
    private lateinit var game: Snakes
    private var movesAt = 0L

    init {
        start()
    }

    override fun begin() {
        game = if (seats.size <= 4) Snakes(22, 26, seats.size, casino.random) else Snakes(28, 34, seats.size, casino.random)
        movesAt = 0
        countDown()
    }

    override fun play(seat: Int, params: Params) {
        game.turn(seat, params("direction")?.toIntOrNull() ?: illegal())
    }

    override fun run() {
        if (elapsed < movesAt) return
        // Faster and faster, then with less and less room.
        movesAt += (170 - elapsed / 1000).coerceAtLeast(100)
        if (movesAt < elapsed - 500) movesAt = elapsed
        for (seat in seats.indices) {
            if (game.alive[seat] && playsAlone(seat)) game.turn(seat, SnakeBot.choose(game, seat, casino.settings.botLevel, casino.random))
        }
        game.step()
        while (!game.over && elapsed > SHRINK_MS + game.margin * 5000L && game.margin < MAX_MARGIN) game.shrink()
        frameChanged()
        if (game.over) finishAfter(game.deaths)
    }

    override fun picture(viewer: Member?) = mapOf(
        "margin" to game.margin,
        "food" to game.food.toList(),
        "snakes" to seats.indices.map { seat -> if (game.alive[seat]) game.bodies[seat].toList() else emptyList() },
    )

    override fun describe(viewer: Member?) = super.describe(viewer) + mapOf("width" to game.width, "height" to game.height)

    private companion object {
        const val SHRINK_MS = 60_000L
        const val MAX_MARGIN = 8
    }
}
