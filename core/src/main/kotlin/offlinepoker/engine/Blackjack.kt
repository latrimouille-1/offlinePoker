package offlinepoker.engine

import java.util.Random

enum class BlackjackAction { HIT, STAND, DOUBLE, SPLIT }

enum class BlackjackResult { BLACKJACK, WIN, PUSH, LOSE, BUST }

class BlackjackHand internal constructor(cards: List<Card>, bet: Int, val fromSplit: Boolean = false) {
    val cards = cards.toMutableList()
    var bet = bet
        internal set
    var done = false
        internal set
    var result: BlackjackResult? = null
        internal set

    val total get() = total(cards)
    val soft get() = isSoft(cards)

    /** An ace and a ten dealt together. After a split, it only counts as an ordinary 21. */
    val isBlackjack get() = !fromSplit && isBlackjack(cards)

    companion object {
        fun value(card: Card) = when {
            card.rank == 14 -> 11
            card.rank >= 10 -> 10
            else -> card.rank
        }

        private fun hardTotal(cards: List<Card>) = cards.sumOf { if (it.rank == 14) 1 else value(it) }

        /** True when an ace counts as eleven. */
        fun isSoft(cards: List<Card>) = cards.any { it.rank == 14 } && hardTotal(cards) + 10 <= 21

        fun total(cards: List<Card>) = hardTotal(cards) + if (isSoft(cards)) 10 else 0

        fun isBlackjack(cards: List<Card>) = cards.size == 2 && total(cards) == 21
    }
}

class BlackjackPlayer internal constructor(val id: String, val stack: Int, bet: Int, cards: List<Card>) {
    val hands = mutableListOf(BlackjackHand(cards, bet))
    val totalBet get() = hands.sumOf { it.bet }

    /** Chips placed on the dealer having a blackjack, and what they won or lost once that is known. */
    var insurance = 0
        internal set
    var insuranceNet: Int? = null
        internal set

    val chipsLeft get() = stack - totalBet - insurance

    /** Chips won or lost, once the round is finished. */
    var net = 0
        internal set
}

/**
 * A round of blackjack against the house, once the bets are placed.
 *
 * Rules: the dealer stands on every 17 and checks for a blackjack first, a blackjack pays 3 to 2,
 * doubling is allowed on any two cards, and pairs can be split up to four hands. Split aces
 * receive a single card each.
 *
 * When the dealer shows an ace, players are first offered an insurance: a side bet of half their own,
 * which pays 2 to 1 if the dealer has a blackjack. They all answer before the dealer checks.
 */
class BlackjackRound(bets: List<Bet>, deck: List<Card>) {
    class Bet(val id: String, val amount: Int, val stack: Int)

    private val cards = ArrayDeque(deck)
    val players: List<BlackjackPlayer>
    val dealer = mutableListOf<Card>()

    var dealerRevealed = false
        private set
    var finished = false
        private set
    private val undecided = mutableSetOf<String>()
    private var playerIndex = 0
    var handIndex = 0
        private set

    init {
        require(bets.isNotEmpty() && bets.all { it.amount in 1..it.stack })
        val first = bets.map { cards.removeFirst() }
        dealer += cards.removeFirst()
        val second = bets.map { cards.removeFirst() }
        dealer += cards.removeFirst()
        players = bets.mapIndexed { i, bet -> BlackjackPlayer(bet.id, bet.stack, bet.amount, listOf(first[i], second[i])) }
        for (player in players) if (player.hands[0].isBlackjack) player.hands[0].done = true
        if (dealer[0].rank == 14) players.filter { insuranceCost(it) in 1..it.chipsLeft }.forEach { undecided += it.id }
        if (undecided.isEmpty()) checkDealerBlackjack()
    }

    /** The players who have not answered the offer of an insurance yet. Nobody plays before they have. */
    val insuring: Set<String> get() = undecided

    /** Half the bet, rounded down. */
    fun insuranceCost(player: BlackjackPlayer) = player.hands[0].bet / 2

