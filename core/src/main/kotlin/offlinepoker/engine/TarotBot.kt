package offlinepoker.engine

import java.util.Random
import kotlin.math.sqrt

/**
 * Computer players for tarot. Every decision starts from [TarotDeal.seenBy], where the hidden cards are
 * absent. From what they have seen, bots imagine ways in which these cards may be dealt, then play each
 * of these deals to its end with simple habits. They play the card that habit suggests, unless another
 * one clearly does better in these deals.
 */
object TarotBot {
    /** How many standard errors away another card has to be, to be preferred to the usual one. */
    private const val DOUBT = 1.5

    /** How often easy bots play any card. */
    private const val CARELESS = 0.2

    /** How many deals are imagined for each decision. */
    private class Skill(val bidding: Int, val exchanging: Int, val playing: Int)

    private fun skill(level: BotLevel) = when (level) {
        BotLevel.EASY -> Skill(16, 0, 0)
        BotLevel.NORMAL -> Skill(50, 40, 12)
        BotLevel.HARD -> Skill(150, 150, 120)
    }

    // ---- Decisions ----

    fun bid(deal: TarotDeal, seat: Int, level: BotLevel, random: Random): TarotBid {
        val seen = deal.seenBy(seat)
        val worlds = imagine(seen, seat, skill(level).bidding, random)
        // What is to be expected when somebody else plays.
        val passing = if (seen.taker >= 0) forecast(worlds, seat, seen.taker, seen.bid) else 0.0
        val best = (seen.legalBids() - TarotBid.PASS).map { it to forecast(worlds, seat, seat, it) }.maxByOrNull { it.second }
        return if (best != null && best.second > passing) best.first else TarotBid.PASS
    }

    /** What [seat] wins on average if [taker] plays with this [bid]. */
    private fun forecast(worlds: List<TarotDeal>, seat: Int, taker: Int, bid: TarotBid) = worlds.sumOf { world ->
        val end = finish(world.copy().apply { assumeTaker(taker, bid) })
        (end.result!!.score * end.share(seat)).toDouble()
    } / worlds.size

    fun call(deal: TarotDeal, seat: Int, level: BotLevel, random: Random): Int {
        val seen = deal.seenBy(seat)
        val count = skill(level).exchanging
        if (count == 0) return usualCall(seen, seat)
        val worlds = imagine(seen, seat, count, random)
        return Tarot.callable(seen.hands[seat]).maxBy { card ->
            worlds.sumOf { world ->
                val end = finish(world.copy().apply { call(seat, card) })
                end.result!!.score * end.share(seat)
            }
        }
    }

    fun discard(deal: TarotDeal, seat: Int, level: BotLevel, random: Random): List<Int> {
        val seen = deal.seenBy(seat)
        val usual = usualDiscard(seen.hands[seat], seen.dogSize)
        val count = skill(level).exchanging
        if (count == 0) return usual
        val options = (listOf(usual) + discards(seen.hands[seat], seen.dogSize)).map { it.sorted() }.distinct()
        if (options.size == 1) return usual
        val worlds = imagine(seen, seat, count, random)
        return best(options, worlds) { world, cards -> finish(world.apply { discard(seat, cards) }).result!!.score }
    }

    fun showsHandful(deal: TarotDeal, seat: Int) = seat == deal.taker && deal.handfulSize(seat) > 0

    fun play(deal: TarotDeal, seat: Int, level: BotLevel, random: Random): Int {
        val seen = deal.seenBy(seat)
        val legal = seen.legalCards(seat)
        if (legal.size == 1) return legal[0]
        val count = skill(level).playing
        // Beginners do not think ahead, and are sometimes careless.
        if (count == 0) return if (random.nextDouble() < CARELESS) legal[random.nextInt(legal.size)] else habit(seen, seat)
        val options = (listOf(habit(seen, seat)) + candidates(legal)).distinct()
        return best(options, imagine(seen, seat, count, random)) { world, card ->
            val end = finish(world.apply { play(seat, card) })
            end.result!!.score * if (end.isAttack(seat)) 1 else -1
        }
    }

