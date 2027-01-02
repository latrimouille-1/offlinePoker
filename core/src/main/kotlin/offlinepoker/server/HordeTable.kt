package offlinepoker.server

import offlinepoker.engine.Horde
import offlinepoker.engine.HordeBot

/** At least [team] survivors, with bots for those who are missing. */
class HordeTable(casino: TableContext, team: Int, private val difficulty: Int) :
    SeatedTable(casino, team, casino.members.count { !it.isBot && !it.removed }.coerceIn(team, maxOf(team, 6))) {
    private lateinit var game: Horde

    init {
        start()
    }

    override val over get() = game.over

    /** Those who were left behind on the ground have not won. */
    override val outcome get() = if (over) Outcome(seated, if (game.won) seats.indices.filter { game.team[it].standing }.toSet() else emptySet()) else null

    override fun begin() {
        game = Horde(seats.size, difficulty, casino.random)
        moved()
    }

    override fun act(member: Member, params: Params) {
        if (over || seatOf(member) != game.current) throw GameException("NOT_YOUR_TURN")
        val target = params("target")?.toIntOrNull() ?: -1
        legally {
            when (params("type")) {
                "MOVE" -> game.move(target)
                "DOOR" -> game.openDoor(target)
                "ATTACK" -> game.attack(Horde.Weapon.entries.firstOrNull { it.name == params("weapon") } ?: illegal(), target)
                "SEARCH" -> game.search()
                "TAKE" -> game.take()
                "HEAL" -> game.heal(target)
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
        HordeBot.act(game)
        moved(0)
        if (watched) continuesAt = casino.now() + 700
        return null
    }

    override fun describe(viewer: Member?): Map<String, Any?> {
        val seat = seatOf(viewer)
        fun weapon(weapon: Horde.Weapon) =
            mapOf("name" to weapon, "dice" to weapon.dice, "atLeast" to weapon.atLeast, "damage" to weapon.damage, "range" to weapon.range, "loud" to weapon.loud)
        return mapOf(
            "phase" to if (over) "RESULT" else "PLAYING",
            "seats" to seats,
            "actor" to if (over) null else seats[game.current],
            "won" to game.won,
            "round" to game.round,
            "danger" to game.danger,
            "actionsLeft" to game.actions,
            "moveCost" to game.moveCost(),
            "size" to Horde.SIZE,
            "exit" to game.exit,
            "entrances" to game.entrances,
            "crates" to game.cratesLeft,
            "places" to game.places.map { place ->
                mapOf("building" to place.building, "open" to place.open, "doors" to place.doors, "crate" to place.crate, "zombies" to place.zombies.groupingBy { it.name }.eachCount(), "noise" to place.noise)
            },
            "team" to game.team.map {
                mapOf("talent" to it.talent, "place" to it.place, "life" to it.life, "points" to it.points, "level" to it.level, "bandages" to it.bandages, "weapons" to it.weapons.map(::weapon))
            },
            "news" to game.events.takeLast(4).map {
                mapOf("kind" to it.kind, "seat" to it.who, "value" to it.value, "dice" to it.dice, "thing" to it.thing, "place" to it.place)
            },
            "actions" to if (over || seat != game.current) null else mapOf(
                "moves" to game.moves(),
                "doors" to game.doors(),
                "targets" to game.one.weapons.distinct().associate { it.name to game.targets(it) },
                "search" to game.canSearch,
                "take" to game.canTake,
                "heal" to game.healable(),
            ),
        )
    }
}
