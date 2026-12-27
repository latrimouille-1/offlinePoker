package offlinepoker.server

/** A game where players put chips on the spots of a board, before a draw that needs no decision. */
abstract class SpotTable(casino: TableContext) : BettingTable<Map<String, Int>>(casino) {
    protected abstract val spots: Collection<String>

    /** Common bets, which bots choose half of the time. */
    protected abstract val simpleSpots: List<String>

    /** How long the draw is shown before the bets are paid. */
    protected abstract val durationMs: Long

    /** How often the draw reveals something new, if it does so in steps. */
    protected open val stepMs = Long.MAX_VALUE

    protected abstract fun draw()

    /** Chips won or lost by these bets. */
    protected abstract fun net(bets: Map<String, Int>): Long

    /** A summary of the draw, for the list of past ones. */
    protected abstract fun summary(): Any
    protected abstract fun describeDraw(): Map<String, Any?>

    private var startedAt = 0L
    private var shownSteps = 0L
    private var placed: Map<String, Map<String, Int>> = emptyMap()
    private var nets: Map<String, Long> = emptyMap()
    private val history = mutableListOf<Any>()

    protected val elapsedMs get() = casino.now() - startedAt
    protected val drawing get() = phase == Phase.PLAYING
    protected val drawn get() = phase == Phase.RESULT

    /** Reads bets written as "red:20,n17:10". */
    override fun parse(params: Params): Map<String, Int> {
        val bets = params("bets").orEmpty().split(',').associate {
            val (spot, amount) = (it.split(':') + "").take(2)
            spot to (amount.toIntOrNull() ?: 0)
        }
        if (bets.any { (spot, amount) -> spot !in spots || amount !in unit..Casino.MAX_STACK }) {
            throw GameException("INVALID_BET")
        }
        if (bets.values.sumOf { it.toLong() } > Casino.MAX_STACK) throw GameException("NOT_ENOUGH_CHIPS")
        return bets
    }

    override fun total(bet: Map<String, Int>) = bet.values.sum()

    override fun botBet(bot: Member): Map<String, Int> {
        val random = casino.random
        val bets = mutableMapOf<String, Int>()
        repeat(minOf(bot.stack / unit, 1 + random.nextInt(4))) {
            val choices = if (random.nextBoolean()) simpleSpots else spots.toList()
            val spot = choices[random.nextInt(choices.size)]
            bets[spot] = (bets[spot] ?: 0) + unit
        }
        return bets
    }

    override fun startRound(bets: List<Pair<Member, Map<String, Int>>>) {
        draw()
        startedAt = casino.now()
        shownSteps = 0
        placed = bets.associate { (member, bet) -> member.id to bet }
        nets = placed.mapValues { (_, bet) -> net(bet) }
    }

    override fun tickRound(): Thought? {
        if (elapsedMs >= durationMs) {
            history.add(0, summary())
            if (history.size > 12) history.removeAt(12)
            settle(nets)
        } else if (elapsedMs / stepMs != shownSteps) {
            shownSteps = elapsedMs / stepMs
            casino.changed()
        }
        return null
    }

    override fun next() {
        super.next()
        placed = emptyMap()
        casino.changed()
    }

    override fun act(member: Member, params: Params) = throw GameException("WRONG_PHASE")

    override fun skipTurn() = throw GameException("WRONG_PHASE")

    override fun describe(viewer: Member?) = super.describe(viewer) + mapOf(
        // Tells one draw from another.
        "round" to startedAt,
        "history" to history.toList(),
        "bets" to viewer?.let { placed[it.id] },
    ) + describeDraw()

    override fun describe(member: Member, viewer: Member?) = super.describe(member, viewer) + mapOf(
        "net" to if (drawn) nets[member.id] else null,
    )
}