    fun answerInsurance(playerId: String, accept: Boolean) {
        if (!undecided.remove(playerId)) throw IllegalMoveException("NOT_YOUR_TURN")
        val player = players.first { it.id == playerId }
        if (accept) player.insurance = insuranceCost(player)
        if (undecided.isEmpty()) checkDealerBlackjack()
    }

    private fun checkDealerBlackjack() {
        val blackjack = BlackjackHand.isBlackjack(dealer)
        for (player in players) {
            if (player.insurance > 0) player.insuranceNet = if (blackjack) player.insurance * 2 else -player.insurance
            if (blackjack) player.hands[0].done = true
        }
        skipDoneHands()
    }

    /** The player to act, or null when it is the dealer's turn or while insurances are being offered. */
    val actor: BlackjackPlayer? get() = if (undecided.isEmpty()) players.getOrNull(playerIndex) else null
    val currentHand: BlackjackHand? get() = actor?.hands?.get(handIndex)

    fun legalActions(): Set<BlackjackAction> {
        val player = actor ?: return emptySet()
        val hand = currentHand!!
        val canPay = player.chipsLeft >= hand.bet
        val twoCards = hand.cards.size == 2
        val pair = twoCards && BlackjackHand.value(hand.cards[0]) == BlackjackHand.value(hand.cards[1])
        return buildSet {
            add(BlackjackAction.HIT)
            add(BlackjackAction.STAND)
            if (twoCards && canPay) add(BlackjackAction.DOUBLE)
            if (pair && canPay && player.hands.size < 4) add(BlackjackAction.SPLIT)
        }
    }

    fun act(playerId: String, action: BlackjackAction) {
        val player = actor
        if (player == null || player.id != playerId) throw IllegalMoveException("NOT_YOUR_TURN")
        if (action !in legalActions()) throw IllegalMoveException("ILLEGAL_MOVE")
        val hand = currentHand!!
        when (action) {
            BlackjackAction.HIT -> hit(hand)
            BlackjackAction.STAND -> hand.done = true
            BlackjackAction.DOUBLE -> {
                hand.bet *= 2
                hit(hand)
                hand.done = true
            }
            BlackjackAction.SPLIT -> {
                val aces = hand.cards[0].rank == 14
                val halves = hand.cards.map { BlackjackHand(listOf(it), hand.bet, fromSplit = true) }
                halves.forEach {
                    hit(it)
                    if (aces) it.done = true
                }
                player.hands.removeAt(handIndex)
                player.hands.addAll(handIndex, halves)
            }
        }
        skipDoneHands()
    }

    /** Stands on every hand of a player who left. */
    fun standAll(playerId: String) {
        players.firstOrNull { it.id == playerId }?.hands?.forEach { it.done = true }
        if (playerId in undecided) answerInsurance(playerId, false) else skipDoneHands()
    }

    /** The dealer's next step, once every player is done: reveal the hidden card, draw, or settle. */
    fun advanceDealer() {
        check(actor == null && undecided.isEmpty() && !finished)
        // The dealer does not draw when every hand is already won or lost.
        val contested = players.any { player -> player.hands.any { it.total <= 21 && !it.isBlackjack } }
        when {
            !dealerRevealed -> dealerRevealed = true
            contested && BlackjackHand.total(dealer) < 17 -> dealer += cards.removeFirst()
            else -> settle()
        }
    }

    private fun hit(hand: BlackjackHand) {
        hand.cards += cards.removeFirst()
        if (hand.total >= 21) hand.done = true
    }

    private fun skipDoneHands() {
        while (true) {
            val player = actor ?: return
            val next = player.hands.indexOfFirst { !it.done }
            if (next >= 0) {
                handIndex = next
                return
            }
            playerIndex++
            handIndex = 0
        }
    }

