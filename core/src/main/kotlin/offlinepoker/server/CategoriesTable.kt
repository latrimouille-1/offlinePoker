package offlinepoker.server

import offlinepoker.engine.Words

/** Petit bac: one letter, several categories, and everybody judges the answers. */
class CategoriesTable(casino: TableContext, private val letters: Int, private val seconds: Int) :
    SeatedTable(casino, 2, 8, withBots = false) {
    private enum class Phase { WRITING, REVIEW, RESULT }

    private var phase = Phase.RESULT
    private var scores = IntArray(0)
    private var number = 0
    private var letter = 'A'
    private val drawn = mutableSetOf<Char>()
    private var categories = emptyList<Int>()
    private var answers = emptyList<Array<String>>()
    private var endsAt = 0L
    private var stoppedBy: Int? = null

    /** Those who refuse an answer, by its author and its category. */
    private val refusals = mutableMapOf<Pair<Int, Int>, MutableSet<Int>>()
    private val ready = mutableSetOf<Int>()

    init {
        start()
    }

    override val over get() = phase == Phase.RESULT
    override val outcome get() = if (over) Outcome.best(seated, scores.toList()) else null
    private fun gone(seat: Int) = member(seat).let { it == null || it.removed }

    override fun begin() {
        scores = IntArray(seats.size)
        number = 0
        categories = (0 until CATEGORY_COUNT).shuffled(casino.random).take(6).sorted()
        nextLetter()
    }

    private fun nextLetter() {
        number++
        if (drawn.size == LETTERS.length) drawn.clear()
        letter = LETTERS.filter { it !in drawn }.let { it[casino.random.nextInt(it.length)] }
        drawn += letter
        answers = List(seats.size) { Array(categories.size) { "" } }
        refusals.clear()
        ready.clear()
        stoppedBy = null
        phase = Phase.WRITING
        endsAt = casino.now() + seconds * 1000L + READING_MS
        moved()
    }

    /** What is being written is kept as it comes, without disturbing anyone. */
    override fun input(member: Member, params: Params) {
        val seat = seatOf(member)
        if (phase != Phase.WRITING || seat < 0) throw GameException("WRONG_PHASE")
        for (i in categories.indices) params("a$i")?.let { answers[seat][i] = it.trim().take(30) }
    }

    override fun act(member: Member, params: Params) {
        val seat = seatOf(member)
        if (seat < 0) throw GameException("WRONG_PHASE")
        when (params("type")) {
            "STOP" -> {
                input(member, params)
                if (stoppedBy != null || answers[seat].any { it.isEmpty() }) illegal()
                stoppedBy = seat
                endsAt = minOf(endsAt, casino.now() + STOP_MS)
            }
            "REFUSE" -> {
                val author = params("author")?.toIntOrNull() ?: -1
                val category = params("category")?.toIntOrNull() ?: -1
                if (phase != Phase.REVIEW || author !in seats.indices || author == seat || category !in categories.indices) illegal()
                val voters = refusals.getOrPut(author to category) { mutableSetOf() }
                if (!voters.add(seat)) voters -= seat
                // Nobody is done with a page that has just changed.
                ready.clear()
            }
            "READY" -> {
                if (phase != Phase.REVIEW) throw GameException("WRONG_PHASE")
                ready += seat
                if (seats.indices.all { it in ready || gone(it) }) return closeReview()
            }
            else -> illegal()
        }
        casino.changed()
    }

    override fun left(seat: Int) {
        if (seats.indices.count { !gone(it) } < 2) phase = Phase.RESULT
        else if (phase == Phase.REVIEW && seats.indices.all { it in ready || gone(it) }) closeReview()
    }

    private fun isValid(author: Int, category: Int): Boolean {
        if (!Words.plain(answers[author][category]).startsWith(letter.lowercaseChar())) return false
        val judges = seats.indices.count { it != author && !gone(it) }
        return (refusals[author to category]?.count { !gone(it) } ?: 0) * 2 <= judges.coerceAtLeast(1)
    }

    /** Two points for an answer that nobody else has, and one if it is shared. */
    private fun points(author: Int, category: Int): Int {
        if (!isValid(author, category)) return 0
        val mine = Words.plain(answers[author][category])
        val shared = seats.indices.any { it != author && isValid(it, category) && Words.plain(answers[it][category]) == mine }
        return if (shared) 1 else 2
    }

    private fun total(author: Int) = categories.indices.sumOf { points(author, it) }

    private fun closeReview() {
        for (seat in seats.indices) scores[seat] += total(seat)
        if (number == letters) {
            phase = Phase.RESULT
            moved()
        } else nextLetter()
    }

    private fun review() {
        phase = Phase.REVIEW
        moved()
    }

    override fun tick(): Thought? {
        // A little more time for what is still on its way.
        if (phase == Phase.WRITING && casino.now() >= endsAt + GRACE_MS) review()
        return null
    }

    override fun launch() = when (phase) {
        Phase.WRITING -> review()
        Phase.REVIEW -> closeReview()
        Phase.RESULT -> throw GameException("WRONG_PHASE")
    }

    override fun skipTurn() = launch()

    override fun describe(viewer: Member?): Map<String, Any?> {
        val seat = seatOf(viewer)
        val reviewing = phase == Phase.REVIEW
        return mapOf(
            "phase" to phase,
            "seats" to seats,
            "scores" to seats.indices.map { scores[it] + if (reviewing) total(it) else 0 },
            "number" to number,
            "count" to letters,
            "letter" to letter.toString(),
            "categories" to categories,
            "secondsLeft" to if (phase == Phase.WRITING) ((endsAt - casino.now()) / 1000).toInt().coerceAtLeast(0) else null,
            "stoppedBy" to stoppedBy,
            "answers" to if (phase == Phase.WRITING) null else seats.indices.map { author ->
                categories.indices.map { category ->
                    mapOf(
                        "text" to answers[author][category],
                        "points" to points(author, category),
                        "refused" to refusals[author to category].orEmpty().toList(),
                    )
                }
            },
            "ready" to ready.toList(),
            "actions" to if (seat >= 0 && (phase == Phase.WRITING || (reviewing && seat !in ready))) listOf(phase.name) else null,
        )
    }

    companion object {
        const val CATEGORY_COUNT = 10
        private const val LETTERS = "ABCDEFGHIJLMNOPRSTUV"
        private const val READING_MS = 3_000L
        private const val STOP_MS = 8_000L
        private const val GRACE_MS = 1_200L
    }
}