    /**
     * The option with the best average over [worlds]. The first one is the usual choice, which is only
     * dropped for another that is better beyond doubt: a few deals can be misleading.
     */
    private fun <T> best(options: List<T>, worlds: List<TarotDeal>, score: (TarotDeal, T) -> Int): T {
        // How much better than the usual choice.
        val sums = DoubleArray(options.size)
        val squares = DoubleArray(options.size)
        var left = options.indices.drop(1)
        for ((i, world) in worlds.withIndex()) {
            // The worst half is dropped after a first look.
            if (i == worlds.size / 3 && i >= 10 && left.size > 4) {
                left = left.sortedByDescending { sums[it] }.take((left.size + 1) / 2)
            }
            val usual = score(world.copy(), options[0])
            for (option in left) {
                val gain = (score(world.copy(), options[option]) - usual).toDouble()
                sums[option] += gain
                squares[option] += gain * gain
            }
        }
        val n = worlds.size
        fun certainty(option: Int): Double {
            val mean = sums[option] / n
            val variance = (squares[option] / n - mean * mean) / (n - 1)
            return mean - DOUBT * sqrt(variance.coerceAtLeast(0.0))
        }
        val best = left.maxByOrNull(::certainty) ?: return options[0]
        return options[if (certainty(best) > 0) best else 0]
    }

    /** Leaves out cards that are much the same as others, to think faster. */
    private fun candidates(legal: List<Int>): List<Int> {
        val (trumps, others) = legal.partition(Tarot::isTrump)
        val lowest = others.filter { it != Tarot.EXCUSE }.groupBy(Tarot::suit).values.flatMap { suit ->
            listOfNotNull(suit.firstOrNull { Tarot.rank(it) <= 10 }) + suit.filter { Tarot.rank(it) > 10 }
        }
        val plainTrumps = trumps.filter { it != Tarot.PETIT }
        val someTrumps = if (plainTrumps.size <= 4) plainTrumps
        else listOf(0, plainTrumps.size / 3, plainTrumps.size * 2 / 3, plainTrumps.size - 1).map { plainTrumps[it] }
        return lowest + someTrumps + legal.filter { it == Tarot.PETIT || it == Tarot.EXCUSE }
    }

    // ---- The dog ----

    private fun usualCall(deal: TarotDeal, seat: Int): Int {
        val hand = deal.hands[seat]
        // A partner is worth more than playing alone, above all in a suit where one's queen needs help.
        return Tarot.callable(hand).maxBy { card ->
            val suit = hand.filter { it < 56 && Tarot.suit(it) == Tarot.suit(card) }
            (if (card in hand) -100 else 0) + suit.sumOf(Tarot::halfPoints) - suit.size / 2
        }
    }

    /** Sensible ways to put cards aside: emptying some suits, then saving points or keeping them. */
    private fun discards(hand: List<Int>, count: Int): List<List<Int>> {
        val allowed = Tarot.discardable(hand, count)
        val plain = allowed.filter { it < 56 }
        if (plain.size <= count) return emptyList()
        val bySuit = hand.filter { it < 56 }.groupBy(Tarot::suit)
        val loose = plain.groupBy(Tarot::suit)
        return (0 until 16).flatMap { mask ->
            val suits = loose.filterKeys { mask shr it and 1 == 1 }.values
            val chosen = suits.flatten()
            if (suits.size != mask.countOneBits() || chosen.size > count) return@flatMap emptyList()
            val rest = plain - chosen.toSet()
            fun fill(order: (Int) -> Int) = chosen + rest.sortedByDescending(order).take(count - chosen.size)
            listOf(
                fill { atRisk(it, bySuit.getValue(Tarot.suit(it))) },
                // Low cards of short suits, to cut sooner.
                fill { -Tarot.halfPoints(it) * 2 - bySuit.getValue(Tarot.suit(it)).size * 5 },
                // Low cards of long suits, to keep the others guarded.
                fill { -Tarot.halfPoints(it) * 10 + bySuit.getValue(Tarot.suit(it)).size },
            )
        }
    }

