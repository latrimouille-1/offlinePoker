package offlinepoker.engine

/**
 * The 78 cards of French tarot, as numbers: 14 cards in each of four suits (0 to 55), trumps 1 to 21
 * (56 to 76), and the Excuse (77).
 */
object Tarot {
    const val PETIT = 56
    const val TRUMP_21 = 76
    const val EXCUSE = 77
    const val TRUMPS = 4
    val deck = (0..77).toList()

    /** 0 to 3 for the suits, 4 for trumps, and 5 for the Excuse. */
    fun suit(card: Int) = if (card < 56) card / 14 else if (card < EXCUSE) TRUMPS else 5

    /** 1 to 14 in a suit, where 11 to 14 are the jack, knight, queen and king, or 1 to 21 for trumps. */
    fun rank(card: Int) = if (card < 56) card % 14 + 1 else card - 55

    fun isTrump(card: Int) = card in PETIT..TRUMP_21
    fun isKing(card: Int) = card < 56 && card % 14 == 13
    fun isOudler(card: Int) = card == PETIT || card == TRUMP_21 || card == EXCUSE

    /** Points are counted in halves, to stay with whole numbers. The deck holds 182. */
    fun halfPoints(card: Int) = when {
        isOudler(card) -> 9
        card >= 56 -> 1
        else -> (rank(card) - 10).coerceAtLeast(0) * 2 + 1
    }

    /** "s14" is the king of spades, "t21" the highest trump, and "x" the Excuse. */
    fun code(card: Int) = if (card == EXCUSE) "x" else "shcdt"[suit(card)].toString() + rank(card)

    fun parse(code: String): Int? = deck.firstOrNull { code(it) == code }

    /** Whether [card] takes the lead from [best]. Neither may be the Excuse. */
    fun beats(card: Int, best: Int) =
        if (suit(card) == suit(best)) card > best else isTrump(card)

    /** The position in the trick of the winning card. The Excuse never wins. */
    fun winner(trick: List<Int>): Int {
        var best = -1
        for (i in trick.indices) {
            if (trick[i] != EXCUSE && (best < 0 || beats(trick[i], trick[best]))) best = i
        }
        return best
    }

    /** The cards of [hand] that may follow those of [trick]. */
    fun legal(hand: List<Int>, trick: List<Int>): List<Int> {
        val led = trick.firstOrNull { it != EXCUSE } ?: return hand.toList()
        if (led < 56) {
            val suit = suit(led)
            val following = hand.filter { it == EXCUSE || suit(it) == suit }
            if (following.any { it != EXCUSE }) return following
        }
        val trumps = hand.filter(::isTrump)
        if (trumps.isEmpty()) return hand.toList()
        // Going higher than the last trump is compulsory for whoever can.
        val highest = trick.filter(::isTrump).maxOrNull() ?: 0
        val higher = trumps.filter { it > highest }
        return higher.ifEmpty { trumps } + hand.filter { it == EXCUSE }
    }

    /** The cards that may be put aside after taking the dog: trumps only when there is nothing else. */
    fun discardable(hand: List<Int>, count: Int): List<Int> {
        val plain = hand.filter { it < 56 && !isKing(it) }
        return if (plain.size >= count) plain else plain + hand.filter { isTrump(it) && !isOudler(it) }
    }

    fun isLegalDiscard(hand: List<Int>, cards: List<Int>, count: Int): Boolean {
        val allowed = discardable(hand, count)
        val plain = allowed.count { it < 56 }
        return cards.size == count && cards.toSet().size == count && cards.all { it in allowed } &&
            cards.count { it < 56 } == minOf(count, plain)
    }

    /** What may be called with five players: kings, or queens for someone who holds all the kings, and so on. */
    fun callable(hand: List<Int>): List<Int> {
        for (rank in 14 downTo 12) {
            val cards = (0..3).map { it * 14 + rank - 1 }
            if (!hand.containsAll(cards)) return cards
        }
        return (0..3).map { it * 14 + 10 }
    }

    /** The numbers of trumps for a simple, double and triple handful. */
    fun handfulSizes(players: Int) = when (players) {
        3 -> listOf(13, 15, 18)
        4 -> listOf(10, 13, 15)
        else -> listOf(8, 10, 13)
    }

