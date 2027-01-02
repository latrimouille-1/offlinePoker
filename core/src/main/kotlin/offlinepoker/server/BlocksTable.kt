package offlinepoker.server

import offlinepoker.engine.Blocks
import offlinepoker.engine.BlocksBot
import offlinepoker.engine.BotLevel

/** Each phone moves its own blocks, and tells the others what its board looks like. */
class BlocksTable(casino: TableContext) : ArenaTable(casino, 8) {
    private class Player {
        var board = "0".repeat(Blocks.WIDTH * Blocks.HEIGHT)
        var lines = 0

        /** The holes of all the rows received from the others since the start. */
        val received = mutableListOf<Int>()
        var raised = 0
        var lastSeen = 0L

        /** For bots. */
        val blocks = Blocks()
        var playsAt = 0L
    }

    private var players = emptyList<Player>()
    private val deaths = mutableListOf<List<Int>>()

    init {
        start()
    }

    override fun begin() {
        players = List(seats.size) { Player() }
        deaths.clear()
        countDown()
    }

    private fun alive(seat: Int) = deaths.none { seat in it }

    override fun play(seat: Int, params: Params) {
        val player = players[seat]
        if (!alive(seat)) return
        player.lastSeen = casino.now()
        when (params("type")) {
            "HERE" -> Unit
            "LOCK" -> {
                val board = params("board").orEmpty()
                val lines = params("lines")?.toIntOrNull() ?: 0
                if (!board.matches(BOARD) || lines !in 0..4) illegal()
                player.board = board
                player.raised = (params("raised")?.toIntOrNull() ?: 0).coerceIn(player.raised, player.received.size)
                cleared(seat, lines)
                frameChanged()
            }
            "OVER" -> out(seat)
            else -> illegal()
        }
    }

    private fun cleared(seat: Int, lines: Int) {
        players[seat].lines += lines
        val rivals = seats.indices.filter { it != seat && alive(it) }
        val rows = Blocks.ATTACKS[lines]
        if (rows == 0 || rivals.isEmpty()) return
        val hole = casino.random.nextInt(Blocks.WIDTH)
        players[rivals[casino.random.nextInt(rivals.size)]].received += List(rows) { hole }
    }

    private fun out(seat: Int) {
        deaths += listOf(seat)
        frameChanged()
        if (seats.indices.count(::alive) <= 1) finishAfter(deaths)
    }

    override fun run() {
        for (seat in seats.indices) {
            if (phase != Phase.PLAYING || !alive(seat)) continue
            val player = players[seat]
            if (playsAlone(seat)) {
                if (elapsed >= player.playsAt) botPlays(seat)
            } else if (casino.now() - maxOf(player.lastSeen, startsAt) > SILENCE_MS) out(seat)
        }
    }

    private fun botPlays(seat: Int) {
        val player = players[seat]
        val level = casino.settings.botLevel
        val pace = when (level) { BotLevel.EASY -> 3000; BotLevel.NORMAL -> 2100; BotLevel.HARD -> 1400 }
        // Like people, bots have to hurry as the blocks fall faster.
        player.playsAt = elapsed + (pace / (1 + elapsed / 120_000.0)).toLong() + casino.random.nextInt(300)
        while (player.raised < player.received.size) {
            if (!player.blocks.raise(player.received[player.raised++])) return out(seat)
        }
        val shape = casino.random.nextInt(7)
        val (rotation, column) = BlocksBot.choose(player.blocks, shape, level, casino.random)
        val lines = player.blocks.drop(shape, rotation, column)
        player.board = player.blocks.toString()
        if (lines < 0) return out(seat)
        cleared(seat, lines)
        frameChanged()
    }

    override fun picture(viewer: Member?): Map<String, Any?> {
        val seat = seatOf(viewer)
        return mapOf(
            "elapsed" to elapsed,
            "boards" to players.map { it.board },
            "lines" to players.map { it.lines },
            "alive" to seats.indices.map(::alive),
            "pending" to players.map { it.received.size - it.raised },
            "received" to if (seat >= 0) players[seat].received else emptyList<Int>(),
            "raised" to if (seat >= 0) players[seat].raised else 0,
        )
    }

    private companion object {
        val BOARD = Regex("[0-8]{${Blocks.WIDTH * Blocks.HEIGHT}}")
        const val SILENCE_MS = 20_000L
    }
}
