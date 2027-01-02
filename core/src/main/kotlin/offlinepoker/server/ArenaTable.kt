package offlinepoker.server

/** A game played at the same time by everyone, in quick rounds. The wins are counted from one round to the next. */
abstract class ArenaTable(casino: TableContext, maximumSeats: Int) : SeatedTable(casino, 2, maximumSeats) {
    enum class Phase { READY, PLAYING, RESULT }

    protected var phase = Phase.RESULT
    private val wins = mutableMapOf<String, Int>()
    protected var startsAt = 0L
    private var frames = 1L

    /** The seats from the best to the worst. */
    private var ranking = emptyList<Int>()
    private var winner = -1

    final override val over get() = phase == Phase.RESULT
    final override val outcome get() = if (over) Outcome(seated, setOf(winner) - -1) else null
    final override val frameNumber get() = frames

    protected fun frameChanged() {
        frames++
    }

    /** Leaves everyone the time to look at their phone. */
    protected fun countDown() {
        phase = Phase.PLAYING
        ranking = emptyList()
        winner = -1
        startsAt = casino.now() + COUNTDOWN_MS
        frameChanged()
        moved()
    }

    /** Milliseconds since the start, or negative during the countdown. */
    protected val elapsed get() = casino.now() - startsAt

    /** Ends the round. [deaths] are in order, and those who are not in it have won. */
    protected fun finishAfter(deaths: List<List<Int>>) {
        val order = seats.indices.filter { seat -> deaths.none { seat in it } } + deaths.asReversed().flatten()
        // Nobody wins if the last ones died together.
        finish(order, if (deaths.sumOf { it.size } == seats.size && deaths.last().size > 1) -1 else order[0])
    }

    protected fun finish(order: List<Int>, best: Int = order[0]) {
        ranking = order
        winner = best
        if (best >= 0) wins.merge(seats[best], 1, Int::plus)
        phase = Phase.RESULT
        frameChanged()
        moved()
    }

    protected abstract fun play(seat: Int, params: Params)

    override fun act(member: Member, params: Params): Unit = throw GameException("WRONG_PHASE")

    final override fun input(member: Member, params: Params) {
        val seat = seatOf(member)
        if (phase != Phase.PLAYING || seat < 0) throw GameException("WRONG_PHASE")
        play(seat, params)
    }

    override fun step() {
        if (phase == Phase.PLAYING && casino.now() >= startsAt) run()
    }

    /** Moves the game forward by [STEP_MS] milliseconds. */
    protected abstract fun run()

    /** What the phones have to draw. */
    protected abstract fun picture(viewer: Member?): Map<String, Any?>

    final override fun frame(viewer: Member?, since: Long) = picture(viewer) + ("round" to round)

    override fun tick(): Thought? = null
    override fun skipTurn(): Unit = throw GameException("WRONG_PHASE")

    override fun describe(viewer: Member?): Map<String, Any?> = mapOf(
        "phase" to phase,
        "round" to round,
        "seats" to seats,
        "wins" to seats.map { wins[it] ?: 0 },
        "ranking" to ranking,
        "winner" to seats.getOrNull(winner),
        "startsIn" to (startsAt - casino.now()).coerceAtLeast(0),
    )

    companion object {
        const val COUNTDOWN_MS = 3500L
    }
}