    /** Points needed to win with a number of oudlers. */
    fun target(oudlers: Int) = listOf(56, 51, 41, 36)[oudlers]
}

enum class TarotBid(val multiplier: Int) { PASS(0), PETITE(1), GARDE(2), GARDE_SANS(4), GARDE_CONTRE(6) }

/** A very poor hand, which wins ten points from each other player when it is declared. */
enum class Misere {
    /** Neither trumps nor the Excuse. */
    TRUMPS,

    /** Neither face cards nor oudlers. */
    HEADS;

    fun fits(hand: List<Int>) = when (this) {
        TRUMPS -> hand.none { it >= 56 }
        HEADS -> hand.none { Tarot.isOudler(it) || it < 56 && Tarot.rank(it) > 10 }
    }

    companion object {
        const val POINTS = 10
    }
}

/** How a deal ended. Scores are in points, from the side of the taker. */
class TarotResult(
    val halfPoints: Int,
    val oudlers: Int,
    val made: Boolean,
    /** Points above or below the target, rounded in favour of the winners. */
    val margin: Int,
    /** 1 if the taker's side won the last trick with the petit, -1 for the defence, or else 0. */
    val petit: Int,
    val handfuls: Int,
    val slam: Int,
    val score: Int,
)

/** One deal of French tarot with three to five players, who are known by their seat number. */
class TarotDeal private constructor(
    val players: Int,
    val hands: Array<MutableList<Int>>,
    dog: List<Int>,
    private val firstSeat: Int,
) {
    enum class Phase { BIDDING, CALLING, DISCARDING, PLAYING, FINISHED, CANCELLED }

    constructor(players: Int, firstSeat: Int, deck: List<Int>) : this(
        players,
        Array(players) { seat -> deck.subList(seat * handSize(players), (seat + 1) * handSize(players)).sorted().toMutableList() },
        deck.subList(players * handSize(players), 78).sorted(),
        firstSeat,
    ) {
        // Someone whose only trump is the petit would be sure to lose it.
        lonePetit = hands.any { hand -> Tarot.PETIT in hand && hand.count { it >= 56 } == 1 }
        if (lonePetit) phase = Phase.CANCELLED
    }

    var dog = dog
        private set
    var phase = Phase.BIDDING
        private set
    var lonePetit = false
        private set
    var actor = firstSeat
        private set
    val bids = arrayOfNulls<TarotBid>(players)
    var bid = TarotBid.PASS
        private set
    var taker = -1
        private set

    /** With five players, the card whose holder plays with the taker. */
    var calledCard = -1
        private set

    /** The seat of the taker's partner, or -1 for a taker who plays alone. Secret until [partnerKnown]. */
    var partner = -1
        private set
    var partnerKnown = false
        private set

    /** What the taker put aside, or the dog if it was not taken. */
    var aside: List<Int> = emptyList()
        private set
    val trick = mutableListOf<Int>()
    var leader = firstSeat
        private set
    var trickNumber = 0
        private set
    var lastTrick: List<Int> = emptyList()
        private set
    var lastLeader = 0
        private set
    val tricksWon = IntArray(players)

    /** The trumps shown by those who announced a handful. */
    val handfuls = arrayOfNulls<List<Int>>(players)
    val miseres = Array(players) { mutableListOf<Misere>() }
    var result: TarotResult? = null
        private set

    // What everyone can deduce from the cards played.
    internal val played = BooleanArray(78)
    internal val playedBy = IntArray(78) { -1 }
    internal val lacks = Array(players) { BooleanArray(5) }

    /** Each player's trumps are all below this card. */
    internal val trumpsBelow = IntArray(players) { Tarot.EXCUSE }

    private val halfPoints = IntArray(players)
    private val oudlers = IntArray(players)
    private var excuseOwner = -1
    private var excuseLost = false
    private var petitWinner = -1

    /** How many cards of this suit have been played. */
    internal fun countPlayed(suit: Int) = (suit * 14 until suit * 14 + 14).count { played[it] }

    val dogSize get() = if (players == 5) 3 else 6
    val dogTaken get() = bid == TarotBid.PETITE || bid == TarotBid.GARDE

    /** True when the trick is complete, until [collect]. */
    val trickDone get() = trick.size == players

    fun isAttack(seat: Int) = seat == taker || seat == partner

    // ---- Bidding ----

    fun legalBids(): List<TarotBid> = TarotBid.entries.filter { it == TarotBid.PASS || it > bid }

    fun bid(seat: Int, value: TarotBid) {
        check(seat, Phase.BIDDING)
        if (value !in legalBids()) throw IllegalMoveException("ILLEGAL_MOVE")
        bids[seat] = value
        if (value != TarotBid.PASS) {
            bid = value
            taker = seat
        }
        actor = (seat + 1) % players
        // Everyone speaks once, unless nobody can go higher.
        if (actor != firstSeat && bid != TarotBid.GARDE_CONTRE) return
        when {
            taker < 0 -> phase = Phase.CANCELLED
            players == 5 -> {
                phase = Phase.CALLING
                actor = taker
            }
            else -> openDog()
        }
    }

    fun call(seat: Int, card: Int) {
        check(seat, Phase.CALLING)
        if (card !in Tarot.callable(hands[seat])) throw IllegalMoveException("ILLEGAL_MOVE")
        calledCard = card
        partner = (0 until players).firstOrNull { it != taker && card in hands[it] } ?: -1
        openDog()
    }

    private fun openDog() {
        if (dogTaken) {
            if (calledCard in dog) partnerKnown = true
            hands[taker] += dog
            hands[taker].sort()
            phase = Phase.DISCARDING
            actor = taker
        } else {
            aside = dog
            startPlay()
        }
    }

    fun discard(seat: Int, cards: List<Int>) {
        check(seat, Phase.DISCARDING)
        if (!Tarot.isLegalDiscard(hands[seat], cards, dogSize)) throw IllegalMoveException("ILLEGAL_MOVE")
        hands[seat] -= cards.toSet()
        aside = cards.sorted()
        startPlay()
    }

    private fun startPlay() {
        phase = Phase.PLAYING
        actor = firstSeat
    }

    // ---- Play ----

    fun legalCards(seat: Int): List<Int> {
        val hand = hands[seat]
        if (trick.isEmpty() && trickNumber == 0 && calledCard >= 0) {
            // The first card may not be of the suit called, except the called card itself.
            val allowed = hand.filter { it == calledCard || Tarot.suit(it) != Tarot.suit(calledCard) }
            if (allowed.isNotEmpty()) return allowed
        }
        return Tarot.legal(hand, trick)
    }

    /** Declarations are made just before playing one's first card. */
    private fun mayDeclare(seat: Int) = phase == Phase.PLAYING && trickNumber == 0 && seat == actor && !trickDone

    fun possibleMiseres(seat: Int): List<Misere> =
        if (!mayDeclare(seat)) emptyList() else Misere.entries.filter { it !in miseres[seat] && it.fits(hands[seat]) }

    fun declareMisere(seat: Int, misere: Misere) {
        if (misere !in possibleMiseres(seat)) throw IllegalMoveException("ILLEGAL_MOVE")
        miseres[seat] += misere
        // Now everyone knows.
        if (misere == Misere.TRUMPS) lacks[seat][Tarot.TRUMPS] = true
    }

    /** The size of the handful that this player may announce now, before their first card, or 0. */
    fun handfulSize(seat: Int): Int {
        if (!mayDeclare(seat) || handfuls[seat] != null) return 0
        val trumps = hands[seat].count { it >= 56 }
        return Tarot.handfulSizes(players).lastOrNull { it <= trumps } ?: 0
    }

    fun handfulPoints(size: Int) = if (size == 0) 0 else 20 + 10 * Tarot.handfulSizes(players).indexOf(size)

    fun showHandful(seat: Int) {
        val size = handfulSize(seat)
        if (size == 0) throw IllegalMoveException("ILLEGAL_MOVE")
        val trumps = hands[seat].filter(Tarot::isTrump)
        // The Excuse is only shown when there are not enough trumps. The petit is the first to stay hidden.
        handfuls[seat] = if (trumps.size < size) trumps + Tarot.EXCUSE
        else {
            val hidden = trumps.size - size
            val petit = if (hidden > 0 && trumps[0] == Tarot.PETIT) 1 else 0
            trumps.drop(petit).take(size)
        }
    }

    fun play(seat: Int, card: Int) {
        check(seat, Phase.PLAYING)
        if (trickDone || card !in legalCards(seat)) throw IllegalMoveException("ILLEGAL_MOVE")
        noteDeductions(seat, card)
        hands[seat].remove(card)
        trick += card
        played[card] = true
        playedBy[card] = seat
        if (card == calledCard) partnerKnown = true
        actor = (seat + 1) % players
    }

    private fun noteDeductions(seat: Int, card: Int) {
        val led = trick.firstOrNull { it != Tarot.EXCUSE } ?: return
        if (card == Tarot.EXCUSE) return
        val suit = Tarot.suit(card)
        if (suit == Tarot.suit(led) && suit != Tarot.TRUMPS) return
        if (led < 56) lacks[seat][Tarot.suit(led)] = true
        if (suit != Tarot.TRUMPS) lacks[seat][Tarot.TRUMPS] = true
        else {
            val highest = trick.filter(Tarot::isTrump).maxOrNull() ?: 0
            if (card < highest) trumpsBelow[seat] = minOf(trumpsBelow[seat], highest)
        }
    }

    /** Gives the complete trick to its winner, who leads the next one. */
    fun collect() {
        check(phase == Phase.PLAYING && trickDone)
        val last = hands.all { it.isEmpty() }
        val excuse = trick.indexOf(Tarot.EXCUSE)
        var winner = (leader + Tarot.winner(trick)) % players
        var sum = trick.sumOf(Tarot::halfPoints)
        if (excuse >= 0) {
            excuseOwner = (leader + excuse) % players
            sum -= 9
            if (!last) {
                // The Excuse stays with its owner's side, which gives a card worth half a point instead.
                sum += 1
                halfPoints[excuseOwner] += 8
            } else {
                val camp = isAttack(excuseOwner)
                if (tricksWon.indices.all { tricksWon[it] == 0 || isAttack(it) == camp }) {
                    // On the way to a slam, the Excuse wins the last trick.
                    winner = excuseOwner
                    halfPoints[excuseOwner] += 9
                    if (Tarot.PETIT in lastTrick) petitWinner = winner
                } else excuseLost = true
            }
        }
        halfPoints[winner] += sum
        oudlers[winner] += trick.count { it == Tarot.PETIT || it == Tarot.TRUMP_21 }
        if (last && Tarot.PETIT in trick) petitWinner = winner
        tricksWon[winner]++
        trickNumber++
        lastTrick = trick.toList()
        lastLeader = leader
        trick.clear()
        leader = winner
        actor = winner
        if (last) finish()
    }

    private fun finish() {
        phase = Phase.FINISHED
        partnerKnown = true
        var points = 0
        var bouts = 0
        for (seat in 0 until players) if (isAttack(seat)) {
            points += halfPoints[seat]
            bouts += oudlers[seat]
        }
        if (bid != TarotBid.GARDE_CONTRE) {
            points += aside.sumOf(Tarot::halfPoints)
            bouts += aside.count(Tarot::isOudler)
        }
        val attackTricks = (0 until players).filter(::isAttack).sumOf { tricksWon[it] }
        val slam = if (attackTricks == trickNumber) 1 else if (attackTricks == 0) -1 else 0
        if (excuseOwner >= 0) {
            val attackOwns = isAttack(excuseOwner)
            when {
                excuseLost -> if (!attackOwns) {
                    points += 9
                    bouts++
                }
                // A side without a single card has nothing to give in exchange, and loses the Excuse.
                !attackOwns && slam == 1 && bid != TarotBid.GARDE_CONTRE -> {
                    points += 8
                    bouts++
                }
                attackOwns && slam == -1 && bid == TarotBid.GARDE_CONTRE -> points -= 8
                attackOwns -> bouts++
            }
        }
        val difference = points - Tarot.target(bouts) * 2
        val made = difference >= 0
        val margin = (kotlin.math.abs(difference) + 1) / 2
        val sign = if (made) 1 else -1
        val petit = if (petitWinner < 0) 0 else if (isAttack(petitWinner)) 1 else -1
        val bonus = handfuls.filterNotNull().sumOf { handfulPoints(it.size) }
        val score = (sign * (25 + margin) + petit * 10) * bid.multiplier + sign * bonus + slam * 200
        result = TarotResult(points, bouts, made, margin, petit, bonus, slam, score)
    }

    /** How many times the score this player wins, or loses if negative. The sum over the table is zero. */
    fun share(seat: Int) = when {
        !isAttack(seat) -> -1
        players < 5 -> players - 1
        partner < 0 -> 4
        seat == taker -> 2
        else -> 1
    }

    /** What this player wins or loses once the deal is over: their share of the score, and the misères. */
    fun points(seat: Int) =
        share(seat) * result!!.score + Misere.POINTS * (miseres[seat].size * players - miseres.sumOf { it.size })

    private fun check(seat: Int, expected: Phase) {
        if (phase != expected || seat != actor) throw IllegalMoveException("NOT_YOUR_TURN")
    }

    // ---- Imagined deals, for the bots ----

    internal fun copy(newHands: Array<MutableList<Int>>, newDog: List<Int>, newAside: List<Int>): TarotDeal {
        val source = this
        return TarotDeal(players, newHands, newDog, firstSeat).apply {
            phase = source.phase
            actor = source.actor
            source.bids.copyInto(bids)
            bid = source.bid
            taker = source.taker
            calledCard = source.calledCard
            partnerKnown = source.partnerKnown
            // Someone who has already played the called card is known. Otherwise it follows the new hands.
            partner = if (calledCard < 0) -1
            else if (source.played[calledCard]) source.partner
            else (0 until players).firstOrNull { it != taker && calledCard in newHands[it] } ?: -1
            aside = newAside
            trick += source.trick
            leader = source.leader
            trickNumber = source.trickNumber
            lastTrick = source.lastTrick
            lastLeader = source.lastLeader
            source.tricksWon.copyInto(tricksWon)
            source.handfuls.copyInto(handfuls)
            for (seat in 0 until players) miseres[seat] += source.miseres[seat]
            source.played.copyInto(played)
            source.playedBy.copyInto(playedBy)
            for (seat in 0 until players) source.lacks[seat].copyInto(lacks[seat])
            source.trumpsBelow.copyInto(trumpsBelow)
            source.halfPoints.copyInto(halfPoints)
            source.oudlers.copyInto(oudlers)
            excuseOwner = source.excuseOwner
            excuseLost = source.excuseLost
            petitWinner = source.petitWinner
        }
    }

    /**
     * What [seat] may know of this deal. The hands of the others, a dog that nobody has seen and cards put
     * aside in secret are really absent from it, replaced by [HIDDEN], and so is a secret partner.
     */
    fun seenBy(seat: Int): TarotDeal {
        fun hidden(cards: List<Int>) = cards.map { HIDDEN }
        val dogShown = dogTaken && (phase == Phase.DISCARDING || phase == Phase.PLAYING)
        return copy(
            Array(players) { if (it == seat) hands[it].toMutableList() else hidden(hands[it]).toMutableList() },
            if (dogShown) dog else hidden(dog),
            // Trumps put aside have to be shown to everyone.
            if (dogTaken && seat == taker) aside
            else aside.map { if (dogTaken && Tarot.isTrump(it)) it else HIDDEN },
        )
    }

    internal fun copy() = copy(Array(players) { hands[it].toMutableList() }, dog, aside)

    /** Skips the end of the bidding, to try out a contract. */
    internal fun assumeTaker(seat: Int, value: TarotBid) {
        taker = seat
        bid = value
        actor = seat
        if (players == 5) phase = Phase.CALLING else openDog()
    }

    companion object {
        /** In the place of a card that may not be seen. */
        const val HIDDEN = -1

        fun handSize(players: Int) = when (players) {
            3 -> 24
            4 -> 18
            5 -> 15
            else -> throw IllegalArgumentException("$players players")
        }
    }
}
