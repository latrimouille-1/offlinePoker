package offlinepoker.server

import offlinepoker.engine.Ludo
import offlinepoker.engine.LudoBot

class LudoTable(casino: TableContext, private val horses: Int, private val rollDie: () -> Int) : SeatedTable(casino, 2, 4) {
    private lateinit var game: Ludo
    private var stuck = false

    /** The roll just played, and those it sent back to the stable. */
    private var last: Map<String, Any?>? = null

    init {
        start()
    }

    override val over get() = game.winner >= 0
    override val outcome get() = if (over) Outcome(seated, setOf(game.winner)) else null

    override fun begin() {
        game = Ludo(seats.size, horses, rollDie, casino.random.nextInt(seats.size))
        stuck = false
        last = null
        moved()
    }

    override fun act(member: Member, params: Params) {
        val seat = seatOf(member)
        if (stuck) illegal()
        legally {
            when (params("type")) {
                "ROLL" -> roll(seat)
                "MOVE" -> move(seat, params("horse")?.toIntOrNull() ?: -1)
                else -> illegal()
            }
        }
        moved()
    }

    private fun roll(seat: Int) {
        stuck = !game.roll(seat)
        last = null
    }

    private fun move(seat: Int, horse: Int) {
        val die = game.die
        val victims = game.move(seat, horse)
        last = mapOf("seat" to seat, "horse" to horse, "die" to die, "victims" to victims)
    }

    override fun skipTurn() {
        if (over || stuck) throw GameException("WRONG_PHASE")
        if (game.die == 0) roll(game.current) else move(game.current, game.movable.first())
        moved()
    }

    override fun tick(): Thought? {
        if (over || casino.now() < continuesAt) return null
        when {
            stuck -> {
                last = mapOf("seat" to game.current, "horse" to null, "die" to game.die, "victims" to emptyList<Int>())
                game.pass()
                stuck = false
            }
            !playsAlone(game.current) -> return null
            game.die == 0 -> roll(game.current)
            else -> move(game.current, LudoBot.choose(game, casino.settings.botLevel, casino.random))
        }
        moved(200)
        return null
    }

    override fun describe(viewer: Member?): Map<String, Any?> {
        val seat = seatOf(viewer)
        val active = !over && !stuck && seat >= 0 && seat == game.current
        return mapOf(
            "phase" to if (over) "RESULT" else "PLAYING",
            "seats" to seats,
            "corners" to seats.indices.map(game::corner),
            "horses" to game.horses.map { it.toList() },
            "die" to game.die,
            "stuck" to stuck,
            "last" to last,
            "turnOf" to game.current,
            "actor" to if (over || stuck) null else seats[game.current],
            "winner" to if (over) seats[game.winner] else null,
            "actions" to if (!active) null else mapOf(
                "moves" to game.movable.map { mapOf("horse" to it, "to" to game.target(seat, it, game.die)) },
            ),
        )
    }
}
