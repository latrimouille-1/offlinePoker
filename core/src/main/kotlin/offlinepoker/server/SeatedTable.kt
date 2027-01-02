package offlinepoker.server

/**
 * A game with its own scores for a number of seats, where chips are not used. People sit first, each in turn if
 * there are too many of them, and bots take what is left. A bot also replaces those who leave.
 */
abstract class SeatedTable(
    casino: TableContext,
    private val minimumSeats: Int,
    private val maximumSeats: Int,
    /** False when only people can play. */
    private val withBots: Boolean = true,
) : Table(casino) {
    override val minimumStack = 0
    protected var seats = emptyList<String>()
        private set

    /** Those in [seats], who stay in this list even if they leave. */
    protected var seated = emptyList<Member>()
        private set
    protected var continuesAt = 0L
    protected var round = 0
        private set
    private val gamesPlayed = mutableMapOf<String, Int>()

    /** Whether the game is over, so that another one can start. */
    protected abstract val over: Boolean

    /** Starts a game for the people in [seats]. */
    protected abstract fun begin()

    /** To be called at the end of the constructor. */
    protected fun start() {
        casino.members.filter { it.removed }.forEach(casino::removeSeat)
        if (withBots) while (casino.members.size < minimumSeats) casino.addBot()
        val present = casino.members.filter { withBots || !it.isBot }
        if (present.size < minimumSeats) throw GameException("NOT_ENOUGH_PEOPLE")
        val chosen = present.sortedWith(compareBy({ it.isBot }, { gamesPlayed[it.id] ?: 0 })).take(maximumSeats)
        chosen.forEach { gamesPlayed.merge(it.id, 1, Int::plus) }
        seated = casino.members.filter { it in chosen }
        seats = seated.map { it.id }
        round++
        begin()
    }

    override fun next() {
        if (!over) throw GameException("WRONG_PHASE")
        start()
    }

    override fun leave(member: Member) {
        if (!over && member.id in seats) {
            member.removed = true
            left(seats.indexOf(member.id))
            casino.newTurn()
        } else casino.removeSeat(member)
        casino.changed()
    }

    /** Called when the one at [seat] has just left the game for good. */
    protected open fun left(seat: Int) = Unit

    protected fun seatOf(member: Member?) = seats.indexOf(member?.id)
    protected fun member(seat: Int) = casino.members.firstOrNull { it.id == seats[seat] }
    protected fun playsAlone(seat: Int) = member(seat).let { it == null || it.isBot || it.removed }
    protected val watched get() = seats.indices.any { !playsAlone(it) }

    protected fun illegal(): Nothing = throw GameException("ILLEGAL_MOVE")

    /** Publishes a change, after which bots wait for [delay] milliseconds more than usual. */
    protected fun moved(delay: Long = 400) {
        casino.newTurn()
        continuesAt = casino.now() + if (watched) delay + botDelay() else 150
        casino.changed()
    }

    override fun describe(member: Member, viewer: Member?) = emptyMap<String, Any?>()
}
