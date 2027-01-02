package offlinepoker.server

import offlinepoker.engine.StarBot
import offlinepoker.engine.StarCard
import offlinepoker.engine.StarGift
import offlinepoker.engine.Stars

class StarsTable(casino: TableContext) : SeatedTable(casino, 2, 4) {
    private lateinit var game: Stars

    /** What the one who plays has done in this turn, for the others to see. */
    private val news = ArrayDeque<Map<String, Any?>>()

    init {
        start()
    }

    override val over get() = game.over
    override val outcome get() = if (over) Outcome(seated, game.living.toSet()) else null

    override fun begin() {
        game = Stars(seats.size, casino.random)
        news.clear()
        moved()
    }

    override fun act(member: Member, params: Params) {
        if (over || seatOf(member) != game.current) throw GameException("NOT_YOUR_TURN")
        fun number(name: String) = params(name)?.toIntOrNull() ?: -1
        val before = look()
        legally {
            when (params("type")) {
                "PLAY" -> game.play(number("card"))
                "PLAY_ALL" -> game.playAll()
                "OFFER" -> game.offer(number("card"))
                "TRASH" -> game.trash(params("from") == "hand", number("card"))
                "BUY" -> game.buy(number("card"))
                "ATTACK" -> game.attack(number("target"), number("base"))
                "END" -> game.endTurn()
                else -> illegal()
            }
        }
        report(before)
        moved()
    }

    private class Look(val seat: Int, val lives: List<Int>, val discarded: Int, val bases: List<List<StarCard>>, val turn: Int)

    private fun look() = Look(game.current, game.sides.map { it.life }, game.side.discard.size, game.sides.map { side -> side.inPlay.filter { it.base }.map { it.card } }, game.turns)

    /** Tells what has changed since [before]. */
    private fun report(before: Look) {
        fun tell(kind: String, seat: Int, other: Int = -1, value: Int = 0, card: StarCard? = null) {
            news += mapOf("kind" to kind, "seat" to seat, "other" to other, "value" to value, "card" to card)
            while (news.size > 4) news.removeFirst()
        }
        val side = game.sides[before.seat]
        if (game.turns == before.turn && side.discard.size == before.discarded + 1) tell("BUY", before.seat, card = side.discard.last())
        for ((i, rival) in game.sides.withIndex()) {
            if (i == before.seat) continue
            if (rival.life < before.lives[i]) tell("HIT", before.seat, i, before.lives[i] - rival.life)
            (before.bases[i] - rival.inPlay.map { it.card }.toSet()).firstOrNull()?.let { tell("RUIN", before.seat, i, card = it) }
        }
    }

    private fun botMove() {
        val before = look()
        if (!StarBot.act(game, casino.settings.botLevel, casino.random)) game.endTurn()
        report(before)
    }

    override fun skipTurn() {
        if (over) throw GameException("WRONG_PHASE")
        val seat = game.current
        while (!over && game.current == seat) botMove()
        moved()
    }

    override fun left(seat: Int) = game.giveUp(seat)

    override fun tick(): Thought? {
        if (over || casino.now() < continuesAt || !playsAlone(game.current)) return null
        val turn = game.turns
        // All the cards at once, then one thing at a time.
        do botMove() while (!over && turn == game.turns && game.side.hand.isNotEmpty())
        moved(if (turn == game.turns) 0 else 300)
        return null
    }

    override fun describe(viewer: Member?): Map<String, Any?> {
        val seat = seatOf(viewer)
        val active = !over && seat == game.current
        return mapOf(
            "phase" to if (over) "RESULT" else "PLAYING",
            "seats" to seats,
            "actor" to if (over) null else seats[game.current],
            "lives" to game.sides.map { it.life },
            "cardCounts" to game.sides.map { it.deck.size + it.hand.size + it.discard.size },
            "handSizes" to game.sides.map { it.hand.size },
            "inPlay" to game.sides.map { side -> side.inPlay.map { it.card } },
            "market" to game.market,
            "gold" to game.gold,
            "force" to game.force,
            "trash" to game.trash,
            "hand" to if (seat >= 0) game.sides[seat].hand.toList() else emptyList(),
            "discard" to if (seat >= 0) game.sides[seat].discard.toList() else emptyList(),
            "news" to news.toList(),
            "winner" to if (over) game.living.firstOrNull()?.let { seats[it] } else null,
            "actions" to if (active) emptyMap<String, Any>() else null,
            "catalog" to CATALOG,
        )
    }

    private companion object {
        fun gift(gift: StarGift) = if (gift.isEmpty) null else listOf(gift.gold, gift.force, gift.life, gift.draw, gift.trash, gift.hinder)

        /** What each card does, which the phones do not know by themselves. */
        val CATALOG = StarCard.entries.associate {
            it.name to mapOf("clan" to it.clan, "cost" to it.cost, "gift" to gift(it.gift), "ally" to gift(it.ally), "offering" to gift(it.offering), "defense" to it.defense, "guard" to it.guard)
        }
    }
}
