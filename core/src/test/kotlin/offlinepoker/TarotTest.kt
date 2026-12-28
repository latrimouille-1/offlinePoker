package offlinepoker

import offlinepoker.engine.BotLevel
import offlinepoker.engine.IllegalMoveException
import offlinepoker.engine.Misere
import offlinepoker.engine.Tarot
import offlinepoker.engine.TarotBid
import offlinepoker.engine.TarotBot
import offlinepoker.engine.TarotDeal
import offlinepoker.engine.TarotDeal.Phase
import java.util.Random
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TarotTest {
    private val random = Random(11)

    private fun cards(text: String) = text.split(' ').filter { it.isNotEmpty() }.map { Tarot.parse(it)!! }
    private fun codes(cards: List<Int>) = cards.joinToString(" ", transform = Tarot::code)
    private fun legal(hand: String, trick: String) = codes(Tarot.legal(cards(hand), cards(trick)))

    /** A deal where the first cards of each hand and of the dog are given, and the rest is filled in order. */
    private fun deal(players: Int, hands: List<String>, dog: String = "", first: Int = 0): TarotDeal {
        val given = hands.map { cards(it).toMutableList() }
        val dogCards = cards(dog).toMutableList()
        val rest = (Tarot.deck - given.flatten().toSet() - dogCards.toSet()).toMutableList()
        for (hand in given) while (hand.size < TarotDeal.handSize(players)) hand += rest.removeFirst()
        return TarotDeal(players, first, given.flatten() + dogCards + rest)
    }

    @Test
    fun theDeckIsWorth91Points() {
        assertEquals(78, Tarot.deck.map(Tarot::code).toSet().size)
        assertEquals(182, Tarot.deck.sumOf(Tarot::halfPoints))
        assertEquals(listOf(9, 7, 5, 3, 1, 9, 9, 9, 1), cards("h14 h13 h12 h11 h10 t1 t21 x t20").map(Tarot::halfPoints))
    }

    @Test
    fun cardsThatMayBePlayed() {
        assertEquals("s2 s9 x", legal("s2 s9 h3 t5 x", "s14"), "follow suit")
        assertEquals("t5 t9 x", legal("h3 t5 t9 x", "s14"), "or cut")
        assertEquals("t9 x", legal("h3 t5 t9 x", "s14 t7"), "and go higher")
        assertEquals("t5 t9", legal("h3 t5 t9", "s14 t12"), "or lower if there is no choice")
        assertEquals("h3 d4 x", legal("h3 d4 x", "s14 t12"), "anything without suit nor trumps")
        assertEquals("t9", legal("h3 t5 t9", "t7"), "going higher on trumps too")
        assertEquals("s2", legal("s2 h3 t5", "x s7"), "the card after the Excuse gives the suit")
        assertEquals("s2 h3 t5", legal("s2 h3 t5", "x"))
        assertEquals("s2", legal("s2 h3 t9", "s14 t7"), "a suit is followed even after a cut")
    }

    @Test
    fun winnerOfATrick() {
        fun winner(trick: String) = Tarot.winner(cards(trick))
        assertEquals(1, winner("s3 s14 h14 s10"))
        assertEquals(2, winner("s3 s14 t1 x"))
        assertEquals(3, winner("s3 t4 x t20"))
        assertEquals(1, winner("x h2 s14 h1"))
    }

    @Test
    fun discardingKingsAndOudlersIsForbidden() {
        val hand = cards("s1 s2 s14 h1 h2 h3 h4 t1 t5 x")
        assertTrue(Tarot.isLegalDiscard(hand, cards("s1 s2 h1 h2 h3 h4"), 6))
        for (bad in listOf("s14 s2 h1 h2 h3 h4", "t1 s2 h1 h2 h3 h4", "t5 s2 h1 h2 h3 h4", "s1 s1 h1 h2 h3 h4", "s1 s2 h1", "d1 s2 h1 h2 h3 h4")) {
            assertFalse(Tarot.isLegalDiscard(hand, cards(bad), 6), bad)
        }
        // With too few other cards, they all go, and trumps complete them.
        val trumps = cards("s14 h1 h2 t1 t5 t6 t7 t21")
        assertTrue(Tarot.isLegalDiscard(trumps, cards("h1 h2 t5"), 3))
        assertFalse(Tarot.isLegalDiscard(trumps, cards("h1 t6 t5"), 3))
    }

    @Test
    fun biddingGoesUpAndEachSpeaksOnce() {
        val deal = deal(4, listOf("t1 t2", "t3", "t4", "t5"), first = 2)
        deal.bid(2, TarotBid.PETITE)
        assertFailsWith<IllegalMoveException> { deal.bid(3, TarotBid.PETITE) }
        assertFailsWith<IllegalMoveException> { deal.bid(0, TarotBid.GARDE) }
        deal.bid(3, TarotBid.PASS)
        deal.bid(0, TarotBid.GARDE)
        deal.bid(1, TarotBid.PASS)
        assertEquals(Phase.DISCARDING, deal.phase)
        assertEquals(0, deal.taker)
        assertEquals(24, deal.hands[0].size)
        deal.discard(0, TarotBot.discard(deal, 0, BotLevel.EASY, random))
        assertEquals(18, deal.hands[0].size)
        assertEquals(2, deal.actor, "the first to speak also leads")
    }

    @Test
    fun cancelledDeals() {
        val passed = deal(4, listOf("t1 t2", "t3", "t4", "t5"))
        repeat(4) { passed.bid(it, TarotBid.PASS) }
        assertEquals(Phase.CANCELLED, passed.phase)
        val plain = "s1 s2 s3 s4 s5 s6 s7 s8 s9 s10 h1 h2 h3 h4 h5 h6 h7"
        assertEquals(Phase.CANCELLED, deal(4, listOf("$plain t1", "t3", "t4", "t5")).phase)
        assertEquals(Phase.BIDDING, deal(4, listOf("${plain.substringBeforeLast(' ')} t1 x", "t3", "t4", "t5")).phase)
    }

    @Test
    fun calledKingMakesASecretPartner() {
        val deal = deal(5, listOf("s14 h1 t1 t2", "h14 h2 t3", "t4", "t5", "t6"))
        deal.bid(0, TarotBid.GARDE_SANS)
        for (seat in 1..4) deal.bid(seat, TarotBid.PASS)
        assertFailsWith<IllegalMoveException> { deal.call(0, cards("h13")[0]) }
        deal.call(0, cards("h14")[0])
        assertEquals(1, deal.partner)
        assertFalse(deal.partnerKnown)
        assertFalse(cards("h1")[0] in deal.legalCards(0), "the suit called cannot be led first")
        assertEquals(listOf(2, 1, -1, -1, -1), (0..4).map(deal::share))

        val alone = deal(5, listOf("s14 t1 t2", "t3", "t4", "t5", "t6"), dog = "h14")
        alone.bid(0, TarotBid.GARDE)
        for (seat in 1..4) alone.bid(seat, TarotBid.PASS)
        alone.call(0, cards("h14")[0])
        assertEquals(-1, alone.partner)
        assertTrue(alone.partnerKnown, "everyone sees the king in the dog")
        assertEquals(listOf(4, -1, -1, -1, -1), (0..4).map(alone::share))
        assertEquals("s13 h13 c13 d13", codes(Tarot.callable(cards("s14 h14 c14 d14 t1"))))
    }

    /** Plays the lowest legal card, or the card wished for each trick. */
    private fun playOut(deal: TarotDeal, wish: (Int, List<Int>) -> Int = { _, legal -> legal[0] }): TarotDeal {
        while (deal.phase == Phase.PLAYING) {
            if (deal.trickDone) deal.collect() else deal.play(deal.actor, wish(deal.actor, deal.legalCards(deal.actor)))
        }
        return deal
    }

    /** The taker holds the 18 highest trumps, less one card. */
    private fun trumpHand(extra: String) = (5..21).joinToString(" ") { "t$it" } + " $extra"

    @Test
    fun slamWithTheExcuseLast() {
        val deal = deal(4, listOf(trumpHand("x"), "t1 t2", "t3", "t4"))
        deal.bid(0, TarotBid.GARDE_CONTRE)
        assertEquals(Phase.PLAYING, deal.phase, "nobody can bid higher")
        val result = playOut(deal) { seat, legal -> if (seat == 0) legal.filter { it != Tarot.EXCUSE }.lastOrNull() ?: legal[0] else legal[0] }.result!!
        assertEquals(1, result.slam)
        assertEquals(3, result.oudlers)
        val dog = deal.dog.sumOf(Tarot::halfPoints)
        assertEquals(182 - dog, result.halfPoints)
        assertEquals((25 + (182 - dog - 72 + 1) / 2) * 6 + 200, result.score)
    }

    @Test
    fun excuseChangesSidesInTheLastTrick() {
        fun play(last: Boolean): TarotDeal {
            val deal = deal(4, listOf("x s1 s2", "s14 t1 t2", "t3", "t4"))
            deal.bid(0, TarotBid.GARDE_SANS)
            for (seat in 1..3) deal.bid(seat, TarotBid.PASS)
            return playOut(deal) { seat, legal -> if (seat == 0 && last) legal.first() else legal.last() }
        }
        // The taker holds the Excuse, and nothing else that could win an oudler but the dog.
        val kept = play(last = true)
        val saved = play(last = false)
        assertTrue(Tarot.EXCUSE in kept.lastTrick)
        fun boutsWon(deal: TarotDeal) = deal.result!!.oudlers - deal.dog.count(Tarot::isOudler)
        assertEquals(boutsWon(saved), boutsWon(kept) + 1)
    }

    @Test
    fun handfuls() {
        val deal = deal(4, listOf(trumpHand("t1"), "t2 s1", "t3", "t4"))
        deal.bid(0, TarotBid.GARDE_CONTRE)
        assertEquals(15, deal.handfulSize(0))
        deal.showHandful(0)
        assertFalse(Tarot.PETIT in deal.handfuls[0]!!, "the petit stays secret")
        assertEquals(0, deal.handfulSize(0), "only once")
        val result = playOut(deal) { _, legal -> legal.last() }.result!!
        assertEquals(40, result.handfuls)
        val withExcuse = deal(4, listOf("t1 t2 t3 t4 t5 t6 t7 t8 t9 x", "t10 t11", "t12", "t13"))
        withExcuse.bid(0, TarotBid.GARDE_CONTRE)
        withExcuse.showHandful(0)
        assertTrue(Tarot.EXCUSE in withExcuse.handfuls[0]!!)
    }

    @Test
    fun poigneeStartsAtEightTrumpsWithFive() {
        for ((trumps, size) in listOf(7 to 0, 8 to 8, 9 to 8, 10 to 10, 13 to 13)) {
            val hand = (2..trumps + 1).joinToString(" ") { "t$it" } + (1..15 - trumps).joinToString("") { " s$it" }
            val deal = deal(5, listOf(hand, "t1 x", "t20", "t21", "t19"))
            deal.bid(0, TarotBid.GARDE_CONTRE)
            deal.call(0, cards("h14")[0])
            assertEquals(size, deal.handfulSize(0), "$trumps trumps")
        }
    }

    @Test
    fun miseres() {
        val poor = "s1 s2 s3 s4 s5 s6 s7 s8 s9 s10 h1 h2 h3 h4 h5"
        val deal = deal(5, listOf("t2 t3 t4 t5", poor, "t1 t6", "t7", "x t8"))
        deal.bid(0, TarotBid.GARDE_CONTRE)
        deal.call(0, cards("d14")[0])
        assertEquals(emptyList(), deal.possibleMiseres(1), "not before one's turn")
        deal.play(0, cards("t2")[0])
        assertEquals(listOf(Misere.TRUMPS, Misere.HEADS), deal.possibleMiseres(1))
        deal.declareMisere(1, Misere.TRUMPS)
        assertFailsWith<IllegalMoveException> { deal.declareMisere(1, Misere.TRUMPS) }
        deal.declareMisere(1, Misere.HEADS)
        deal.play(1, deal.legalCards(1)[0])
        assertEquals(emptyList(), deal.possibleMiseres(2))
        playOut(deal)
        val score = deal.result!!.score
        assertEquals(listOf(-20, 80, -20, -20, -20), (0..4).map { deal.points(it) - deal.share(it) * score })
        assertEquals(0, (0..4).sumOf(deal::points))

        assertFalse(Misere.TRUMPS.fits(cards("s1 x")))
        assertTrue(Misere.HEADS.fits(cards("s1 s10 t2 t20")))
        for (bad in listOf("s11", "h14", "x", "t1", "t21")) assertFalse(Misere.HEADS.fits(cards("s1 $bad")), bad)
    }

    // ---- Whole deals played by bots ----

    private fun playDeal(players: Int, levels: (Int) -> BotLevel, deck: List<Int> = Tarot.deck.shuffled(random)): TarotDeal {
        val deal = TarotDeal(players, random.nextInt(players), deck)
        while (deal.phase != Phase.FINISHED && deal.phase != Phase.CANCELLED) {
            val seat = deal.actor
            when (deal.phase) {
                Phase.BIDDING -> deal.bid(seat, TarotBot.bid(deal, seat, levels(seat), random))
                Phase.CALLING -> deal.call(seat, TarotBot.call(deal, seat, BotLevel.EASY, random))
                Phase.DISCARDING -> deal.discard(seat, TarotBot.discard(deal, seat, BotLevel.EASY, random))
                else -> if (deal.trickDone) deal.collect() else {
                    if (TarotBot.showsHandful(deal, seat)) deal.showHandful(seat)
                    deal.play(seat, TarotBot.play(deal, seat, levels(seat), random))
                }
            }
        }
        return deal
    }

    @Test
    fun wholeDealsAreConsistentWithAnyNumberOfPlayers() {
        for (players in 3..5) {
            val finished = (1..1500).map { playDeal(players, { BotLevel.EASY }) }.filter { it.phase == Phase.FINISHED }
            val made = finished.count { it.result!!.made }
            println("Tarot with $players: ${finished.size}/1500 played, $made made, " +
                finished.groupingBy { it.bid }.eachCount().toSortedMap())
            assertTrue(finished.size > 750, "bots do bid")
            assertTrue(made * 1.0 / finished.size in 0.35..0.9, "and are neither reckless nor timid")
            for (deal in finished) {
                val result = deal.result!!
                assertEquals(0, (0 until players).sumOf(deal::share))
                assertEquals((78 - deal.dogSize) / players, deal.tricksWon.sum())
                assertTrue(result.halfPoints in 0..182 && result.oudlers in 0..3)
                // With four players, points are whole, unless the Excuse changed sides for nothing in the last trick.
                if (players == 4 && Tarot.EXCUSE !in deal.lastTrick) assertEquals(0, result.halfPoints % 2)
                assertEquals(result.score > 0, result.made || abs(result.score) < 0)
            }
        }
    }

    @Test
    fun imaginedDealsRespectWhatIsKnown() {
        repeat(150) {
            val players = 3 + it % 3
            val deal = TarotDeal(players, 0, Tarot.deck.shuffled(random))
            if (deal.phase == Phase.CANCELLED) return@repeat
            deal.bid(0, if (it % 2 == 0) TarotBid.GARDE else TarotBid.GARDE_SANS)
            for (seat in 1 until players) deal.bid(seat, TarotBid.PASS)
            if (players == 5) deal.call(0, TarotBot.call(deal, 0, BotLevel.EASY, random))
            if (deal.phase == Phase.DISCARDING) deal.discard(0, TarotBot.discard(deal, 0, BotLevel.EASY, random))
            while (deal.phase == Phase.PLAYING) {
                if (deal.trickDone) {
                    deal.collect()
                    continue
                }
                val seat = deal.actor
                val world = TarotBot.imagine(deal, seat, random)
                assertEquals(deal.hands[seat], world.hands[seat])
                assertEquals(deal.hands.map { hand -> hand.size }, world.hands.map { hand -> hand.size })
                val everything = world.hands.flatMap { hand -> hand } + world.aside + Tarot.deck.filter { card -> deal.played[card] }
                assertEquals(Tarot.deck, everything.sorted())
                val legal = deal.legalCards(seat)
                deal.play(seat, legal[random.nextInt(legal.size)])
            }
        }
    }

    /** If the cards that a bot cannot see are swapped around, it must always decide the same. */
    @Test
    fun botsNeverKnowTheHandsOfTheOthers() {
        var decisions = 0
        repeat(60) { round ->
            val players = 3 + round % 3
            val level = if (round % 4 == 3) BotLevel.HARD else BotLevel.NORMAL
            val deal = TarotDeal(players, 0, Tarot.deck.shuffled(random))
            while (deal.phase != Phase.FINISHED && deal.phase != Phase.CANCELLED) {
                if (deal.trickDone) {
                    deal.collect()
                    continue
                }
                val seat = deal.actor
                val other = TarotBot.imagine(deal.seenBy(seat), seat, random)
                val seed = random.nextLong()
                fun <T> decide(choose: (TarotDeal, Random) -> T): T {
                    val choice = choose(deal, Random(seed))
                    assertEquals(choice, choose(other, Random(seed)), "${deal.phase} with $players")
                    decisions++
                    return choice
                }
                when (deal.phase) {
                    Phase.BIDDING -> deal.bid(seat, decide { it, random -> TarotBot.bid(it, seat, level, random) })
                    Phase.CALLING -> deal.call(seat, decide { it, random -> TarotBot.call(it, seat, level, random) })
                    Phase.DISCARDING -> deal.discard(seat, decide { it, random -> TarotBot.discard(it, seat, level, random) })
                    else -> deal.play(seat, decide { it, random -> TarotBot.play(it, seat, level, random) })
                }
            }
        }
        assertTrue(decisions > 1000, "$decisions")
    }

    @Test
    fun hiddenCardsAreAbsentFromWhatASeatSees() {
        val deal = deal(5, listOf("s14 h1 t1 t2", "h14 h2 t3", "t4", "t5", "t6"))
        fun check(seat: Int, dog: Boolean, aside: Boolean) {
            val seen = deal.seenBy(seat)
            assertEquals(deal.hands[seat], seen.hands[seat])
            for (other in 0..4) if (other != seat) assertTrue(seen.hands[other].all { it == TarotDeal.HIDDEN })
            assertEquals(dog, seen.dog == deal.dog)
            if (!dog) assertTrue(seen.dog.all { it == TarotDeal.HIDDEN })
            if (!aside) assertTrue(seen.aside.all { it == TarotDeal.HIDDEN || Tarot.isTrump(it) })
        }
        for (seat in 0..4) check(seat, dog = false, aside = false)
        deal.bid(0, TarotBid.GARDE)
        for (seat in 1..4) deal.bid(seat, TarotBid.PASS)
        deal.call(0, cards("h14")[0])
        deal.discard(0, TarotBot.discard(deal, 0, BotLevel.EASY, random))
        for (seat in 0..4) {
            check(seat, dog = true, aside = seat == 0)
            // Only the partner knows who the partner is.
            assertEquals(if (seat == 1) 1 else -1, deal.seenBy(seat).partner)
        }
    }
}
