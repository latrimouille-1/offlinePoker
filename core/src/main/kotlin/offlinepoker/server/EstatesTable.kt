package offlinepoker.server

import offlinepoker.engine.BotLevel
import offlinepoker.engine.Estates
import offlinepoker.engine.Estates.Phase
import offlinepoker.engine.EstatesBot
import offlinepoker.engine.Offer

/** The property game, for everyone present. It has its own money, and chips are not used. */
class EstatesTable(casino: TableContext) : Table(casino) {
    override val minimumStack = 0
    private lateinit var game: Estates
    private var seats = emptyList<String>()
    private var players = emptyList<Member>()
    private var continuesAt = 0L
    private var auctionEndsAt = 0L
    private var shownAuction: Any? = null
    private var shownEvents = 0

    init {
        start()
    }

    private val over get() = game.phase == Phase.OVER
    override val outcome get() = if (over) Outcome(players, setOf(game.ranking()[0])) else null

    override fun next() {
        if (!over) throw GameException("WRONG_PHASE")
        casino.members.filter { it.removed }.forEach(casino::removeSeat)
        start()
    }

    private fun start() {
        while (casino.members.size < 2) casino.addBot()
        players = casino.members.shuffled(casino.random)
        seats = players.map { it.id }
        game = Estates(seats.size, casino.settings.estatesRounds, casino.random)
        shownEvents = 0
        afterMove()
    }

    override fun act(member: Member, params: Params) {
        val seat = seats.indexOf(member.id)
        if (seat < 0) throw GameException("WRONG_PHASE")
        fun number(name: String) = params(name)?.toIntOrNull() ?: 0
        fun sites(name: String) = params(name).orEmpty().split(',').mapNotNull { it.toIntOrNull() }.toSet()
        fun site() = params("site")?.toIntOrNull()?.takeIf { it in 0..39 } ?: throw GameException("ILLEGAL_MOVE")
        legally {
            when (params("type")) {
                "ROLL" -> game.roll(seat)
                "BAIL" -> game.payBail(seat)
                "PASS_CARD" -> game.usePass(seat)
                "BUY" -> game.buy(seat)
                "DECLINE" -> game.decline(seat)
                "BID" -> game.bid(seat, number("amount"))
                "PASS" -> game.pass(seat)
                "BUILD" -> game.build(seat, site())
                "SELL" -> game.sell(seat, site())
                "MORTGAGE" -> game.mortgage(seat, site())
                "REDEEM" -> game.redeem(seat, site())
                "GIVE_UP" -> game.giveUp(seat)
                "END" -> game.endTurn(seat)
                "OFFER" -> game.propose(
                    Offer(
                        seat, number("to"), sites("give"), sites("take"),
                        number("giveCash"), number("takeCash"), number("giveCards"), number("takeCards"),
                    ),
                )
                "ACCEPT" -> game.answer(seat, true)
                "REFUSE" -> game.answer(seat, false)
                else -> throw GameException("ILLEGAL_MOVE")
            }
        }
        afterMove()
    }

    /** A bot finishes the turn of someone who is away. */
    override fun skipTurn() {
        val seat = game.actor ?: throw GameException("WRONG_PHASE")
        repeat(100) { if (game.actor == seat) EstatesBot.act(game, seat, BotLevel.EASY, casino.random) }
        afterMove()
    }

    /** The game goes on with a bot in the place of those who leave. */
    override fun leave(member: Member) {
        if (!over && member.id in seats) {
            member.removed = true
            afterMove()
        } else {
            casino.removeSeat(member)
            casino.changed()
        }
    }

    override fun tick(): Thought? {
        if (over) return null
        if (game.phase == Phase.AUCTION) {
            val late = casino.now() >= auctionEndsAt
            if (!late && casino.now() < continuesAt) return null
            val waited = game.alive.filter { EstatesBot.isWaitedFor(game, it) && (late || playsAlone(it)) }
            if (waited.isEmpty()) return null
            val auction = game.auction
            if (late) waited.forEach { if (game.auction === auction && EstatesBot.isWaitedFor(game, it)) game.pass(it) }
            else EstatesBot.act(game, waited[casino.random.nextInt(waited.size)], casino.settings.botLevel, casino.random)
            afterMove()
            return null
        }
        val seat = game.actor ?: return null
        if (casino.now() < continuesAt || !playsAlone(seat)) return null
        EstatesBot.act(game, seat, casino.settings.botLevel, casino.random)
        afterMove()
        return null
    }

