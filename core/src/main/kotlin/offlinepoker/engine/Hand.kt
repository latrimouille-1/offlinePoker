package offlinepoker.engine

enum class Street { PREFLOP, FLOP, TURN, RIVER }

enum class ActionType { FOLD, CHECK, CALL, RAISE }

class IllegalMoveException(message: String) : Exception(message)

/** A player's state within a single hand. */
class HandPlayer(val id: String, var stack: Int, val holeCards: List<Card>) {
    /** Chips put in during the current betting round. */
    var bet = 0
        internal set

    /** Chips put in since the start of the hand. */
    var totalBet = 0
        internal set
    var folded = false
        internal set
    var lastAction: String? = null
        internal set
    var won = 0
        internal set

    /** The bet level when this player last acted in this round, or null if they have not acted. */
    internal var actedAt: Int? = null

    val allIn get() = !folded && stack == 0
    internal val canAct get() = !folded && stack > 0
}

data class Pot(val amount: Int, val eligible: List<String>, val winners: List<String>)

data class LegalActions(
    val canCheck: Boolean,
    val callAmount: Int,
    val canRaise: Boolean,
    val minRaiseTo: Int,
    val maxRaiseTo: Int,
)

/**
 * One hand of no-limit Texas Hold'em, from the blinds to the payout.
 *
 * [seats] lists the players' ids and stacks in seat order. [dealerIndex] is the button's index in it.
 * When no more betting is possible, the caller reveals the remaining streets with [advanceRunout].
 */
