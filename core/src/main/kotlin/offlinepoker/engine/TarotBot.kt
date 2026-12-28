package offlinepoker.engine

import java.util.Random

/**
 * Computer players for tarot. They never look at hidden cards: from what they have seen, they imagine
 * ways in which the rest may be dealt, then play each of these deals to its end with simple habits.
 */
object TarotBot {
    private class Skill(val biddingWorlds: Int, val playingWorlds: Int)

    private fun skill(level: BotLevel) = when (level) {
        BotLevel.EASY -> Skill(8, 1)
        BotLevel.NORMAL -> Skill(30, 8)
        BotLevel.HARD -> Skill(60, 40)
    }

    // ---- Decisions ----

    fun bid(deal: TarotDeal, seat: Int, level: BotLevel, random: Random): TarotBid {
        val worlds = List(skill(level).biddingWorlds) { imagine(deal, seat, random) }
        fun chance(bid: TarotBid) = worlds.count { world ->
            finish(world.copy().apply { assumeTaker(seat, bid) }).result!!.made
        }.toDouble() / worlds.size

        val taking = chance(TarotBid.GARDE)
        val wanted = when {
            taking < 0.45 -> TarotBid.PASS
            taking < 0.6 -> TarotBid.PETITE
            taking < 0.85 -> TarotBid.GARDE
            chance(TarotBid.GARDE_CONTRE) >= 0.85 -> TarotBid.GARDE_CONTRE
            chance(TarotBid.GARDE_SANS) >= 0.8 -> TarotBid.GARDE_SANS
            else -> TarotBid.GARDE
        }
        // Someone who would have been happy with less may still go one step higher.
        return when {
            wanted in deal.legalBids() -> wanted
            wanted == TarotBid.PETITE && taking >= 0.55 && deal.bid == TarotBid.PETITE -> TarotBid.GARDE
            else -> TarotBid.PASS
        }
    }

    fun call(deal: TarotDeal, seat: Int): Int {
        val hand = deal.hands[seat]
        val callable = Tarot.callable(hand)
        // A partner is worth more than playing alone, above all in a suit where one's queen needs help.
        return callable.maxBy { card ->
            val suit = hand.filter { it < 56 && Tarot.suit(it) == Tarot.suit(card) }
            (if (card in hand) -100 else 0) + suit.sumOf(Tarot::halfPoints) - suit.size / 2
        }
    }

    fun discard(deal: TarotDeal, seat: Int): List<Int> {
        val hand = deal.hands[seat]
        val count = deal.dogSize
        val allowed = Tarot.discardable(hand, count)
        val plain = allowed.filter { it < 56 }
        if (plain.size <= count) return plain + allowed.filter { it >= 56 }.take(count - plain.size)
        val bySuit = hand.filter { it < 56 }.groupBy(Tarot::suit)
        val chosen = mutableListOf<Int>()
        // First empty the shortest suits, then save the most exposed points.
        for (suit in bySuit.values.filter { cards -> cards.none(Tarot::isKing) }.sortedBy { it.size }) {
            if (chosen.size + suit.size <= count) chosen += suit
        }
        val rest = plain.filter { it !in chosen }.sortedByDescending { card ->
            val suit = bySuit.getValue(Tarot.suit(card))
            Tarot.halfPoints(card) * (if (suit.any(Tarot::isKing)) 1 else 3) - suit.size
        }
        return chosen + rest.take(count - chosen.size)
    }

    fun showsHandful(deal: TarotDeal, seat: Int) = seat == deal.taker && deal.handfulSize(seat) > 0

    fun play(deal: TarotDeal, seat: Int, level: BotLevel, random: Random): Int {
        val legal = deal.legalCards(seat)
        if (legal.size == 1) return legal[0]
        val worlds = List(skill(level).playingWorlds) { imagine(deal, seat, random) }
        if (worlds.size == 1) return habit(worlds[0], seat)
        return candidates(deal, legal).maxBy { card ->
            worlds.sumOf { world ->
                val end = finish(world.copy().apply { play(seat, card) })
                end.result!!.score * if (end.isAttack(seat)) 1 else -1
            }
        }
    }

    /** Leaves out cards that are much the same as others, to think faster. */
    private fun candidates(deal: TarotDeal, legal: List<Int>): List<Int> {
        val (trumps, others) = legal.partition(Tarot::isTrump)
        val lowest = others.filter { it != Tarot.EXCUSE }.groupBy(Tarot::suit).values.flatMap { suit ->
            listOfNotNull(suit.firstOrNull { Tarot.rank(it) <= 10 }) + suit.filter { Tarot.rank(it) > 10 }
        }
        val plainTrumps = trumps.filter { it != Tarot.PETIT }
        val someTrumps = if (plainTrumps.size <= 4) plainTrumps
        else listOf(0, plainTrumps.size / 3, plainTrumps.size * 2 / 3, plainTrumps.size - 1).map { plainTrumps[it] }
        return lowest + someTrumps + legal.filter { it == Tarot.PETIT || it == Tarot.EXCUSE }
    }

    // ---- Habits, used to play the imagined deals ----

    private fun finish(deal: TarotDeal): TarotDeal {
        while (true) {
            val seat = deal.actor
            when (deal.phase) {
                TarotDeal.Phase.CALLING -> deal.call(seat, call(deal, seat))
                TarotDeal.Phase.DISCARDING -> deal.discard(seat, discard(deal, seat))
                TarotDeal.Phase.PLAYING -> if (deal.trickDone) deal.collect() else deal.play(seat, habit(deal, seat))
                else -> return deal
            }
        }
    }

