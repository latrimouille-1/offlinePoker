package offlinepoker.server

import offlinepoker.engine.BotLevel
import offlinepoker.engine.Island
import offlinepoker.engine.Settlers
import offlinepoker.engine.Settlers.Move
import offlinepoker.engine.Settlers.Phase
import offlinepoker.engine.SettlersBot

class SettlersTable(casino: TableContext) : SeatedTable(casino, 3, 4) {
    private lateinit var game: Settlers

    /** When an offer that someone has not answered is refused. */
    private var offerEndsAt = 0L

    init {
        start()
    }

    override val over get() = game.phase == Phase.OVER
    override val outcome get() = if (over) Outcome(seated, setOf(game.winner), seats.indices.map(game::points)) else null

    override fun begin() {
        game = Settlers(seats.size, casino.random)
        moved()
    }

    override fun act(member: Member, params: Params) {
        val seat = seatOf(member)
        fun number(name: String) = params(name)?.toIntOrNull() ?: -1
        fun cards(name: String) = params(name)?.split(',')?.map { it.toIntOrNull() ?: illegal() }?.toIntArray()
        if (seat < 0) throw GameException("WRONG_PHASE")
        play(seat, Move(params("type").orEmpty(), number("a"), number("b"), cards("give"), cards("get")))
    }

    private fun play(seat: Int, move: Move) {
        val (phase, offer) = game.phase to game.offer
        legally { game.play(seat, move) }
        if (move.type == "OFFER") offerEndsAt = casino.now() + OFFER_MS
        // Several people discard or answer at the same time, without disturbing each other.
        val together = (phase == Phase.DISCARD && game.phase == phase) || (offer != null && game.offer === offer && game.waited != listOf(game.actor))
        if (together) casino.changed() else moved(if (move.type == "ROLL") 900 else 200)
    }

    override fun tick(): Thought? {
        if (over || casino.now() < continuesAt) return null
        val seat = game.waited.firstOrNull(::playsAlone)
        when {
            seat != null -> {
                play(seat, SettlersBot.choose(game, seat, casino.settings.botLevel, casino.random))
                continuesAt = maxOf(continuesAt, casino.now() + if (watched) 250 else 50)
            }
            game.offer != null && casino.now() > offerEndsAt && game.waited != listOf(game.actor) ->
                for (late in game.waited) if (game.offer != null && late != game.actor) play(late, Move("ANSWER", 0))
        }
        return null
    }

    override fun skipTurn() {
        if (over) throw GameException("WRONG_PHASE")
        for (seat in game.waited) if (!over && seat in game.waited) play(seat, SettlersBot.choose(game, seat, BotLevel.EASY, casino.random))
    }

    override fun describe(viewer: Member?): Map<String, Any?> {
        val seat = seatOf(viewer)
        val waited = game.waited
        val active = seat in waited
        val building = active && game.offer == null && game.phase in listOf(Phase.MAIN, Phase.SETUP_ROAD, Phase.SETUP_VILLAGE)
        val main = building && game.phase == Phase.MAIN && game.freeRoads == 0
        val offer: Map<String, Any?>? = game.offer?.let { offer ->
            val answers = offer.answers.entries.map { (who, yes) -> listOf(who, if (yes) 1 else 0) }
            mapOf("give" to offer.give.toList(), "get" to offer.get.toList(), "answers" to answers)
        }
        val cards: List<List<Int>>? = if (seat < 0) null else Settlers.Card.entries.map { card ->
            listOf(game.cards[seat].count { it == card }, if (game.canPlay(seat, card)) 1 else 0)
        }
        val victims: List<List<Int>> = if (game.phase != Phase.ROBBER) emptyList() else Island.hexes.indices.map { game.victims(seat, it) }
        fun pays(cost: IntArray) = game.affords(seat, cost)
        val actions: Map<String, Any?>? = if (!active) null else mapOf(
            "roads" to if (building && (!main || pays(Settlers.ROAD)) && game.phase != Phase.SETUP_VILLAGE) game.roadSpots(seat) else emptyList(),
            "villages" to if (building && game.freeRoads == 0 && (!main || pays(Settlers.VILLAGE)) && game.phase != Phase.SETUP_ROAD) game.villageSpots(seat) else emptyList(),
            "towns" to if (main && pays(Settlers.TOWN)) game.townSpots(seat) else emptyList(),
            "buy" to (main && pays(Settlers.CARD) && game.deckSize > 0),
            "main" to main,
            "freeRoads" to game.freeRoads,
            "victims" to victims,
        )
        return mapOf<String, Any?>(
            "phase" to if (over) "RESULT" else game.phase.name,
            "seats" to seats.indices.map {
                mapOf(
                    "id" to seats[it],
                    "points" to if (over || it == seat) game.points(it) else game.publicPoints(it),
                    "hand" to game.handSize(it),
                    "cards" to game.cards[it].size,
                    "knights" to game.knights[it],
                    "road" to game.roadLength(it),
                    "discard" to game.discards[it],
                )
            },
            "hexes" to Island.hexes.mapIndexed { i, hex -> listOf(hex.x, hex.y, game.lands[i]?.ordinal ?: -1, game.numbers[i]) },
            "corners" to Island.corners.flatMap { listOf(it.x, it.y) },
            "edges" to Island.edges.flatMap { listOf(it.first, it.second) },
            "ports" to game.ports.map { (edge, resource) -> listOf(edge, resource?.ordinal ?: -1) },
            "villages" to game.villages.toList(),
            "towns" to Island.corners.indices.filter { game.towns[it] },
            "roads" to game.roads.toList(),
            "robber" to game.robber,
            "longestRoad" to game.longestRoad,
            "largestArmy" to game.largestArmy,
            "deck" to game.deckSize,
            "dice" to game.dice,
            "news" to game.news.takeLast(8).map { mapOf("kind" to it.kind, "seat" to it.seat, "other" to it.other, "value" to it.value, "cards" to it.cards?.toList()) },
            "offer" to offer,
            "turnOf" to game.actor,
            "waited" to waited,
            "actor" to if (over) null else seats[waited.firstOrNull { !playsAlone(it) } ?: waited[0]],
            "winner" to seats.getOrNull(game.winner),
            "hand" to if (seat >= 0) game.hands[seat].toList() else null,
            "cards" to cards,
            "rates" to if (seat >= 0) Settlers.Resource.entries.map { game.rate(seat, it) } else null,
            "actions" to actions,
        )
    }

    private companion object {
        const val OFFER_MS = 25_000L
    }
}
