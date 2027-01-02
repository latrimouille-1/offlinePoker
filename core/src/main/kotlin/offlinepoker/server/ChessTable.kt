package offlinepoker.server

import offlinepoker.engine.BotLevel
import offlinepoker.engine.ChessBot
import offlinepoker.engine.ChessGame
import offlinepoker.engine.ChessPosition

/** Two players chosen by the host, while the others watch. Chips are not used. */
class ChessTable(casino: TableContext, white: String?, black: String?) : Table(casino) {
    override val minimumStack = 0
    private var game = ChessGame()
    private var whiteId: String
    private var blackId: String
    private var drawOfferedBy: String? = null

    /** When each side last offered a draw, as a number of moves, since one may only insist after a move. */
    private val lastOffers = mutableMapOf<String, Int>()
    private var continuesAt = 0L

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
        val first = person(white)
        val second = person(black)
        whiteId = first ?: bot()
        blackId = second ?: bot()
        afterMove()
    }

    private val actorId get() = if (game.position.whiteToMove) whiteId else blackId
    private val over get() = game.end != null
    private fun other(id: String) = if (id == whiteId) blackId else whiteId
    private fun member(id: String) = casino.members.firstOrNull { it.id == id }
    private val canContinue get() = over && member(whiteId) != null && member(blackId) != null

    /** The same players again, with the other color. */
    override fun next() {
        if (!canContinue) throw GameException("WRONG_PHASE")
        whiteId = blackId.also { blackId = whiteId }
        game = ChessGame()
        lastOffers.clear()
        afterMove()
    }

    override fun act(member: Member, params: Params) {
        if (over || (member.id != whiteId && member.id != blackId)) throw GameException("WRONG_PHASE")
        when (params("type")) {
            "MOVE" -> {
                if (member.id != actorId) throw GameException("NOT_YOUR_TURN")
                legally { game.play(params("move").orEmpty()) }
                drawOfferedBy = null
            }
            "RESIGN" -> game.resign(member.id == whiteId)
            "OFFER_DRAW" -> {
                if (!mayOfferDraw(member.id)) throw GameException("ILLEGAL_MOVE")
                lastOffers[member.id] = game.moves.size
                drawOfferedBy = member.id
                val opponent = member(other(member.id))
                if (opponent?.isBot == true) answerDraw(botAccepts(white = opponent.id == whiteId))
            }
            "ACCEPT_DRAW", "REFUSE_DRAW" -> {
                if (drawOfferedBy != other(member.id)) throw GameException("WRONG_PHASE")
                answerDraw(params("type") == "ACCEPT_DRAW")
            }
            else -> throw GameException("ILLEGAL_MOVE")
        }
        afterMove()
    }

    private fun mayOfferDraw(id: String) =
        !over && drawOfferedBy == null && game.moves.size - (lastOffers[id] ?: -2) >= 2

    private fun answerDraw(accepted: Boolean) {
        drawOfferedBy = null
        if (accepted) game.agreeOnDraw()
    }

    /** A bot agrees once it is clearly losing. */
    private fun botAccepts(white: Boolean): Boolean {
        val outlook = ChessBot.outlook(game.position)
        return (if (game.position.whiteToMove == white) outlook else -outlook) < -150
    }

    /** A bot plays one move in the place of someone who is away. */
    override fun skipTurn() {
        if (over) throw GameException("WRONG_PHASE")
        game.play(ChessBot.choose(game.position, game.history, BotLevel.NORMAL, casino.random))
        drawOfferedBy = null
        afterMove()
    }

    override fun leave(member: Member) {
        if (member.id == whiteId || member.id == blackId) {
            game.resign(member.id == whiteId)
            casino.newTurn()
        }
        casino.removeSeat(member)
        casino.changed()
    }

    override fun tick(): Thought? {
        if (over || casino.now() < continuesAt || member(actorId)?.isBot != true) return null
        // Positions never change, so the bot can think about this one without blocking the phones.
        val position = game.position
        val history = game.history.toSet()
        val level = casino.settings.botLevel
        return {
            val move = ChessBot.choose(position, history, level, casino.random)
            val apply = {
                game.play(move)
                afterMove()
            }
            apply
        }
    }

    private fun afterMove() {
        casino.newTurn()
        continuesAt = casino.now() + 300 + botDelay()
        casino.changed()
    }

    override fun describe(viewer: Member?): Map<String, Any?> {
        val position = game.position
        val plays = viewer != null && (viewer.id == whiteId || viewer.id == blackId)
        return mapOf(
            "phase" to if (over) "RESULT" else "PLAYING",
            "white" to whiteId,
            "black" to blackId,
            "actor" to if (over) null else actorId,
            "board" to position.board.toList(),
            "whiteToMove" to position.whiteToMove,
            "check" to position.isInCheck(),
            "lastMove" to game.moves.lastOrNull()?.let(ChessPosition::code),
            "moveCount" to game.moves.size,
            "end" to game.end,
            "winner" to game.whiteWon?.let { if (it) whiteId else blackId },
            "drawOfferedBy" to drawOfferedBy,
            "mayOfferDraw" to (plays && mayOfferDraw(viewer!!.id)),
            "canContinue" to canContinue,
            "actions" to if (!over && viewer?.id == actorId) game.legalMoves.map(ChessPosition::code) else null,
        )
    }

    override fun describe(member: Member, viewer: Member?) = emptyMap<String, Any?>()

    companion object {
        const val BOT = "BOT"
    }
}
