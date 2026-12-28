package offlinepoker.server

import offlinepoker.engine.BotLevel
import offlinepoker.engine.Misere
import offlinepoker.engine.Tarot
import offlinepoker.engine.TarotBid
import offlinepoker.engine.TarotBot
import offlinepoker.engine.TarotDeal
import offlinepoker.engine.TarotDeal.Phase

/**
 * The points of everyone who has played tarot. They have nothing to do with chips, may be negative, and
 * always add up to zero: those who leave the casino stay on the sheet, and find their points again if
 * they come back under the same name.
 */
class TarotSheet {
    class Line(val name: String, val botNumber: Int?, var points: Int = 0)

    private val lines = linkedMapOf<Pair<String, Int?>, Line>()
    val isBlank get() = lines.isEmpty()

    fun points(member: Member) = lines[key(member)]?.points ?: 0

    fun add(member: Member, points: Int) {
        lines.getOrPut(key(member)) { Line(member.name, member.botNumber) }.points += points
    }

    /** The lines of those who are not among [members]. */
    fun others(members: List<Member>): List<Line> {
        val present = members.map(::key).toSet()
        return lines.filterKeys { it !in present }.values.toList()
    }

    fun clear() = lines.clear()

    private fun key(member: Member) = member.name.lowercase() to member.botNumber
}

/**
 * French tarot for a chosen number of players. Bots join when there are not enough people, and people
 * take turns when there are too many. Chips are not used.
 */
class TarotTable(casino: TableContext, private val sheet: TarotSheet, private val newDeck: () -> List<Int>) : Table(casino) {
    override val minimumStack = 0
    private val size = casino.settings.tarotPlayers
    private lateinit var deal: TarotDeal
    private var seats = emptyList<String>()
    private var dealerId: String? = null
    private var dealNumber = 0
    private var continuesAt = 0L

    /** In which order members last had to watch a deal, to take turns when there are too many people. */
    private val lastWaited = mutableMapOf<String, Int>()
    private var waits = 0

    /** Points won or lost, once the deal is over. */
    private var nets: Map<String, Int>? = null

    init {
        next()
    }

    override fun next() {
        if (dealNumber > 0 && nets == null) throw GameException("WRONG_PHASE")
        startDeal()
    }

    private fun startDeal(cancelled: Boolean = false) {
        fun ready() = casino.members.filter { !it.removed }
        while (ready().size < size) if (!casino.addBot()) throw GameException("NOT_ENOUGH_PLAYERS")
        dealNumber++
        // After a cancelled deal, the same players try again.
        val again = cancelled && ready().count { it.id in seats } == size
        if (!again) {
            // People come before bots. Those who watched the longest ago, or never, are the next to wait.
            // Newcomers have been watching until now.
            val ready = ready()
            for (member in ready) lastWaited.putIfAbsent(member.id, waits)
            val queue = ready.sortedWith(compareBy({ it.isBot }, { -lastWaited.getValue(it.id) }))
            val chosen = queue.take(size)
            for (member in queue.drop(size).reversed()) lastWaited[member.id] = ++waits
            seats = casino.members.filter { it in chosen }.map { it.id }
        }
        val dealer = if (dealerId == null) casino.random.nextInt(size) else (seats.indexOf(dealerId) + 1) % size
        dealerId = seats[dealer]
        nets = null
        deal = TarotDeal(size, (dealer + 1) % size, newDeck())
        afterMove()
    }

    override fun act(member: Member, params: Params) {
        val seat = seats.indexOf(member.id)
        fun card() = Tarot.parse(params("card").orEmpty()) ?: throw GameException("ILLEGAL_MOVE")
        legally {
            when (params("type")) {
                "BID" -> deal.bid(seat, TarotBid.entries.firstOrNull { it.name == params("bid") } ?: throw GameException("ILLEGAL_MOVE"))
                "CALL" -> deal.call(seat, card())
                "DISCARD" -> deal.discard(seat, params("cards").orEmpty().split(',').map { Tarot.parse(it) ?: -1 })
                "HANDFUL" -> deal.showHandful(seat)
                "MISERE" -> deal.declareMisere(seat, Misere.entries.firstOrNull { it.name == params("misere") } ?: throw GameException("ILLEGAL_MOVE"))
                "PLAY" -> deal.play(seat, card())
                else -> throw GameException("ILLEGAL_MOVE")
            }
        }
        afterMove()
    }

    /** A bot plays once in the place of someone who is away. */
    override fun skipTurn() {
        if (nets != null || deal.phase == Phase.CANCELLED || deal.trickDone) throw GameException("WRONG_PHASE")
        decide(deal.actor, BotLevel.EASY)()
        afterMove()
    }

    override fun leave(member: Member) {
        if (nets == null && member.id in seats) {
            // The cards cannot be dealt again to the others: a bot finishes the deal.
            member.removed = true
            afterMove()
        } else {
            casino.removeSeat(member)
            casino.changed()
        }
    }

    override fun tick(): Thought? {
        if (nets != null || casino.now() < continuesAt) return null
        if (deal.phase == Phase.CANCELLED) {
            removeLeavers()
            startDeal(cancelled = true)
            return null
        }
        if (deal.trickDone) {
            deal.collect()
            afterMove()
            return null
        }
        val seat = deal.actor
        if (!playsAlone(seat)) return null
        // Nobody else can change the deal in the meantime, because it is this bot's turn.
        return {
            val move = decide(seat, casino.settings.botLevel)
            val apply = {
                move()
                afterMove()
            }
            apply
        }
    }

