package offlinepoker.server

/** A game between two players chosen by the host, while the others watch. Chips are not used. */
abstract class PairTable(casino: TableContext, first: String?, second: String?) : Table(casino) {
    override val minimumStack = 0
    protected var firstId: String
        private set
    protected var secondId: String
        private set
    protected var continuesAt = 0L
    protected abstract val over: Boolean

    /** Who has won, or null after a draw. */
    protected abstract val winnerId: String?
    private var players = emptyList<Member>()

    final override val outcome: Outcome?
        get() = if (over) Outcome(players, players.indices.filter { players[it].id == winnerId }.toSet()) else null

    init {
        // A seat without a player is for a bot.
        val chosen = mutableSetOf<String>()
        fun person(id: String?): String? {
            if (id == null || id == BOT) return null
            if (casino.members.none { it.id == id && !it.removed }) throw GameException("UNKNOWN_PLAYER")
            if (!chosen.add(id)) throw GameException("SAME_PLAYER")
            return id
        }
        fun bot(): String {
            fun free() = casino.members.firstOrNull { it.isBot && it.id !in chosen }
            if (free() == null && !casino.addBot()) throw GameException("TABLE_FULL")
            return free()!!.id.also(chosen::add)
        }
        val one = person(first)
        val two = person(second)
        firstId = one ?: bot()
        secondId = two ?: bot()
        players = casino.members.filter { it.id == firstId || it.id == secondId }
    }

    protected fun other(id: String) = if (id == firstId) secondId else firstId
    protected fun plays(id: String?) = id == firstId || id == secondId
    protected fun member(id: String) = casino.members.firstOrNull { it.id == id }
    protected val canContinue get() = over && member(firstId) != null && member(secondId) != null

    protected abstract fun begin()

    /** The one at [id] gives up, or leaves. */
    protected abstract fun forfeit(id: String)

    /** The same players again, and the other one starts. */
    override fun next() {
        if (!canContinue) throw GameException("WRONG_PHASE")
        firstId = secondId.also { secondId = firstId }
        begin()
        moved()
    }

    override fun leave(member: Member) {
        if (plays(member.id)) {
            if (!over) forfeit(member.id)
            casino.newTurn()
        }
        casino.removeSeat(member)
        casino.changed()
    }

    protected fun moved() {
        casino.newTurn()
        continuesAt = casino.now() + 300 + botDelay()
        casino.changed()
    }

    protected fun describePair() =
        mapOf("first" to firstId, "second" to secondId, "canContinue" to canContinue, "phase" to if (over) "RESULT" else "PLAYING")

    override fun describe(member: Member, viewer: Member?) = emptyMap<String, Any?>()

    companion object {
        const val BOT = "BOT"
    }
}
