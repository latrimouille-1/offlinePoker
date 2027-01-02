package offlinepoker.server

import offlinepoker.engine.BotLevel
import offlinepoker.engine.ChessBot
import offlinepoker.engine.ChessGame
import offlinepoker.engine.ChessPosition

class ChessTable(casino: TableContext, white: String?, black: String?) : PairTable(casino, white, black) {
    private var game = ChessGame()
    private var drawOfferedBy: String? = null

    /** When each side last offered a draw, as a number of moves, since one may only insist after a move. */
    private val lastOffers = mutableMapOf<String, Int>()

    init {
        moved()
    }

    private val actorId get() = if (game.position.whiteToMove) firstId else secondId
    override val over get() = game.end != null
    override val winnerId get() = game.whiteWon?.let { if (it) firstId else secondId }

    override fun begin() {
        game = ChessGame()
        lastOffers.clear()
    }

    override fun forfeit(id: String) = game.resign(id == firstId)

    override fun act(member: Member, params: Params) {
        if (over || !plays(member.id)) throw GameException("WRONG_PHASE")
        when (params("type")) {
            "MOVE" -> {
                if (member.id != actorId) throw GameException("NOT_YOUR_TURN")
                legally { game.play(params("move").orEmpty()) }
                drawOfferedBy = null
            }
            "RESIGN" -> forfeit(member.id)
            "OFFER_DRAW" -> {
                if (!mayOfferDraw(member.id)) throw GameException("ILLEGAL_MOVE")
                lastOffers[member.id] = game.moves.size
                drawOfferedBy = member.id
                val opponent = member(other(member.id))
                if (opponent?.isBot == true) answerDraw(botAccepts(white = opponent.id == firstId))
            }
            "ACCEPT_DRAW", "REFUSE_DRAW" -> {
                if (drawOfferedBy != other(member.id)) throw GameException("WRONG_PHASE")
                answerDraw(params("type") == "ACCEPT_DRAW")
            }
            else -> throw GameException("ILLEGAL_MOVE")
        }
        moved()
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
        moved()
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
                moved()
            }
            apply
        }
    }

    override fun describe(viewer: Member?): Map<String, Any?> {
        val position = game.position
        val plays = plays(viewer?.id)
        return describePair() + mapOf(
            "white" to firstId,
            "black" to secondId,
            "actor" to if (over) null else actorId,
            "board" to position.board.toList(),
            "whiteToMove" to position.whiteToMove,
            "check" to position.isInCheck(),
            "lastMove" to game.moves.lastOrNull()?.let(ChessPosition::code),
            "moveCount" to game.moves.size,
            "end" to game.end,
            "winner" to winnerId,
            "drawOfferedBy" to drawOfferedBy,
            "mayOfferDraw" to (plays && mayOfferDraw(viewer!!.id)),
            "actions" to if (!over && viewer?.id == actorId) game.legalMoves.map(ChessPosition::code) else null,
        )
    }
}