    private fun afterMove() {
        // Everyone bids at the same time, so the bids of others must not make a tap too late.
        val auction = game.auction
        if (auction == null || auction !== shownAuction) casino.newTurn()
        shownAuction = auction
        val watched = game.alive.any { !playsAlone(it) }
        val latest = game.events.drop(shownEvents).lastOrNull()?.type
        shownEvents = game.events.size
        continuesAt = casino.now() + when {
            !watched -> 150
            auction != null -> 500 + botDelay()
            latest == null -> 300
            // Time to read what happened.
            latest == "CARD" || latest == "RENT" || latest == "JAIL" -> 1500 + botDelay()
            else -> 500 + botDelay()
        }
        if (auction != null) auctionEndsAt = casino.now() + AUCTION_MS
        casino.changed()
    }

    private fun member(seat: Int) = casino.members.firstOrNull { it.id == seats[seat] }

    private fun playsAlone(seat: Int) = member(seat).let { it == null || it.isBot || it.removed }

    override fun describe(viewer: Member?): Map<String, Any?> {
        val seat = seats.indexOf(viewer?.id)
        val active = seat >= 0 && seat == game.actor
        fun allowed(check: (Int, Int) -> Boolean) = if (active) (0..39).filter { check(seat, it) } else emptyList()
        return mapOf(
            "phase" to if (over) "RESULT" else game.phase.name,
            "round" to game.round,
            "maxRounds" to casino.settings.estatesRounds,
            "seat" to seat.takeIf { it >= 0 },
            "seats" to seats.indices.map {
                mapOf(
                    "id" to seats[it],
                    "cash" to game.cash[it],
                    "worth" to game.worth(it),
                    "position" to game.position[it],
                    "jail" to game.jail[it],
                    "passes" to game.passes[it],
                    "bankrupt" to game.bankrupt[it],
                )
            },
            "sites" to Estates.BOARD.mapIndexed { i, site ->
                mapOf(
                    "kind" to site.kind, "group" to site.group, "price" to site.price, "rents" to site.rents,
                    "houseCost" to site.houseCost, "mortgage" to site.mortgage, "redemption" to site.redemption,
                    "owner" to game.owner[i].takeIf { it >= 0 }, "houses" to game.houses[i], "mortgaged" to game.mortgaged[i],
                    "built" to (site.kind == offlinepoker.engine.Site.Kind.STREET && game.isBuilt(i)),
                )
            },
            "dice" to game.dice,
            "turnOf" to game.current,
            "actor" to game.actor?.let { seats[it] },
            "offered" to game.offeredSite.takeIf { game.phase == Phase.BUY },
            "auction" to game.auction?.let { auction ->
                mapOf(
                    "site" to auction.site, "price" to auction.price, "leader" to auction.leader.takeIf { it >= 0 },
                    "bidders" to auction.bidders.toList(),
                )
            },
            "debt" to game.debt?.takeIf { game.phase == Phase.DEBT }?.let {
                mapOf("amount" to it.amount, "creditor" to it.creditor.takeIf { seat -> seat >= 0 }, "hopeless" to game.mustGiveUp(it.debtor))
            },
            "offer" to game.offer?.let {
                mapOf(
                    "from" to it.from, "to" to it.to, "give" to it.give.toList(), "take" to it.take.toList(),
                    "giveCash" to it.giveCash, "takeCash" to it.takeCash, "giveCards" to it.giveCards, "takeCards" to it.takeCards,
                )
            },
            "events" to game.events.takeLast(SHOWN_EVENTS).map {
                mapOf(
                    "type" to it.type, "player" to it.player.takeIf { seat -> seat >= 0 }, "site" to it.site,
                    "amount" to it.amount, "other" to it.other, "card" to it.card, "dice" to it.dice,
                )
            },
            "ranking" to if (over) game.ranking() else null,
            "housesLeft" to game.housesLeft,
            "hotelsLeft" to game.hotelsLeft,
            "actions" to if (active || (seat >= 0 && EstatesBot.isWaitedFor(game, seat))) mapOf(
                "build" to allowed(game::canBuild),
                "sell" to allowed(game::canSell),
                "mortgage" to allowed(game::canMortgage),
                "redeem" to allowed(game::canRedeem),
                "offer" to game.mayOffer(seat),
            ) else null,
        )
    }

    override fun describe(member: Member, viewer: Member?) = emptyMap<String, Any?>()

    companion object {
        /** An auction ends when nobody has raised it for this long. */
        const val AUCTION_MS = 20_000L
        private const val SHOWN_EVENTS = 8
    }
}
