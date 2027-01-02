package offlinepoker.server

/** How a game ended. Nobody in [winners] means a draw. */
class Outcome(val players: List<Member>, val winners: Set<Int>, val scores: List<Int>? = null) {
    companion object {
        /** The highest score wins. */
        fun best(players: List<Member>, scores: List<Int>) = Outcome(players, scores.indices.filter { scores[it] == scores.max() }.toSet(), scores)
    }
}

/** What has been played since the casino opened, the last game first. */
class SessionLog(private val clock: () -> Long) {
    private class Line(val member: Member, val won: Boolean, val score: Int?)
    private class Entry(val game: GameType, val at: Long, val kind: String, val lines: List<Line>)

    private val entries = ArrayDeque<Entry>()
    val isBlank get() = entries.isEmpty()

    fun add(game: GameType, outcome: Outcome) =
        add(game, if (outcome.scores == null) "GAME" else "SCORES", outcome.players.mapIndexed { i, member -> Line(member, i in outcome.winners, outcome.scores?.get(i)) })

    /** What each one has won or lost, in chips or in points, during a visit to a table. */
    fun addGains(game: GameType, kind: String, gains: List<Pair<Member, Int>>) {
        val changed = gains.filter { it.second != 0 }
        if (changed.isNotEmpty()) add(game, kind, changed.map { (member, gain) -> Line(member, gain > 0, gain) })
    }

    private fun add(game: GameType, kind: String, lines: List<Line>) {
        entries.addFirst(Entry(game, clock(), kind, lines.sortedWith(compareBy({ !it.won }, { -(it.score ?: 0) }))))
        if (entries.size > MAX_ENTRIES) entries.removeLast()
    }

    fun clear() = entries.clear()

    fun describe() = mapOf(
        "entries" to entries.map { entry ->
            mapOf(
                "game" to entry.game,
                "at" to entry.at,
                "kind" to entry.kind,
                "lines" to entry.lines.map { mapOf("name" to it.member.name, "bot" to it.member.botNumber, "won" to it.won, "score" to it.score) },
            )
        },
    )

    private companion object {
        const val MAX_ENTRIES = 200
    }
}