    private fun atRisk(card: Int, suit: List<Int>) =
        Tarot.halfPoints(card) * (if (suit.any(Tarot::isKing)) 1 else 3) - suit.size

    /** A quick discard among [hand], where the cards of [kept] are known to have stayed. */
    private fun usualDiscard(hand: List<Int>, count: Int, kept: Set<Int> = emptySet()): List<Int> {
        val allowed = Tarot.discardable(hand, count).filter { it !in kept }
        val plain = allowed.filter { it < 56 }
        if (plain.size <= count) return plain + allowed.filter { it >= 56 }.take(count - plain.size)
        val bySuit = hand.filter { it < 56 }.groupBy(Tarot::suit)
        val chosen = mutableListOf<Int>()
        // First empty the shortest suits, then save the most exposed points.
        for (suit in bySuit.values.filter { cards -> cards.none { Tarot.isKing(it) || it in kept } }.sortedBy { it.size }) {
            if (chosen.size + suit.size <= count) chosen += suit
        }
        val rest = plain.filter { it !in chosen }.sortedByDescending { atRisk(it, bySuit.getValue(Tarot.suit(it))) }
        return chosen + rest.take(count - chosen.size)
    }

    // ---- Habits, used to play the imagined deals ----

    private fun finish(deal: TarotDeal): TarotDeal {
        while (true) {
            val seat = deal.actor
            when (deal.phase) {
                TarotDeal.Phase.CALLING -> deal.call(seat, usualCall(deal, seat))
                TarotDeal.Phase.DISCARDING -> deal.discard(seat, usualDiscard(deal.hands[seat], deal.dogSize))
                TarotDeal.Phase.PLAYING -> if (deal.trickDone) deal.collect() else deal.play(seat, habit(deal, seat))
                else -> return deal
            }
        }
    }

    /** Whether [seat] would take [other] for an ally, even when the partner of the taker is still secret. */
    private fun trusts(deal: TarotDeal, seat: Int, other: Int) = when {
        seat == other -> true
        deal.players < 5 || deal.partnerKnown || seat == deal.partner -> deal.isAttack(seat) == deal.isAttack(other)
        // The taker trusts nobody yet, and the defenders suspect nobody but the taker.
        else -> seat != deal.taker && other != deal.taker
    }

    /** The highest card of a suit that has not been played before this trick, or -1. */
    private fun master(deal: TarotDeal, suit: Int): Int {
        val lowest = suit * 14
        var card = if (suit == Tarot.TRUMPS) Tarot.TRUMP_21 else lowest + 13
        while (card >= lowest && deal.played[card] && card !in deal.trick) card--
        return if (card >= lowest) card else -1
    }

    /** A reasonable card, chosen without looking at the hands of the others. */
    private fun habit(deal: TarotDeal, seat: Int): Int {
        val legal = deal.legalCards(seat)
        if (legal.size == 1) return legal[0]
        // The Excuse is lost if it is kept for the last trick.
        if (deal.hands[seat].size == 2 && Tarot.EXCUSE in legal) return Tarot.EXCUSE
        val cards = legal.filter { it != Tarot.EXCUSE }
        val trick = deal.trick
        val bestIndex = Tarot.winner(trick)
        if (bestIndex < 0) return lead(deal, seat, cards)

        val best = trick[bestIndex]
        val ally = trusts(deal, seat, (deal.leader + bestIndex) % deal.players)
        val last = trick.size == deal.players - 1
        val cheapest = cards.minBy { Tarot.halfPoints(it) * 100 + Tarot.rank(it) }
        if (ally && (last || best >= master(deal, Tarot.TRUMPS))) {
            // Feed points to our side.
            val gifts = cards.filter { it != Tarot.TRUMP_21 }
            return gifts.maxByOrNull { Tarot.halfPoints(it) * 100 - Tarot.rank(it) } ?: cheapest
        }
        val winning = cards.filter { Tarot.beats(it, best) }
        if (winning.isNotEmpty() && !ally) {
            if (Tarot.isTrump(winning[0])) {
                // Cutting is the best way to save the petit, when nobody else is likely to cut higher.
                if (Tarot.PETIT in winning && (last || followedByAll(deal, seat, best))) return Tarot.PETIT
                return winning.firstOrNull { it != Tarot.PETIT } ?: cheapest
            }
            val top = winning.last()
            if (last || top == master(deal, Tarot.suit(top))) return top
        }
        if (Tarot.EXCUSE in legal && Tarot.halfPoints(cheapest) >= 5) return Tarot.EXCUSE
        return cheapest
    }

