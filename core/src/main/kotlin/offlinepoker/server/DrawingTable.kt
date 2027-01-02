package offlinepoker.server

import offlinepoker.engine.Word
import offlinepoker.engine.Words

/** One player draws a word, and the others guess it. The drawing itself goes through the fast channel. */
class DrawingTable(casino: TableContext, private val turnsEach: Int) : SeatedTable(casino, 2, 8, withBots = false) {
    private enum class Phase { CHOOSING, DRAWING, REVEAL, RESULT }

    private var phase = Phase.RESULT
    private var turnIndex = 0
    private var scores = IntArray(0)
    private var choices = emptyList<Word>()
    private var word: Word? = null
    private var endsAt = 0L
    private val guessed = linkedMapOf<Int, Int>()
    private val feed = mutableListOf<Map<String, Any?>>()
    private val close = mutableSetOf<Int>()
    private val used = mutableSetOf<Word>()
    private var hinted = 0

    /** Pieces of lines: the number of the line, its color and width, then its points. */
    private val strokes = mutableListOf<String>()

    /** Changes when the drawing starts again from nothing. */
    private var page = 1L

    init {
        start()
    }

    override val over get() = phase == Phase.RESULT
    override val outcome get() = if (over) Outcome.best(seated, scores.toList()) else null
    private val drawer get() = turnIndex % seats.size
    override val frameNumber get() = page * PAGE + strokes.size

    override fun begin() {
        scores = IntArray(seats.size)
        turnIndex = -1
        nextDrawer()
    }

    private fun nextDrawer() {
        word = null
        guessed.clear()
        feed.clear()
        close.clear()
        clear()
        do turnIndex++ while (turnIndex < seats.size * turnsEach && gone(drawer))
        if (turnIndex >= seats.size * turnsEach || seats.indices.count { !gone(it) } < 2) {
            turnIndex = minOf(turnIndex, seats.size * turnsEach - 1)
            phase = Phase.RESULT
        } else {
            phase = Phase.CHOOSING
            if (used.size > Words.toDraw.size - 3) used.clear()
            choices = (Words.toDraw - used).shuffled(casino.random).take(3)
            endsAt = casino.now() + CHOICE_MS
        }
        moved()
    }

    private fun gone(seat: Int) = member(seat).let { it == null || it.removed }

    private fun clear() {
        strokes.clear()
        page++
    }

    override fun act(member: Member, params: Params) {
        val seat = seatOf(member)
        if (seat < 0) throw GameException("WRONG_PHASE")
        when (params("type")) {
            "CHOOSE" -> {
                if (phase != Phase.CHOOSING || seat != drawer) throw GameException("WRONG_PHASE")
                choose(choices.getOrNull(params("word")?.toIntOrNull() ?: -1) ?: illegal())
            }
            "GUESS" -> guess(seat, params("text").orEmpty().trim().take(40))
            else -> illegal()
        }
    }

    private fun choose(chosen: Word) {
        word = chosen
        used += chosen
        phase = Phase.DRAWING
        hinted = 0
        endsAt = casino.now() + DRAWING_MS
        moved()
    }

    private fun guess(seat: Int, text: String) {
        if (phase != Phase.DRAWING || seat == drawer || seat in guessed || text.isEmpty()) throw GameException("WRONG_PHASE")
        close -= seat
        when (val result = word!!.check(text)) {
            Word.Guess.RIGHT -> {
                val left = (endsAt - casino.now()).coerceAtLeast(0)
                guessed[seat] = (50 + 50 * left / DRAWING_MS).toInt()
                feed += mapOf("seat" to seat, "text" to null)
                if (seats.indices.all { it == drawer || it in guessed || gone(it) }) return reveal()
            }
            else -> {
                if (result == Word.Guess.CLOSE) close += seat
                feed += mapOf("seat" to seat, "text" to text)
            }
        }
        // Everyone guesses at the same time, so the taps of the others stay valid.
        casino.changed()
    }

    private fun reveal() {
        for ((seat, points) in guessed) scores[seat] += points
        // The drawing is worth as much as the share of those who understood it.
        scores[drawer] += 100 * guessed.size / (seats.size - 1)
        phase = Phase.REVEAL
        endsAt = casino.now() + REVEAL_MS
        moved()
    }

