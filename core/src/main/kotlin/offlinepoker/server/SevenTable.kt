package offlinepoker.server

import offlinepoker.engine.Seven
import offlinepoker.engine.SevenBot

class SevenTable(casino: TableContext, private val revenge: Boolean, private val target: Int) : SeatedTable(casino, 2, 8) {
    private lateinit var game: Seven

    init {
        start()
    }

    override val over get() = game.over
    override val outcome get() = if (over) Outcome.best(seated, game.totals.toList()) else null

    override fun begin() {
        game = Seven(seats.size, revenge, target, casino.random)
        moved()
    }

    /** The next round, or the next game after the last one. */
    override fun next() {
        if (game.over) return super.next()
        if (!game.roundOver) throw GameException("WRONG_PHASE")
        game.nextRound()
        moved()
    }

    override fun act(member: Member, params: Params) {
        val seat = seatOf(member)
        if (seat < 0) throw GameException("WRONG_PHASE")
        fun number(name: String) = params(name)?.toIntOrNull() ?: -1
        legally {
            when (params("type")) {
                "HIT" -> game.hit(seat)
                "STAY" -> game.stay(seat)
                "USE" -> game.use(seat, Seven.Option(number("seat"), number("card"), number("otherSeat"), number("otherCard")))
                else -> illegal()
            }
        }
        moved()
    }

    /** A bot decides for the one everybody is waiting for. */
    private fun playFor(seat: Int) {
        val level = casino.settings.botLevel
        when {
            game.toUse != null -> game.use(seat, SevenBot.choose(game, level, casino.random))
            SevenBot.hits(game, seat, level, casino.random) -> game.hit(seat)
            else -> game.stay(seat)
        }
    }

    override fun skipTurn() {
        if (game.decider < 0) throw GameException("WRONG_PHASE")
        playFor(game.decider)
        moved()
    }

    override fun tick(): Thought? {
        if (game.roundOver || casino.now() < continuesAt) return null
        if (game.busy) game.step()
        else if (playsAlone(game.decider)) playFor(game.decider)
        else return null
        // Cards that nobody has to think about come quickly.
        if (game.busy && watched) {
            moved()
            continuesAt = casino.now() + 550
        } else moved(300)
        return null
    }

    override fun describe(viewer: Member?): Map<String, Any?> {
        val seat = seatOf(viewer)
        val active = seat >= 0 && game.decider == seat
        val toUse = game.toUse
        fun option(option: Seven.Option) = listOf(option.seat, option.card, option.otherSeat, option.otherCard)
        return mapOf(
            "phase" to if (game.over) "RESULT" else if (game.roundOver) "ROUND" else "PLAYING",
            "round" to game.round,
            "target" to target,
            "seats" to seats,
            "hands" to game.hands.map { hand -> hand.map { it.code } },
            "status" to game.status.map { it.name },
            "points" to seats.indices.map(game::points),
            "totals" to game.totals.toList(),
            "cardsLeft" to game.cardsLeft,
            "champion" to game.champion.takeIf { it >= 0 },
            "last" to game.last?.let { event ->
                mapOf("seat" to event.seat, "card" to event.card.code, "effect" to event.effect, "option" to event.option?.let(::option))
            },
            "actor" to if (game.decider >= 0) seats[game.decider] else null,
            "toUse" to toUse?.second?.code,
            "actions" to if (!active) null else mapOf(
                "options" to if (toUse == null) null else if (toUse.second.code == "SWAP") "SWAP" else game.options.map(::option),
            ),
        )
    }
}
