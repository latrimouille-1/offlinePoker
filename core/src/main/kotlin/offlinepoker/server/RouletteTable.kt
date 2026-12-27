package offlinepoker.server

import offlinepoker.engine.Roulette

class RouletteTable(casino: TableContext, private val spin: () -> Int) : BettingTable<Map<String, Int>>(casino) {
    private var number: Int? = null
    private var spinNumber = 0
    private var spinEndsAt = 0L
    private var placed: Map<String, Map<String, Int>> = emptyMap()
    private var nets: Map<String, Long> = emptyMap()
    private val history = mutableListOf<Int>()

    init {
        openBetting()
    }

    /** Reads bets written as "red:20,n17:10". */
    override fun parse(params: Params): Map<String, Int> {
        val bets = params("bets").orEmpty().split(',').associate {
            val (spot, amount) = (it.split(':') + "").take(2)
            spot to (amount.toIntOrNull() ?: 0)
        }
        if (bets.any { (spot, amount) -> spot !in Roulette.spots || amount !in unit..Casino.MAX_STACK }) {
            throw GameException("INVALID_BET")
        }
        if (bets.values.sumOf { it.toLong() } > Casino.MAX_STACK) throw GameException("NOT_ENOUGH_CHIPS")
        return bets
    }

    override fun total(bet: Map<String, Int>) = bet.values.sum()

    override fun botBet(bot: Member) = Roulette.randomBets(unit, bot.stack, casino.random)

    override fun startRound(bets: List<Pair<Member, Map<String, Int>>>) {
        // Known from the start, so that the wheel can stop on it, but nobody can bet any more.
        val result = spin()
        number = result
        spinNumber++
        spinEndsAt = casino.now() + SPIN_MS
        placed = bets.associate { (member, bet) -> member.id to bet }
        nets = placed.mapValues { (_, bet) -> Roulette.net(bet, result) }
    }

    override fun tickRound(): Thought? {
        if (casino.now() >= spinEndsAt) {
            history.add(0, number!!)
            if (history.size > 12) history.removeAt(12)
            settle(nets)
        }
        return null
    }

    override fun next() {
        super.next()
        placed = emptyMap()
        number = null
        casino.changed()
    }

    override fun act(member: Member, params: Params) = throw GameException("WRONG_PHASE")

    override fun skipTurn() = throw GameException("WRONG_PHASE")

    override fun describe(viewer: Member?) = super.describe(viewer) + mapOf(
        "number" to number,
        "spin" to spinNumber,
        "history" to history.toList(),
        "bets" to viewer?.let { placed[it.id] },
    )

    override fun describe(member: Member, viewer: Member?) = super.describe(member, viewer) + mapOf(
        "net" to if (phase == Phase.RESULT) nets[member.id].takeIf { member.id in placed } else null,
    )

    companion object {
        const val SPIN_MS = 6000L
    }
}