    /** Whether those who play after [seat] probably still have cards of the suit of [best], which was led. */
    private fun followedByAll(deal: TarotDeal, seat: Int, best: Int): Boolean {
        if (best >= 56) return false
        val suit = Tarot.suit(best)
        val later = (1 until deal.players - deal.trick.size).map { (seat + it) % deal.players }
        return later.none { deal.lacks[it][suit] } && deal.countPlayed(suit) <= deal.players + 1
    }

    private fun lead(deal: TarotDeal, seat: Int, cards: List<Int>): Int {
        if (cards.isEmpty()) return Tarot.EXCUSE
        val trumps = cards.filter { Tarot.isTrump(it) && it != Tarot.PETIT }
        val plain = cards.filter { it < 56 }
        if (deal.isAttack(seat)) {
            // Draw the trumps out, with the highest of all, when ours outnumber those of each defender.
            val others = 21 - (Tarot.PETIT..Tarot.TRUMP_21).count { deal.played[it] } - trumps.size
            if (trumps.isNotEmpty() && trumps.last() == master(deal, Tarot.TRUMPS) && others > 0 && trumps.size >= others / 2) {
                return trumps.last()
            }
        } else if (!deal.lacks[deal.taker][Tarot.TRUMPS]) {
            // Force the taker to cut.
            val forcing = plain.filter { deal.lacks[deal.taker][Tarot.suit(it)] }
            if (forcing.isNotEmpty()) return forcing.minBy { Tarot.halfPoints(it) * 100 + it }
        }
        if (plain.isEmpty()) return trumps.firstOrNull() ?: cards[0]
        val suits = plain.groupBy(Tarot::suit)
        // Cash the kings and queens that nobody can beat, while the others still have to follow.
        suits.filter { (suit, own) ->
            own.last() == master(deal, suit) && Tarot.halfPoints(own.last()) >= 5 &&
                14 - deal.countPlayed(suit) - own.size >= deal.players &&
                (0 until deal.players).none { it != seat && deal.lacks[it][suit] }
        }.values.map { it.last() }.maxByOrNull(Tarot::halfPoints)?.let { return it }
        val longest = suits.values.maxBy { it.size }
        return if (Tarot.isKing(longest.last()) && longest.size < 5) longest.last() else longest[0]
    }

    // ---- Imagination ----

    private fun imagine(deal: TarotDeal, seat: Int, count: Int, random: Random): List<TarotDeal> {
        val imagination = Imagination(deal, seat)
        return List(count) { imagination.next(random) }
    }

    internal fun imagine(deal: TarotDeal, seat: Int, random: Random) = Imagination(deal, seat).next(random)

    /** Makes up deals that agree with everything [seat] has seen, where the hidden cards are placed at random. */
    private class Imagination(private val deal: TarotDeal, private val seat: Int) {
        private val own = deal.hands[seat]
        private val inPlay = deal.phase == TarotDeal.Phase.PLAYING
        private val dogShown = deal.dogTaken && (inPlay || deal.phase == TarotDeal.Phase.DISCARDING)
        private val knowsAside = inPlay && deal.dogTaken && seat == deal.taker

        // The last place holds the cards put aside, or the dog that nobody has seen.
        private val pile = deal.players
        private val room = IntArray(deal.players + 1) { if (it == pile || it == seat) 0 else deal.hands[it].size }
        private val hidden: IntArray