    private fun settle() {
        val dealerTotal = BlackjackHand.total(dealer)
        val dealerBlackjack = BlackjackHand.isBlackjack(dealer)
        for (player in players) {
            player.net = player.insuranceNet ?: 0
            for (hand in player.hands) {
                val result = when {
                    hand.total > 21 -> BlackjackResult.BUST
                    hand.isBlackjack -> if (dealerBlackjack) BlackjackResult.PUSH else BlackjackResult.BLACKJACK
                    dealerBlackjack -> BlackjackResult.LOSE
                    dealerTotal > 21 || hand.total > dealerTotal -> BlackjackResult.WIN
                    hand.total == dealerTotal -> BlackjackResult.PUSH
                    else -> BlackjackResult.LOSE
                }
                hand.result = result
                player.net += when (result) {
                    BlackjackResult.BLACKJACK -> hand.bet + hand.bet / 2
                    BlackjackResult.WIN -> hand.bet
                    BlackjackResult.PUSH -> 0
                    BlackjackResult.LOSE, BlackjackResult.BUST -> -hand.bet
                }
            }
        }
        finished = true
    }

    companion object {
        fun shoe() = List(6) { Card.fullDeck() }.flatten()
    }
}

object BlackjackStrategy {
    /** The best known play from the player's own hand and the dealer's visible card ("basic strategy"). */
    fun best(hand: BlackjackHand, dealerCard: Card, legal: Set<BlackjackAction>): BlackjackAction {
        val dealer = BlackjackHand.value(dealerCard)
        val total = hand.total
        fun doubleOr(other: BlackjackAction) = if (BlackjackAction.DOUBLE in legal) BlackjackAction.DOUBLE else other

        if (BlackjackAction.SPLIT in legal) {
            val split = when (BlackjackHand.value(hand.cards[0])) {
                11, 8 -> true
                9 -> dealer in 2..6 || dealer in 8..9
                7, 3, 2 -> dealer in 2..7
                6 -> dealer in 2..6
                4 -> dealer in 5..6
                else -> false
            }
            if (split) return BlackjackAction.SPLIT
        }
        if (hand.soft) {
            return when {
                total >= 19 -> BlackjackAction.STAND
                total == 18 && dealer in 3..6 -> doubleOr(BlackjackAction.STAND)
                total == 18 -> if (dealer in 2..8) BlackjackAction.STAND else BlackjackAction.HIT
                total == 17 && dealer in 3..6 -> doubleOr(BlackjackAction.HIT)
                total in 15..16 && dealer in 4..6 -> doubleOr(BlackjackAction.HIT)
                total in 13..14 && dealer in 5..6 -> doubleOr(BlackjackAction.HIT)
                else -> BlackjackAction.HIT
            }
        }
        return when {
            total >= 17 -> BlackjackAction.STAND
            total >= 13 -> if (dealer in 2..6) BlackjackAction.STAND else BlackjackAction.HIT
            total == 12 -> if (dealer in 4..6) BlackjackAction.STAND else BlackjackAction.HIT
            total == 11 && dealer <= 10 -> doubleOr(BlackjackAction.HIT)
            total == 10 && dealer <= 9 -> doubleOr(BlackjackAction.HIT)
            total == 9 && dealer in 3..6 -> doubleOr(BlackjackAction.HIT)
            else -> BlackjackAction.HIT
        }
    }

    /** An insurance costs more than it returns on average, so only the weakest bots sometimes take one. */
    fun insures(level: BotLevel, random: Random) = level == BotLevel.EASY && random.nextDouble() < 0.4

    /** The play of a bot. Weaker ones often just imitate the dealer. */
    fun choose(round: BlackjackRound, level: BotLevel, random: Random): BlackjackAction {
        val hand = round.currentHand!!
        val instinct = when (level) {
            BotLevel.EASY -> 0.6
            BotLevel.NORMAL -> 0.2
            BotLevel.HARD -> 0.0
        }
        if (random.nextDouble() < instinct) return if (hand.total < 17) BlackjackAction.HIT else BlackjackAction.STAND
        return best(hand, round.dealer[0], round.legalActions())
    }
}
