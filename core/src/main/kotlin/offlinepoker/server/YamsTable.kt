package offlinepoker.server

import offlinepoker.engine.BotLevel
import offlinepoker.engine.Yams
import offlinepoker.engine.YamsBot

class YamsTable(casino: TableContext, private val rollDie: () -> Int) : SeatedTable(casino, 1, 8) {
    private lateinit var game: Yams

    /** The last line written, for everyone to see. */
    private var written: Map<String, Any?>? = null

    init {
        start()
    }

    override val over get() = game.over
    override val outcome get() = if (over) Outcome.best(seated, seats.indices.map(game::total)) else null

    override fun begin() {
        game = Yams(seats.size, rollDie)
        written = null
        moved()
    }

    override fun act(member: Member, params: Params) {
        val seat = seatOf(member)
        legally {
            when (params("type")) {
                "ROLL" -> game.roll(seat, params("keep").orEmpty().split(',').mapNotNull { it.toIntOrNull() }.toSet())
                "WRITE" -> write(seat, Yams.Line.entries.firstOrNull { it.name == params("line") } ?: illegal())
                else -> illegal()
            }
        }
        moved()
    }

    private fun write(seat: Int, line: Yams.Line) {
        game.write(seat, line)
        written = mapOf("seat" to seat, "line" to line, "score" to game.sheets[seat][line])
    }

    /** A bot finishes the turn of someone who is away. */
    override fun skipTurn() {
        if (over) throw GameException("WRONG_PHASE")
        val seat = game.current
        if (game.dice.isEmpty()) game.roll(seat, emptySet())
        write(seat, YamsBot.bestLine(open(seat), game.dice))
        moved()
    }

    private fun open(seat: Int) = Yams.Line.entries.filter { it !in game.sheets[seat] }

    override fun tick(): Thought? {
        if (over || casino.now() < continuesAt || !playsAlone(game.current)) return null
        val seat = game.current
        val dice = game.dice
        val open = open(seat)
        val left = game.rollsLeft
        val level: BotLevel = casino.settings.botLevel
        return {
            val kept = if (dice.isEmpty()) emptySet() else if (left == 0) setOf(0, 1, 2, 3, 4) else YamsBot.keep(open, dice, left, level, casino.random)
            val apply = {
                if (kept.size == 5) write(seat, YamsBot.bestLine(open, dice)) else game.roll(seat, kept)
                moved(700)
            }
            apply
        }
    }

    override fun describe(viewer: Member?): Map<String, Any?> {
        val seat = seatOf(viewer)
        val active = !over && seat >= 0 && seat == game.current
        return mapOf(
            "phase" to if (over) "RESULT" else "PLAYING",
            "seats" to seats,
            "actor" to if (over) null else seats[game.current],
            "dice" to game.dice,
            "rollsLeft" to game.rollsLeft,
            "sheets" to seats.indices.map { game.sheets[it] },
            "upper" to seats.indices.map(game::upper),
            "totals" to seats.indices.map(game::total),
            "written" to written,
            "actions" to if (!active) null else mapOf(
                "scores" to if (game.dice.isEmpty()) emptyMap() else open(seat).associateWith { Yams.score(it, game.dice) },
            ),
        )
    }
}