    /** Chooses a move for [seat], and returns what plays it. */
    private fun decide(seat: Int, level: BotLevel): () -> Unit {
        val deal = deal
        val random = casino.random
        return when (deal.phase) {
            Phase.BIDDING -> TarotBot.bid(deal, seat, level, random).let { bid -> fun() = deal.bid(seat, bid) }
            Phase.CALLING -> TarotBot.call(deal, seat, level, random).let { card -> fun() = deal.call(seat, card) }
            Phase.DISCARDING -> TarotBot.discard(deal, seat, level, random).let { cards -> fun() = deal.discard(seat, cards) }
            else -> {
                val card = TarotBot.play(deal, seat, level, random)
                val shows = TarotBot.showsHandful(deal, seat)
                fun() {
                    if (shows) deal.showHandful(seat)
                    deal.possibleMiseres(seat).forEach { deal.declareMisere(seat, it) }
                    deal.play(seat, card)
                }
            }
        }
    }

    private fun afterMove() {
        casino.newTurn()
        if (deal.phase == Phase.FINISHED && nets == null) settle()
        continuesAt = casino.now() + when {
            deal.phase == Phase.CANCELLED -> CANCELLED_MS
            deal.trickDone -> TRICK_MS
            // Time for everyone to look at the dog.
            deal.phase == Phase.DISCARDING -> DOG_MS
            else -> 200 + botDelay()
        }
        casino.changed()
    }

    private fun settle() {
        val points = seats.indices.associate { seats[it] to deal.points(it) }
        for (member in casino.members) points[member.id]?.let { sheet.add(member, it) }
        nets = points
        removeLeavers()
    }

    private fun removeLeavers() = casino.members.filter { it.removed }.forEach(casino::removeSeat)

    private fun member(seat: Int) = casino.members.firstOrNull { it.id == seats[seat] }

    private fun playsAlone(seat: Int) = member(seat).let { it == null || it.isBot || it.removed }

    override fun describe(viewer: Member?): Map<String, Any?> {
        val seat = seats.indexOf(viewer?.id)
        val over = nets != null
        val myTurn = seat >= 0 && seat == deal.actor && !deal.trickDone && !over && deal.phase != Phase.CANCELLED
        fun codes(cards: List<Int>) = cards.map(Tarot::code)
        fun id(seat: Int) = seats.getOrNull(seat)
        // The dog is only shown when it is taken, and at the end.
        val dogShown = over || deal.phase == Phase.DISCARDING || (deal.dogTaken && deal.phase == Phase.PLAYING && deal.trickNumber == 0)
        return mapOf(
            "phase" to if (over) "RESULT" else deal.phase.name,
            "round" to dealNumber,
            "seats" to seats,
            // Those whose points are not shown at the table.
            "otherPoints" to sheet.others(casino.members.filter { it.id in seats }).map {
                mapOf("name" to it.name, "bot" to it.botNumber, "points" to it.points)
            },
            "actor" to if (over || deal.trickDone || deal.phase == Phase.CANCELLED) null else id(deal.actor),
            "lonePetit" to deal.lonePetit,
            "bid" to deal.bid,
            "taker" to id(deal.taker),
            "calledCard" to deal.calledCard.takeIf { it >= 0 }?.let(Tarot::code),
            "partner" to if (deal.partnerKnown) id(deal.partner) else null,
            "partnerKnown" to deal.partnerKnown,
            // Only the partner knows it at first.
            "secretPartner" to (seat >= 0 && seat == deal.partner && !deal.partnerKnown),
            "dog" to if (dogShown) codes(deal.dog) else null,
            // Trumps put aside have to be shown.
            "asideTrumps" to if (deal.dogTaken) codes(deal.aside.filter(Tarot::isTrump)) else emptyList(),
            "trick" to deal.trick.mapIndexed { i, card ->
                mapOf("player" to id((deal.leader + i) % size), "card" to Tarot.code(card))
            },
            "trickWinner" to if (deal.trickDone) id((deal.leader + Tarot.winner(deal.trick)) % size) else null,
            "hand" to if (seat >= 0) codes(deal.hands[seat]) else emptyList(),
            "actions" to if (!myTurn) null else mapOf(
                "bids" to if (deal.phase == Phase.BIDDING) deal.legalBids() else null,
                "callable" to if (deal.phase == Phase.CALLING) codes(Tarot.callable(deal.hands[seat])) else null,
                "discardable" to if (deal.phase == Phase.DISCARDING) codes(Tarot.discardable(deal.hands[seat], deal.dogSize)) else null,
                "discards" to deal.dogSize,
                "cards" to if (deal.phase == Phase.PLAYING) codes(deal.legalCards(seat)) else null,
                "handful" to deal.handfulSize(seat),
                "handfulPoints" to deal.handfulPoints(deal.handfulSize(seat)),
                "miseres" to deal.possibleMiseres(seat),
            ),
            "result" to deal.result?.takeIf { over }?.let {
                mapOf(
                    "halfPoints" to it.halfPoints, "oudlers" to it.oudlers, "target" to Tarot.target(it.oudlers),
                    "made" to it.made, "petit" to it.petit, "handfuls" to it.handfuls, "slam" to it.slam, "score" to it.score,
                )
            },
        )
    }

    override fun describe(member: Member, viewer: Member?): Map<String, Any?> {
        val seat = seats.indexOf(member.id)
        if (seat < 0) return mapOf("seated" to false, "net" to null, "points" to sheet.points(member))
        return mapOf(
            "seated" to true,
            "points" to sheet.points(member),
            "dealer" to (member.id == dealerId),
            "bid" to deal.bids[seat],
            "tricks" to deal.tricksWon[seat],
            "handful" to deal.handfuls[seat]?.map(Tarot::code),
            "miseres" to deal.miseres[seat].toList(),
            "net" to nets?.get(member.id),
        )
    }

    companion object {
        const val TRICK_MS = 1700L
        const val DOG_MS = 5000L
        const val CANCELLED_MS = 3500L
    }
}