        /** Where each card may be, as bits. */
        private val places = IntArray(78)

        init {
            if (!knowsAside && (inPlay || !dogShown)) room[pile] = deal.dogSize
            hidden = Tarot.deck.filter { !deal.played[it] && it !in own && !(knowsAside && it in deal.aside) }.toIntArray()
            for (card in hidden) places[card] = room.indices.sumOf { if (allowed(card, it)) 1 shl it else 0 }
        }

        private fun allowed(card: Int, place: Int): Boolean {
            if (room[place] == 0) return false
            if (dogShown && inPlay && card >= 56 && card in deal.aside) return place == pile
            for (other in deal.handfuls.indices) if (deal.handfuls[other]?.contains(card) == true) return place == other
            if (dogShown && card in deal.dog && place != deal.taker && place != pile) return false
            if (place == pile) return !dogShown || (card < 56 && !Tarot.isKing(card))
            // Takers seldom call a card of their own.
            if (card == deal.calledCard && place == deal.taker && !(dogShown && card in deal.dog)) return false
            if (card == Tarot.EXCUSE) return true
            return !deal.lacks[place][Tarot.suit(card)] && !(Tarot.isTrump(card) && card > deal.trumpsBelow[place])
        }

        fun next(random: Random): TarotDeal {
            val given = Array(deal.players + 1) { ArrayList<Int>(24) }
            var attempt = 0
            // After many failures, forget what is known of the cards that fit nowhere: too rare to matter.
            while (!deal(random, given, forgetful = attempt++ >= 12)) given.forEach { it.clear() }
            if (dogShown && inPlay && !knowsAside) putAside(deal, given[deal.taker], given[pile])
            val hands = Array<MutableList<Int>>(deal.players) { if (it == seat) own.toMutableList() else given[it].apply { sort() } }
            val aside = if (knowsAside) deal.aside else if (inPlay) given[pile] else deal.aside
            return deal.copy(hands, if (dogShown) deal.dog else given[pile], aside)
        }

        private fun deal(random: Random, given: Array<ArrayList<Int>>, forgetful: Boolean): Boolean {
            for (i in hidden.size - 1 downTo 1) {
                val j = random.nextInt(i + 1)
                val card = hidden[i]
                hidden[i] = hidden[j]
                hidden[j] = card
            }
            val left = room.copyOf()
            // The most constrained cards first.
            for (freedom in 0..pile + 1) for (card in hidden) {
                if (places[card].countOneBits() != freedom) continue
                var options = 0
                var total = 0
                for (place in left.indices) if (left[place] > 0 && places[card] shr place and 1 == 1) {
                    options += 1 shl place
                    total += left[place]
                }
                if (total == 0) {
                    if (!forgetful) return false
                    for (place in left.indices) if (left[place] > 0) {
                        options += 1 shl place
                        total += left[place]
                    }
                }
                var pick = random.nextInt(total)
                var place = -1
                while (pick >= 0) {
                    place++
                    if (options shr place and 1 == 1) pick -= left[place]
                }
                left[place]--
                given[place].add(card)
            }
            return true
        }
    }

    /** Has the taker put aside what they probably would, among the cards that they are imagined to have had. */
    private fun putAside(deal: TarotDeal, hand: MutableList<Int>, aside: MutableList<Int>) {
        val lacks = deal.lacks[deal.taker]
        // Known to be there: trumps that were shown, and suits that the taker had run out of.
        val certain = aside.filter { it >= 56 || lacks[Tarot.suit(it)] }
        val played = Tarot.deck.filter { deal.playedBy[it] == deal.taker }
        val pool = (hand + aside).filter { it !in certain }
        val chosen = usualDiscard((pool + played).sorted(), aside.size - certain.size, played.toSet())
        if (chosen.size != aside.size - certain.size || chosen.any { it >= 56 }) return
        aside.clear()
        aside += certain + chosen
        hand.clear()
        hand += pool.filter { it !in chosen }
    }
}
