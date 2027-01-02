package offlinepoker.server

import offlinepoker.engine.Ruins
import offlinepoker.engine.RuinsBot

/** At least [team] heroes, with bots for those who are missing. */
class RuinsTable(casino: TableContext, team: Int, private val difficulty: Int) :
    SeatedTable(casino, team, casino.members.count { !it.isBot && !it.removed }.coerceIn(team, maxOf(team, 5))) {
    private lateinit var game: Ruins

    init {
        start()
    }

    override val over get() = game.over
    override val outcome get() = if (over) Outcome(seated, if (game.won) seats.indices.toSet() else emptySet()) else null

    override fun begin() {
        game = Ruins(seats.size, difficulty, casino.random)
        moved()
    }

    override fun act(member: Member, params: Params) {
        if (over || seatOf(member) != game.current) throw GameException("NOT_YOUR_TURN")
        val target = params("target")?.toIntOrNull() ?: -1
        legally {
            when (params("type")) {
                "MOVE" -> game.move(target)
                "ATTACK" -> game.attack(target)
                "POWER" -> game.power(target)
                "OPEN" -> game.open()
                "DRINK" -> game.drink()
                "RAISE" -> game.raise(target)
                "DESCEND" -> game.descend()
                "END" -> game.endTurn()
                else -> illegal()
            }
        }
        moved()
    }

    override fun skipTurn() {
        if (over) throw GameException("WRONG_PHASE")
        game.endTurn()
        moved()
    }

    override fun tick(): Thought? {
        if (over || casino.now() < continuesAt || !playsAlone(game.current)) return null
        RuinsBot.act(game)
        moved(0)
        // A turn is made of several small steps.
        if (watched) continuesAt = casino.now() + 700
        return null
    }

    override fun describe(viewer: Member?): Map<String, Any?> {
        val seat = seatOf(viewer)
        // Nothing is sent about what has not been explored, except that there is a door.
        val shown = game.rooms.indices.filter { game.rooms[it].explored }.toSet()
        return mapOf(
            "phase" to if (over) "RESULT" else "PLAYING",
            "seats" to seats,
            "actor" to if (over) null else seats[game.current],
            "won" to game.won,
            "floor" to game.floor,
            "floors" to Ruins.FLOORS,
            "light" to game.light,
            "round" to game.round,
            "hasKey" to game.hasKey,
            "actionsLeft" to game.actions,
            "size" to Ruins.SIZE,
            "rooms" to game.rooms.mapIndexed { i, room ->
                if (i !in shown) null else mapOf("doors" to room.doors, "content" to room.content)
            },
            "monsters" to game.monsters.filter { it.awake }.map { listOf(it.beast, it.room, it.life) },
            "party" to game.party.map {
                mapOf(
                    "role" to it.role, "room" to it.room, "life" to it.life, "maximum" to it.maximum, "attack" to it.attack, "armor" to it.armor,
                    "potions" to it.potions, "energy" to it.energy,
                )
            },
            "news" to game.events.takeLast(4).map {
                mapOf("kind" to it.kind, "seat" to it.hero, "beast" to it.beast, "value" to it.value, "dice" to it.dice, "loot" to it.loot)
            },
            "actions" to if (over || seat != game.current) null else mapOf(
                "moves" to game.moves(),
                "targets" to game.targets(),
                "power" to game.canUsePower,
                "open" to if (game.canOpen) game.rooms[game.hero.room].content else null,
                "drink" to game.canDrink,
                "fallen" to game.fallen(),
                "descend" to game.canDescend,
            ),
        )
    }
}
