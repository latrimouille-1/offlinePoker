package offlinepoker.server

/**
 * A game against the house, where everyone bets at the same time.
 *
 * The round starts once everybody present has bet or passed. Bets stay in the players' stacks until
 * the round is settled.
 */
abstract class BettingTable<B : Any>(casino: TableContext) : Table(casino) {
    protected enum class Phase { BETTING, PLAYING, RESULT }

    protected var phase = Phase.BETTING
        private set
    private var botsBetAt = 0L

    /** Bets by member id. A null bet means that the member passes. */
    private val bets = mutableMapOf<String, B?>()

    protected val unit get() = casino.settings.smallBlind
    override val minimumStack get() = unit

    /** Reads a bet from a request, or throws. */
    protected abstract fun parse(params: Params): B
    protected abstract fun total(bet: B): Int
    protected abstract fun botBet(bot: Member): B
    protected abstract fun startRound(bets: List<Pair<Member, B>>)

    /** Called while the round is being played. */
    protected abstract fun tickRound(): Thought?

    protected fun openBetting() {
        refillBots()
        bets.clear()
        phase = Phase.BETTING
        botsBetAt = casino.now() + botDelay()
        casino.newTurn()
        casino.changed()
    }

    override fun bet(member: Member, params: Params) {
        if (phase != Phase.BETTING) throw GameException("WRONG_PHASE")
        when (params("choice")) {
            "CHANGE" -> bets.remove(member.id)
            "PASS" -> bets[member.id] = null
            else -> {
                val bet = parse(params)
                if (total(bet) > member.stack) throw GameException("NOT_ENOUGH_CHIPS")
                bets[member.id] = bet
            }
        }
        casino.changed()
        startIfReady()
    }

    override fun launch() {
        if (phase != Phase.BETTING || bets.values.all { it == null }) throw GameException("WRONG_PHASE")
        start()
    }

    override fun next() {
        if (phase != Phase.RESULT) throw GameException("WRONG_PHASE")
        openBetting()
    }

    override fun tick(): Thought? {
        if (phase == Phase.PLAYING) return tickRound()
        if (phase == Phase.BETTING) {
            val bots = casino.members.filter { it.isBot && it.stack > 0 && it.id !in bets }
            if (bots.isNotEmpty() && casino.now() >= botsBetAt) {
                bots.forEach { bets[it.id] = if (it.stack >= unit) botBet(it) else null }
                casino.changed()
            }
            // Someone we were waiting for may also have just disconnected.
            startIfReady()
        }
        return null
    }

    override fun leave(member: Member) {
        bets.remove(member.id)
        casino.removeSeat(member)
        casino.changed()
    }

    /** Pays the winners, by member id. Those who left meanwhile are ignored. */
    protected fun settle(nets: Map<String, Long>) {
        for (member in casino.members) nets[member.id]?.let(member::receive)
        phase = Phase.RESULT
        casino.newTurn()
        casino.changed()
    }

    protected fun playing(member: Member) = phase != Phase.BETTING && bets[member.id] != null

    private fun waitingFor() = casino.members.filter {
        // Bots are waited for too, but someone who cannot afford the smallest bet is not.
        it.shownConnected && it.stack >= unit && it.id !in bets
    }

    private fun startIfReady() {
        // Without anyone's bet there is nothing to play: those who passed can still change their minds.
        if (waitingFor().isEmpty() && bets.values.any { it != null }) start()
    }

    private fun start() {
        phase = Phase.PLAYING
        startRound(casino.members.mapNotNull { member -> bets[member.id]?.let { member to it } })
        casino.newTurn()
        casino.changed()
    }

    override fun describe(viewer: Member?): Map<String, Any?> = mapOf(
        "phase" to phase,
        "unit" to unit,
        "waiting" to if (phase == Phase.BETTING) waitingFor().map { it.id } else emptyList<String>(),
        "canLaunch" to (phase == Phase.BETTING && bets.values.any { it != null }),
    )

    override fun describe(member: Member, viewer: Member?): Map<String, Any?> {
        val wager = bets[member.id]?.let(::total) ?: 0
        return mapOf(
            "decided" to (member.id in bets),
            "wager" to wager,
            "stack" to if (phase == Phase.RESULT) member.stack else member.stack - wager,
        )
    }
}
