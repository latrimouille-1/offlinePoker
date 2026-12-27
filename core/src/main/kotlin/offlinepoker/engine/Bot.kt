package offlinepoker.engine

import java.util.Random

enum class BotLevel(
    /** Spread of the errors made when judging a hand. */
    internal val misjudgement: Double,
    /** Extra winning chance required to call. Negative for a player who calls too much. */
    internal val caution: Double,
    internal val bluffing: Double,
    /** How often a good hand is bet rather than just checked or called. */
    internal val assertiveness: Double,
) {
    EASY(0.20, -0.14, 0.02, 0.35),
    NORMAL(0.10, -0.03, 0.05, 0.75),
    HARD(0.01, -0.01, 0.15, 1.0),
}

data class Move(val type: ActionType, val raiseTo: Int = 0)

/** What a player may know when it is their turn: never the other players' cards, nor the deck. */
class TurnView(
    val holeCards: List<Card>,
    val board: List<Card>,
    val pot: Int,
    val currentBet: Int,
    val smallBlind: Int,
    val stack: Int,
    val legal: LegalActions,
    /** For each opponent still in the hand, how strong their bets look: 1 for any cards, up to 4. */
    val opponentStrengths: List<Int>,
) {
    companion object {
        fun of(hand: Hand): TurnView {
            val player = hand.actor!!
            return TurnView(
                holeCards = player.holeCards,
                board = hand.board.toList(),
                pot = hand.potTotal,
                currentBet = hand.currentBet,
                smallBlind = hand.smallBlind,
                stack = player.stack,
                legal = hand.legalActions()!!,
                opponentStrengths = hand.players.filter { it !== player && !it.folded }.map { opponent ->
                    val aggressive = opponent.lastAction in listOf("BET", "RAISE", "ALL_IN")
                    val bigBet = opponent.bet > (hand.potTotal - opponent.bet)
                    val committed = opponent.totalBet > hand.bigBlind
                    1 + (if (committed) 1 else 0) + (if (aggressive) 1 else 0) + (if (aggressive && bigBet) 1 else 0)
                },
            )
        }
    }
}

/**
 * A computer player. It estimates its chances of winning by playing out the hand many times with
 * random cards, then compares them with the price to pay. [aggression] (0 to 1) is its character.
 */
class Bot(private val aggression: Double, private val random: Random = Random()) {

    fun decide(view: TurnView, level: BotLevel): Move {
        val legal = view.legal
        val opponents = view.opponentStrengths.size
        val chances = (winningChances(view) + random.nextGaussian() * level.misjudgement).coerceIn(0.0, 1.0)

        // An average hand wins one time in [opponents] + 1. The edge is 0 there, and 1 for a sure win.
        val average = 1.0 / (opponents + 1)
        val edge = (chances - average) / (1 - average)

        if (legal.canCheck) {
            val valueBet = edge > 0.35 - 0.15 * aggression && random.nextDouble() < level.assertiveness * (0.7 + 0.3 * aggression)
            val bluff = opponents <= 2 && random.nextDouble() < level.bluffing * (0.5 + aggression)
            if (legal.canRaise && (valueBet || bluff)) return raise(view, edge)
            return Move(ActionType.CHECK)
        }

        val price = legal.callAmount.toDouble() / (view.pot + legal.callAmount)
        val valueRaise = edge > 0.5 - 0.15 * aggression && random.nextDouble() < level.assertiveness * (0.6 + 0.4 * aggression)
        if (legal.canRaise && valueRaise) return raise(view, edge)
        return Move(if (chances > price + level.caution) ActionType.CALL else ActionType.FOLD)
    }

    private fun raise(view: TurnView, edge: Double): Move {
        val legal = view.legal
        val share = 0.5 + 0.5 * random.nextDouble()
        val target = view.currentBet + ((view.pot + legal.callAmount) * share).toInt()
        val rounded = target / view.smallBlind * view.smallBlind
        val raiseTo = rounded.coerceIn(legal.minRaiseTo, legal.maxRaiseTo)
        // Risking most of one's chips takes a very good hand.
        val committing = raiseTo >= legal.maxRaiseTo * 0.6
        if (!committing) return Move(ActionType.RAISE, raiseTo)
        if (edge > 0.6) return Move(ActionType.RAISE, legal.maxRaiseTo)
        return Move(if (legal.canCheck) ActionType.CHECK else ActionType.CALL)
    }

    /** Average share of the pot won at showdown, from 0 to 1. */
    internal fun winningChances(view: TurnView, rounds: Int = 1200 / (view.opponentStrengths.size + 2)): Double {
        val known = (view.holeCards + view.board).toSet()
        val deck = Card.fullDeck().filter { it !in known }.toTypedArray()
        var total = 0.0
        repeat(rounds) {
            var dealt = 0
            fun draw(): Card {
                // Partial Fisher-Yates shuffle: only the cards that are needed.
                val index = dealt + random.nextInt(deck.size - dealt)
                val card = deck[index]
                deck[index] = deck[dealt]
                deck[dealt++] = card
                return card
            }

            // Opponents who bet are given the best of several hands, as they rarely bet with nothing.
            val opponentHands = view.opponentStrengths.map { strength ->
                val candidates = List(if (dealt + 2 * strength < deck.size - 20) strength else 1) { listOf(draw(), draw()) }
                if (candidates.size == 1) candidates[0]
                else candidates.maxBy { HandEvaluator.score(it, view.board) }
            }
            val board = view.board + List(5 - view.board.size) { draw() }
            val mine = HandEvaluator.score(view.holeCards, board)
            var ties = 1
            val beaten = opponentHands.any { hand ->
                val comparison = HandEvaluator.score(hand, board).compareTo(mine)
                if (comparison == 0) ties++
                comparison > 0
            }
            if (!beaten) total += 1.0 / ties
        }
        return total / rounds
    }
}
