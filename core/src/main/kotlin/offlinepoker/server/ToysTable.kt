package offlinepoker.server

import offlinepoker.engine.ToyBot
import offlinepoker.engine.Toys

/** The first player is side 0. Who starts is drawn. */
class ToysTable(casino: TableContext, first: String?, second: String?) : PairTable(casino, first, second) {
    private var game = Toys(casino.random)

    init {
        moved()
    }

    override val over get() = game.over
    override val winnerId get() = if (game.winner < 0) null else id(game.winner)
    private fun id(side: Int) = if (side == 0) firstId else secondId

    override fun begin() {
        game = Toys(casino.random)
    }

    override fun forfeit(id: String) = game.giveUp(if (id == firstId) 0 else 1)

    override fun act(member: Member, params: Params) {
        if (over || !plays(member.id)) throw GameException("WRONG_PHASE")
        val side = if (member.id == firstId) 0 else 1
        fun base() = params("base")?.toIntOrNull() ?: -1
        legally {
            when (params("type")) {
                "TAKE" -> game.take(side)
                "STOP" -> game.stop(side)
                "PLACE" -> game.place(side, Toys.Toy.entries.firstOrNull { it.name == params("toy") } ?: throw GameException("ILLEGAL_MOVE"), base())
                "REMOVE" -> game.remove(side, base())
                "RESIGN" -> game.giveUp(side)
                else -> throw GameException("ILLEGAL_MOVE")
            }
        }
        moved()
    }

    override fun skipTurn() {
        if (over) throw GameException("WRONG_PHASE")
        ToyBot.play(game, ToyBot.choose(game, casino.settings.botLevel, casino.random))
        moved()
    }

    override fun tick(): Thought? {
        if (!over && casino.now() >= continuesAt && member(id(game.turn))?.isBot == true) skipTurn()
        return null
    }

    override fun describe(viewer: Member?): Map<String, Any?> {
        val side = if (viewer?.id == firstId) 0 else if (viewer?.id == secondId) 1 else -1
        val active = !over && side == game.turn
        return describePair() + mapOf(
            "actor" to if (over) null else id(game.turn),
            "side" to side,
            "bases" to game.bases.map { listOf(it.x, it.y, it.owner, it.toy, it.stack.size) },
            "links" to game.links.flatMapIndexed { i, near -> near.filter { it > i }.map { listOf(i, it) } },
            "regions" to game.regions.map { listOf(it.bases, it.medals, it.owner) },
            "target" to game.target,
            "medals" to listOf(game.medals(0), game.medals(1)),
            "racks" to game.racks.map { it.size },
            "reserves" to listOf(game.reserve(0), game.reserve(1)),
            "rack" to if (side < 0) emptyList() else game.racks[side].toList(),
            "last" to game.last?.let { mapOf("side" to it.side, "toy" to it.toy, "base" to it.base, "removed" to it.removed, "medals" to it.medals) },
            "winner" to winnerId,
            "actions" to if (!active) null else mapOf<String, Any?>(
                "take" to game.canDraw,
                "stop" to game.again,
                "remove" to if (game.phase == Toys.Phase.REMOVE) game.preys() else null,
                "places" to if (game.phase == Toys.Phase.REMOVE) emptyMap<String, List<Int>>() else game.racks[side].distinct().associate { it.name to game.places(side, it) },
            ),
        )
    }
}