class Hand(
    seats: List<Pair<String, Int>>,
    val dealerIndex: Int,
    val smallBlind: Int,
    val bigBlind: Int,
    deck: List<Card>,
) {
    private val cards = ArrayDeque(deck)
    val players: List<HandPlayer>
    val board = mutableListOf<Card>()
    var street = Street.PREFLOP
        private set
    var currentBet = 0
        private set

    /** Size of the last full bet or raise, which is also the minimum size of the next one. */
    private var raiseSize = bigBlind
    private var actorIndex: Int? = null

    /** True when everyone left is all-in and the remaining board cards are still to come. */
    var awaitingRunout = false
        private set
    var finished = false
        private set

    /** True when the remaining players' cards are visible to everyone. */
    var cardsRevealed = false
        private set
    var pots: List<Pot> = emptyList()
        private set

    val actor: HandPlayer? get() = actorIndex?.let { players[it] }
    val potTotal get() = players.sumOf { it.totalBet }

    init {
        require(seats.size >= 2 && seats.all { it.second > 0 })
        val holeCards = List(seats.size) { mutableListOf<Card>() }
        repeat(2) {
            for (offset in 1..seats.size) holeCards[(dealerIndex + offset) % seats.size] += cards.removeFirst()
        }
        players = seats.mapIndexed { i, (id, stack) -> HandPlayer(id, stack, holeCards[i]) }

        // Heads-up, the dealer posts the small blind and acts first before the flop.
        val smallIndex = if (players.size == 2) dealerIndex else next(dealerIndex)
        val bigIndex = next(smallIndex)
        post(players[smallIndex], smallBlind, "SMALL_BLIND")
        post(players[bigIndex], bigBlind, "BIG_BLIND")
        currentBet = bigBlind
        moveOn(bigIndex)
    }

    fun legalActions(): LegalActions? {
        val player = actor ?: return null
        val maxRaiseTo = player.bet + player.stack
        // A short all-in does not reopen the betting to players who have already acted.
        val reopened = player.actedAt.let { it == null || currentBet - it >= raiseSize }
        val someoneCanRespond = players.any { it !== player && it.canAct }
        return LegalActions(
            canCheck = player.bet == currentBet,
            callAmount = minOf(currentBet - player.bet, player.stack),
            canRaise = maxRaiseTo > currentBet && reopened && someoneCanRespond,
            minRaiseTo = minOf(currentBet + raiseSize, maxRaiseTo),
            maxRaiseTo = maxRaiseTo,
        )
    }

    /** Plays for the current actor. [raiseTo] is the total bet for this round, not the increment. */
    fun act(playerId: String, type: ActionType, raiseTo: Int = 0) {
        val player = actor
        if (player == null || player.id != playerId) throw IllegalMoveException("NOT_YOUR_TURN")
        val legal = legalActions()!!
        when (type) {
            ActionType.FOLD -> {
                player.folded = true
                player.lastAction = "FOLD"
            }
            ActionType.CHECK -> {
                if (!legal.canCheck) throw IllegalMoveException("CANNOT_CHECK")
                player.lastAction = "CHECK"
            }
            ActionType.CALL -> {
                if (legal.canCheck) throw IllegalMoveException("NOTHING_TO_CALL")
                put(player, legal.callAmount)
                player.lastAction = if (player.allIn) "ALL_IN" else "CALL"
            }
            ActionType.RAISE -> {
                if (!legal.canRaise || raiseTo !in legal.minRaiseTo..legal.maxRaiseTo) {
                    throw IllegalMoveException("INVALID_RAISE")
                }
                val opening = currentBet == 0
                put(player, raiseTo - player.bet)
                raiseSize = maxOf(raiseSize, raiseTo - currentBet)
                currentBet = raiseTo
                player.lastAction = if (player.allIn) "ALL_IN" else if (opening) "BET" else "RAISE"
            }
        }
        player.actedAt = currentBet
        moveOn(actorIndex!!)
    }

    /** Folds a player who left the game, even when it is not their turn. */
    fun forceFold(playerId: String) {
        val player = players.firstOrNull { it.id == playerId } ?: return
        if (finished || player.folded) return
        if (actor === player) return act(playerId, ActionType.FOLD)
        player.folded = true
        player.lastAction = "FOLD"
        when {
            players.count { !it.folded } == 1 -> finish()
            // The remaining actor may have nobody left to bet against.
            !awaitingRunout -> moveOn((actorIndex!! + players.size - 1) % players.size)
        }
    }

    /** Deals the next street once everyone is all-in, or ends the hand after the river. */
    fun advanceRunout() {
        check(awaitingRunout)
        if (street == Street.RIVER) finish() else dealNextStreet()
    }

    private fun next(index: Int) = (index + 1) % players.size

    private fun put(player: HandPlayer, amount: Int) {
        val paid = minOf(amount, player.stack)
        player.stack -= paid
        player.bet += paid
        player.totalBet += paid
    }

    private fun post(player: HandPlayer, amount: Int, label: String) {
        put(player, amount)
        player.lastAction = if (player.allIn) "ALL_IN" else label
    }

    /** Gives the turn to the next player after [from] who still has a decision to make. */
    private fun moveOn(from: Int) {
        if (players.count { !it.folded } == 1) return finish()
        val ableToAct = players.count { it.canAct }
        for (offset in 1..players.size) {
            val index = (from + offset) % players.size
            val player = players[index]
            if (!player.canAct) continue
            val owes = player.bet < currentBet
            val yetToAct = player.actedAt == null && ableToAct > 1
            // With a single player able to act, only a bet they have not matched matters.
            val facesRealBet = players.any { it !== player && !it.folded && it.bet > player.bet }
            if (yetToAct || (owes && (ableToAct > 1 || facesRealBet))) {
                actorIndex = index
                return
            }
        }
        actorIndex = null
        endRound()
    }

    private fun endRound() {
        when {
            players.count { it.canAct } <= 1 -> {
                refundUncalledBet()
                cardsRevealed = true
                awaitingRunout = true
            }
            street == Street.RIVER -> finish()
            else -> {
                dealNextStreet()
                moveOn(dealerIndex)
            }
        }
    }

    private fun dealNextStreet() {
        for (player in players) {
            player.bet = 0
            player.actedAt = null
            if (player.canAct) player.lastAction = null
        }
        currentBet = 0
        raiseSize = bigBlind
        cards.removeFirst() // Burn card.
        repeat(if (street == Street.PREFLOP) 3 else 1) { board += cards.removeFirst() }
        street = Street.entries[street.ordinal + 1]
    }

    private fun refundUncalledBet() {
        val top = players.maxBy { it.totalBet }
        val second = players.filter { it !== top }.maxOf { it.totalBet }
        val excess = top.totalBet - second
        if (excess > 0 && !top.folded) {
            top.stack += excess
            top.totalBet -= excess
            top.bet -= excess
        }
    }

    private fun finish() {
        actorIndex = null
        awaitingRunout = false
        refundUncalledBet()
        val remaining = players.filter { !it.folded }
        if (remaining.size > 1) cardsRevealed = true
        val values =
            if (remaining.size > 1) remaining.associateWith { HandEvaluator.evaluate(it.holeCards + board) }
            else emptyMap()

        pots = buildPots().map { (amount, eligible) ->
            val best = eligible.mapNotNull { values[it] }.maxOrNull()
            val winners = eligible.filter { best == null || values.getValue(it).compareTo(best) == 0 }
                .sortedBy { (players.indexOf(it) - dealerIndex - 1 + players.size) % players.size }
            // Odd chips go to the first winners to the left of the button.
            winners.forEachIndexed { i, winner ->
                winner.won += amount / winners.size + if (i < amount % winners.size) 1 else 0
            }
            Pot(amount, eligible.map { it.id }, winners.map { it.id })
        }
        players.forEach { it.stack += it.won }
        finished = true
    }

    /** Splits the bets into a main pot and side pots, merging those with the same contenders. */
    private fun buildPots(): List<Pair<Int, List<HandPlayer>>> {
        val result = mutableListOf<Pair<Int, List<HandPlayer>>>()
        val remaining = players.filter { !it.folded }
        var floor = 0
        for (level in remaining.map { it.totalBet }.distinct().sorted()) {
            val isTop = level == remaining.maxOf { it.totalBet }
            // Folded players may have put in more than anyone left; that goes into the last pot.
            val ceiling = if (isTop) Int.MAX_VALUE else level
            val amount = players.sumOf { (minOf(it.totalBet, ceiling) - floor).coerceAtLeast(0) }
            val eligible = remaining.filter { it.totalBet >= level }
            val previous = result.lastOrNull()
            if (previous != null && previous.second == eligible) {
                result[result.lastIndex] = previous.first + amount to eligible
            } else if (amount > 0) {
                result += amount to eligible
            }
            floor = level
        }
        return result
    }
}