    override fun input(member: Member, params: Params) {
        if (phase != Phase.DRAWING || seatOf(member) != drawer) throw GameException("WRONG_PHASE")
        when (params("type")) {
            "STROKE" -> {
                val piece = params("points").orEmpty()
                if (piece.length > 6000 || strokes.size > 5000 || !piece.matches(Regex("\\d+(,\\d+){4,}"))) illegal()
                strokes += piece
            }
            "UNDO" -> {
                val last = strokes.lastOrNull()?.substringBefore(',') ?: return
                val kept = strokes.filter { it.substringBefore(',') != last }
                clear()
                strokes += kept
            }
            "CLEAR" -> clear()
            else -> illegal()
        }
    }

    override fun frame(viewer: Member?, since: Long): Map<String, Any?> {
        val known = if (since / PAGE == page) (since % PAGE).toInt().coerceIn(0, strokes.size) else 0
        return mapOf("fresh" to (known == 0), "strokes" to strokes.drop(known))
    }

    override fun tick(): Thought? {
        when (phase) {
            Phase.RESULT -> return null
            Phase.DRAWING -> {
                // A letter appears after half of the time, and another later.
                val left = endsAt - casino.now()
                val hints = if (left < DRAWING_MS / 4) 2 else if (left < DRAWING_MS / 2) 1 else 0
                if (hints != hinted) {
                    hinted = hints
                    casino.changed()
                }
            }
            else -> Unit
        }
        if (gone(drawer) && phase != Phase.REVEAL) nextDrawer() else if (casino.now() >= endsAt) goOn()
        return null
    }

    private fun goOn() = when (phase) {
        Phase.CHOOSING -> choose(choices[0])
        Phase.DRAWING -> reveal()
        else -> nextDrawer()
    }

    /** The host does not wait for the end of the time. */
    override fun launch() {
        if (over) throw GameException("WRONG_PHASE")
        goOn()
    }

    override fun skipTurn() = launch()

    /** The shape of the word, with a few letters. */
    private fun hint(text: String): String {
        val letters = text.indices.filter { text[it].isLetterOrDigit() }
        // The same letters for everyone, far from each other.
        val shown = if (letters.size < 4) emptyList() else listOf(letters[letters.size / 2], letters[0]).take(hinted)
        return text.mapIndexed { i, c -> if (c.isLetterOrDigit() && i !in shown) '_' else c }.joinToString("")
    }

    override fun describe(viewer: Member?): Map<String, Any?> {
        val seat = seatOf(viewer)
        val word = word
        val knows = phase == Phase.REVEAL || seat == drawer || seat in guessed
        fun pair(word: Word) = mapOf("fr" to word.fr, "en" to word.en)
        return mapOf(
            "phase" to phase,
            "seats" to seats,
            "scores" to scores.toList(),
            "turnNumber" to turnIndex + 1,
            "turnCount" to seats.size * turnsEach,
            "drawer" to drawer,
            "actor" to if (phase == Phase.CHOOSING) seats[drawer] else null,
            "choices" to if (phase == Phase.CHOOSING && seat == drawer) choices.map(::pair) else null,
            "word" to word?.takeIf { knows }?.let(::pair),
            "hint" to word?.let { mapOf("fr" to hint(it.fr), "en" to hint(it.en)) },
            "secondsLeft" to if (over) null else ((endsAt - casino.now()) / 1000).toInt().coerceAtLeast(0),
            "guessed" to guessed.map { (player, points) -> mapOf("seat" to player, "points" to points) },
            "feed" to feed.takeLast(12),
            "close" to (seat in close),
            "actions" to if (phase == Phase.CHOOSING && seat == drawer) listOf("CHOOSE")
            else if (phase == Phase.DRAWING && seat >= 0 && seat != drawer && seat !in guessed) listOf("GUESS") else null,
        )
    }

    companion object {
        const val CHOICE_MS = 20_000L
        const val DRAWING_MS = 90_000L
        const val REVEAL_MS = 7_000L
        private const val PAGE = 1_000_000L
    }
}