    /** A reasonable card. Only to be used on imagined deals, because it knows who is on whose side. */
    private fun habit(deal: TarotDeal, seat: Int): Int {
        val legal = deal.legalCards(seat)
        if (legal.size == 1) return legal[0]
        val hand = deal.hands[seat]
        val attack = deal.isAttack(seat)
        // The Excuse is lost if it is kept for the last trick.
        if (hand.size == 2 && Tarot.EXCUSE in legal) return Tarot.EXCUSE
        val cards = legal.filter { it != Tarot.EXCUSE }
        val trick = deal.trick
        val bestIndex = Tarot.winner(trick)
        if (bestIndex < 0) return lead(cards, hand, attack)

        val best = trick[bestIndex]
        val ally = deal.isAttack((deal.leader + bestIndex) % deal.players) == attack
        val last = trick.size == deal.players - 1
        val cheapest = cards.minBy { Tarot.halfPoints(it) * 100 + Tarot.rank(it) }
        if (ally && (last || best >= Tarot.PETIT + 17)) {
            // Feed points to our side.
            val gifts = cards.filter { it != Tarot.TRUMP_21 && (last || it != Tarot.PETIT) }
            return gifts.maxByOrNull { Tarot.halfPoints(it) * 100 - Tarot.rank(it) } ?: cheapest
        }
        val winning = cards.filter { Tarot.beats(it, best) }
        if (winning.isNotEmpty() && !ally) {
            if (Tarot.isTrump(winning[0])) {
                if (last && Tarot.PETIT in winning) return Tarot.PETIT
                return winning.firstOrNull { it != Tarot.PETIT } ?: cheapest
            }
            val top = winning.last()
            if (last || Tarot.isKing(top)) return top
        }
        if (Tarot.EXCUSE in legal && Tarot.halfPoints(cheapest) >= 5) return Tarot.EXCUSE
        return cheapest
    }

    private fun lead(cards: List<Int>, hand: List<Int>, attack: Boolean): Int {
        if (cards.isEmpty()) return hand[0]
        val trumps = cards.filter { Tarot.isTrump(it) && it != Tarot.PETIT }
        val plain = cards.filter { it < 56 }
        // Strong takers draw the trumps out. Others lead their longest suit.
        if (attack && trumps.size * 2 >= hand.size && trumps.isNotEmpty()) return trumps.last()
        if (plain.isEmpty()) return trumps.firstOrNull() ?: cards[0]
        val longest = plain.groupBy(Tarot::suit).values.maxBy { it.size }
        return if (Tarot.isKing(longest.last()) && longest.size < 5) longest.last() else longest[0]
    }

    // ---- Imagination ----

    /** A deal that agrees with everything [seat] has seen, where the hidden cards are placed at random. */
    internal fun imagine(deal: TarotDeal, seat: Int, random: Random): TarotDeal {
        val own = deal.hands[seat]
        val inPlay = deal.phase == TarotDeal.Phase.PLAYING
        val dogShown = deal.dogTaken && (inPlay || deal.phase == TarotDeal.Phase.DISCARDING)
        val knowsAside = inPlay && deal.dogTaken && seat == deal.taker
        // The last place holds the cards put aside, or the dog that nobody has seen.
        val pile = deal.players
        val room = IntArray(deal.players + 1) { if (it == pile || it == seat) 0 else deal.hands[it].size }
        if (!knowsAside && (inPlay || !dogShown)) room[pile] = deal.dogSize

        val hidden = Tarot.deck.filter { card ->
            !deal.played[card] && card !in own && !(knowsAside && card in deal.aside)
        }.toMutableList()
        val asideShown = if (dogShown && inPlay) deal.aside.filter { it >= 56 } else emptyList()

        fun allowed(card: Int, place: Int): Boolean {
            if (room[place] == 0) return false
            if (card in asideShown) return place == pile
            for (other in deal.handfuls.indices) if (deal.handfuls[other]?.contains(card) == true) return place == other
            if (dogShown && card in deal.dog && place != deal.taker && place != pile) return false
            if (place == pile) return !dogShown || (card < 56 && !Tarot.isKing(card))
            // Takers seldom call a card of their own.
            if (card == deal.calledCard && place == deal.taker && !(dogShown && card in deal.dog)) return false
            if (card == Tarot.EXCUSE) return true
            return !deal.lacks[place][Tarot.suit(card)] && !(Tarot.isTrump(card) && card > deal.trumpsBelow[place])
        }

        for (attempt in 0..12) {
            hidden.shuffle(random)
            // The most constrained cards first.
            val order = if (inPlay) hidden.sortedBy { card -> room.indices.count { allowed(card, it) } } else hidden
            val left = room.copyOf()
            val places = Array(deal.players + 1) { mutableListOf<Int>() }
            val complete = order.all { card ->
                var options = room.indices.filter { left[it] > 0 && allowed(card, it) }
                // Too rare to matter: rather than failing for ever, forget what is known of this card.
                if (options.isEmpty() && attempt == 12) options = room.indices.filter { left[it] > 0 }
                if (options.isEmpty()) return@all false
                var pick = random.nextInt(options.sumOf { left[it] })
                val place = options.first { pick -= left[it]; pick < 0 }
                left[place]--
                places[place].add(card)
            }
            if (!complete) continue
            val hands = Array(deal.players) { if (it == seat) own.toMutableList() else places[it].apply { sort() } }
            val aside = if (knowsAside) deal.aside else if (inPlay) places[pile] else deal.aside
            return deal.copy(hands, if (dogShown) deal.dog else places[pile], aside)
        }
        error("unreachable")
    }
}
