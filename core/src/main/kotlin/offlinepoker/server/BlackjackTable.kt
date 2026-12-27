package offlinepoker.server

import offlinepoker.engine.BlackjackAction
import offlinepoker.engine.BlackjackHand
import offlinepoker.engine.BlackjackRound
import offlinepoker.engine.BlackjackStrategy
import offlinepoker.engine.Card

class BlackjackTable(casino: TableContext, private val newShoe: () -> List<Card>) : BettingTable<Int>(casino) {
    private var round: BlackjackRound? = null
    private var nextStepAt = 0L

    init {
        openBetting()
    }

    override fun parse(params: Params): Int {
        val amount = params("amount")?.toIntOrNull() ?: 0
        if (amount < unit) throw GameException("INVALID_BET")
        return amount
    }

    override fun total(bet: Int) = bet

    override fun botBet(bot: Member) = (unit * (1 + casino.random.nextInt(5))).coerceAtMost(maxOf(unit, bot.stack / 5))

    override fun startRound(bets: List<Pair<Member, Int>>) {
        // A freshly shuffled shoe for each round.
        round = BlackjackRound(bets.map { (member, bet) -> BlackjackRound.Bet(member.id, bet, member.stack) }, newShoe())
        planNextStep(DEAL_DELAY_MS)
    }

    override fun next() {
        round = null
        super.next()
    }

    override fun act(member: Member, params: Params) {
        val insure = when (params("type")) {
            "INSURE" -> true
            "NO_INSURANCE" -> false
            else -> null
        }
        if (insure != null) {
            answerInsurance(listOf(member.id)) { insure }
            return
        }
        val action = BlackjackAction.entries.firstOrNull { it.name == params("type") } ?: throw GameException("ILLEGAL_MOVE")
        play(member.id, action)
    }

    override fun skipTurn() {
        val insuring = round?.insuring.orEmpty()
        if (insuring.isNotEmpty()) answerInsurance(insuring.toList()) { false }
        else play(round?.actor?.id ?: throw GameException("WRONG_PHASE"), BlackjackAction.STAND)
    }

    private fun answerInsurance(playerIds: List<String>, accept: () -> Boolean) {
        val round = round
        if (phase != Phase.PLAYING || round == null) throw GameException("WRONG_PHASE")
        legally { playerIds.forEach { round.answerInsurance(it, accept()) } }
        // Everyone answers at the same time: one answer must not outdate the others.
        if (round.insuring.isEmpty()) {
            planNextStep(STEP_DELAY_MS)
            casino.newTurn()
        }
        casino.changed()
    }

    override fun leave(member: Member) {
        if (phase == Phase.PLAYING) {
            round?.standAll(member.id)
            planNextStep(STEP_DELAY_MS)
            casino.newTurn()
        }
        super.leave(member)
    }

    override fun tickRound(): Thought? {
        val round = round ?: return null
        val actor = round.actor
        if (casino.now() < nextStepAt) return null
        if (round.insuring.isNotEmpty()) {
            // Those who are away are not waited for.
            val (bots, others) = casino.members.filter { it.id in round.insuring }.partition { it.isBot }
            val away = others.filter { !it.shownConnected }
            if (bots.isNotEmpty()) {
                answerInsurance(bots.map { it.id }) { BlackjackStrategy.insures(casino.settings.botLevel, casino.random) }
            } else if (away.isNotEmpty()) answerInsurance(away.map { it.id }) { false }
        } else if (actor == null) {
            round.advanceDealer()
            if (round.finished) settle(round.players.associate { it.id to it.net.toLong() })
            else {
                planNextStep(STEP_DELAY_MS)
                casino.changed()
            }
        } else if (casino.members.any { it.id == actor.id && it.isBot }) {
            play(actor.id, BlackjackStrategy.choose(round, casino.settings.botLevel, casino.random))
        }
        return null
    }

    private fun play(playerId: String, action: BlackjackAction) {
        val round = round
        if (phase != Phase.PLAYING || round == null) throw GameException("WRONG_PHASE")
        legally { round.act(playerId, action) }
        planNextStep(STEP_DELAY_MS)
        casino.newTurn()
        casino.changed()
    }

    private fun planNextStep(delay: Long) {
        nextStepAt = casino.now() + delay
    }

    override fun describe(viewer: Member?): Map<String, Any?> {
        val round = round
        val visible = round?.dealer?.take(if (round.dealerRevealed) round.dealer.size else 1).orEmpty()
        return super.describe(viewer) + mapOf(
            "actor" to round?.actor?.id,
            "handIndex" to (round?.handIndex ?: 0),
            "dealer" to visible.map { it.toString() },
            "dealerTotal" to BlackjackHand.total(visible),
            "dealerRevealed" to (round?.dealerRevealed ?: false),
            "dealerBlackjack" to BlackjackHand.isBlackjack(visible),
            "insuring" to round?.insuring.orEmpty().toList(),
            // The price of the insurance offered to this player, if any.
            "insuranceOffer" to round?.players?.firstOrNull { it.id == viewer?.id && it.id in round.insuring }
                ?.let(round::insuranceCost),
            "actions" to round?.takeIf { viewer != null && it.actor?.id == viewer.id }?.legalActions(),
        )
    }

    override fun describe(member: Member, viewer: Member?): Map<String, Any?> {
        val common = super.describe(member, viewer)
        val seat = round?.players?.firstOrNull { it.id == member.id } ?: return common + mapOf("hands" to emptyList<Any>())
        return common + mapOf(
            // Doubling and splitting add to the initial bet.
            "wager" to seat.totalBet,
            "stack" to if (phase == Phase.RESULT) member.stack else seat.chipsLeft,
            "net" to if (phase == Phase.RESULT) seat.net else null,
            "insurance" to seat.insurance,
            "insuranceNet" to seat.insuranceNet,
            "hands" to seat.hands.map { hand ->
                mapOf(
                    "cards" to hand.cards.map { it.toString() },
                    "total" to hand.total,
                    "soft" to (hand.soft && hand.total < 21),
                    "blackjack" to hand.isBlackjack,
                    "bet" to hand.bet,
                    "result" to hand.result,
                )
            },
        )
    }

    companion object {
        const val DEAL_DELAY_MS = 1200L
        const val STEP_DELAY_MS = 900L
    }
}
