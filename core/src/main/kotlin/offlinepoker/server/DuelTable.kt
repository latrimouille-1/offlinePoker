package offlinepoker.server

import offlinepoker.engine.BotLevel
import offlinepoker.engine.Checkers
import offlinepoker.engine.Duel
import offlinepoker.engine.DuelBot

/** Connect four, draughts or Reversi. */
class DuelTable(casino: TableContext, first: String?, second: String?, private val newGame: () -> Duel) :
    PairTable(casino, first, second) {
    private var position = newGame()
    private var lastMove: IntArray? = null
    private var moveCount = 0
    private var passed = false
    private var resigned: String? = null

    init {
        moved()
    }

    override val over get() = position.over || resigned != null
    override val winnerId
        get() = when {
            resigned != null -> other(resigned!!)
            !position.over || position.winner == 0 -> null
            else -> if (position.winner == 1) firstId else secondId
        }
    private val actorId get() = if (position.turn == 1) firstId else secondId

    override fun begin() {
        position = newGame()
        lastMove = null
        moveCount = 0
        passed = false
        resigned = null
    }

    override fun forfeit(id: String) {
        resigned = id
    }

    override fun act(member: Member, params: Params) {
        if (over || !plays(member.id)) throw GameException("WRONG_PHASE")
        when (params("type")) {
            "MOVE" -> {
                if (member.id != actorId) throw GameException("NOT_YOUR_TURN")
                legally { play(position.find(params("move").orEmpty())) }
            }
            "RESIGN" -> forfeit(member.id)
            else -> throw GameException("ILLEGAL_MOVE")
        }
        moved()
    }

    private fun play(move: IntArray) {
        val side = position.turn
        position = position.play(move)
        // Nobody else could play, and the same player goes on.
        passed = position.turn == side && !position.over
        lastMove = move
        moveCount++
    }

    override fun skipTurn() {
        if (over) throw GameException("WRONG_PHASE")
        play(DuelBot.choose(position, BotLevel.NORMAL, casino.random))
        moved()
    }

    override fun tick(): Thought? {
        if (over || casino.now() < continuesAt || member(actorId)?.isBot != true) return null
        val before = position
        val level = casino.settings.botLevel
        return {
            val move = DuelBot.choose(before, level, casino.random)
            val apply = {
                play(move)
                moved()
            }
            apply
        }
    }

    override fun describe(viewer: Member?): Map<String, Any?> {
        return describePair() + mapOf(
            "actor" to if (over) null else actorId,
            "board" to position.board.toList(),
            "columns" to position.columns,
            "lastMove" to lastMove?.toList(),
            "moveCount" to moveCount,
            "highlight" to position.highlight,
            "passed" to passed,
            "winner" to winnerId,
            "resigned" to (resigned != null),
            "mustTake" to (position is Checkers && position.unstable),
            "actions" to if (!over && viewer?.id == actorId) position.moves.map(Duel::code) else null,
        )
    }
}
