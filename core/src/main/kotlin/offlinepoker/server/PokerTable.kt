package offlinepoker.server

import offlinepoker.engine.ActionType
import offlinepoker.engine.Card
import offlinepoker.engine.Hand
import offlinepoker.engine.HandEvaluator
import offlinepoker.engine.TurnView

class PokerTable(casino: TableContext, private val newDeck: () -> List<Card>) : Table(casino) {
    private enum class Phase { PLAYING, HAND_OVER, GAME_OVER }

    override val minimumStack = 1
    private var phase = Phase.HAND_OVER
    private lateinit var hand: Hand
    private var handNumber = 0
    private var dealerSeat = casino.random.nextInt(casino.members.size)
    private var nextRunoutAt = 0L
    private var botActsAt = 0L

    init {
        next()
    }

    override fun next() {
        if (phase != Phase.HAND_OVER) throw GameException("WRONG_PHASE")
        refillBots()
        val members = casino.members
        val seated = members.filter { it.stack > 0 }
        if (seated.size < 2) throw GameException("NOT_ENOUGH_PLAYERS")
        do dealerSeat = (dealerSeat + 1) % members.size while (members[dealerSeat].stack == 0)
        handNumber++
        val smallBlind = smallBlind()
        hand = Hand(
            seats = seated.map { it.id to it.stack },
            dealerIndex = seated.indexOf(members[dealerSeat]),
            smallBlind = smallBlind,
            bigBlind = smallBlind * 2,
            deck = newDeck(),
        )
        phase = Phase.PLAYING
        afterMove()
    }

    override fun act(member: Member, params: Params) {
        val type = ActionType.entries.firstOrNull { it.name == params("type") } ?: throw GameException("ILLEGAL_MOVE")
        play(member.id, type, params("raiseTo")?.toIntOrNull() ?: 0)
    }

    override fun skipTurn() {
        val actor = hand.actor ?: throw GameException("WRONG_PHASE")
        play(actor.id, if (hand.legalActions()!!.canCheck) ActionType.CHECK else ActionType.FOLD, 0)
    }

    override fun leave(member: Member) {
        if (phase == Phase.PLAYING && hand.players.any { it.id == member.id }) {
            // The seat stays until the end of the hand, because its bets are still in the pot.
            member.removed = true
            hand.forceFold(member.id)
            afterMove()
        } else {
            removeSeat(member)
            casino.changed()
        }
    }

    override fun tick(): Thought? {
        if (phase != Phase.PLAYING) return null
        if (hand.awaitingRunout) {
            if (casino.now() >= nextRunoutAt) {
                hand.advanceRunout()
                afterMove()
            }
            return null
        }
        val actor = hand.actor ?: return null
        val bot = member(actor.id)?.bot ?: return null
        if (casino.now() < botActsAt) return null
        // Thinking takes a moment on a phone.
        val view = TurnView.of(hand)
        val level = casino.settings.botLevel
        return {
            val move = bot.decide(view, level)
            val apply = { play(actor.id, move.type, move.raiseTo) }
            apply
        }
    }

    private fun play(playerId: String, type: ActionType, raiseTo: Int) {
        if (phase != Phase.PLAYING) throw GameException("WRONG_PHASE")
        legally { hand.act(playerId, type, raiseTo) }
        afterMove()
    }

    private fun afterMove() {
        casino.newTurn()
        if (hand.actor?.let { member(it.id)!!.isBot } == true) {
            // Bots take their time while people are playing, and finish quickly once they have folded.
            val watched = hand.players.any { !it.folded && !member(it.id)!!.isBot }
            botActsAt = casino.now() + botDelay(watched)
        }
        if (hand.awaitingRunout) nextRunoutAt = casino.now() + RUNOUT_DELAY_MS
        if (hand.finished) {
            for (player in hand.players) member(player.id)!!.stack = player.stack
            casino.members.filter { it.removed }.forEach(::removeSeat)
            val survivors = casino.members.filter { it.stack > 0 }
            val gameEnded = !casino.settings.rebuysAllowed && (survivors.size < 2 || survivors.all { it.isBot })
            phase = if (gameEnded) Phase.GAME_OVER else Phase.HAND_OVER
        }
        casino.changed()
    }

    private fun removeSeat(member: Member) {
        if (casino.members.indexOf(member) <= dealerSeat) dealerSeat--
        casino.removeSeat(member)
    }

    private fun member(id: String) = casino.members.firstOrNull { it.id == id }

    private fun smallBlind(): Int {
        val settings = casino.settings
        if (settings.doubleBlindsEvery == 0) return settings.smallBlind
        val doublings = ((handNumber - 1) / settings.doubleBlindsEvery).coerceAtMost(10)
        return settings.smallBlind shl doublings
    }

    override fun describe(viewer: Member?) = mapOf(
        "phase" to phase,
        "handNumber" to handNumber,
        "smallBlind" to hand.smallBlind,
        "bigBlind" to hand.bigBlind,
        "board" to hand.board.map { it.toString() },
        "pot" to hand.potTotal,
        "currentBet" to hand.currentBet,
        "actor" to hand.actor?.id,
        "canContinue" to (phase == Phase.HAND_OVER && enoughPlayers(casino)),
        "runout" to hand.awaitingRunout,
        "revealed" to hand.cardsRevealed,
        "actions" to hand.takeIf { viewer != null && it.actor?.id == viewer.id }?.legalActions()?.let {
            mapOf(
                "canCheck" to it.canCheck,
                "callAmount" to it.callAmount,
                "canRaise" to it.canRaise,
                "minRaiseTo" to it.minRaiseTo,
                "maxRaiseTo" to it.maxRaiseTo,
            )
        },
    )

    override fun describe(member: Member, viewer: Member?): Map<String, Any?> {
        val seat = hand.players.firstOrNull { it.id == member.id }
            ?: return mapOf(
                "inHand" to false, "dealer" to false, "bet" to 0, "folded" to false, "allIn" to false,
                "lastAction" to null, "won" to 0, "cards" to null, "value" to null,
            )
        // Never send a player cards that they are not allowed to see.
        val visible = member === viewer || (hand.cardsRevealed && !seat.folded)
        return mapOf(
            "stack" to if (phase == Phase.PLAYING) seat.stack else member.stack,
            "inHand" to true,
            "dealer" to (hand.players[hand.dealerIndex] === seat),
            "bet" to seat.bet,
            "folded" to seat.folded,
            "allIn" to seat.allIn,
            "lastAction" to seat.lastAction,
            "won" to seat.won,
            "cards" to if (visible) seat.holeCards.map { it.toString() } else null,
            "value" to if (visible) {
                HandEvaluator.evaluate(seat.holeCards + hand.board).let { mapOf("category" to it.category, "ranks" to it.ranks) }
            } else null,
        )
    }

    companion object {
        const val RUNOUT_DELAY_MS = 1800L

        /** Bots without chips count if rebuys are allowed, because they get new ones when the next hand starts. */
        fun enoughPlayers(casino: TableContext) =
            casino.members.count { it.stack > 0 || (it.isBot && casino.settings.rebuysAllowed) } >= 2
    }
}
