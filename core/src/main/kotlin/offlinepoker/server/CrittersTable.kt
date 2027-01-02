package offlinepoker.server

import offlinepoker.engine.CritterBot
import offlinepoker.engine.CritterWar

class CrittersTable(casino: TableContext) : SeatedTable(casino, 2, 6) {
    private lateinit var war: CritterWar
    private var finished = true
    private var event: CritterWar.Event? = null
    private var eventNumber = 0

    /** When the phones have finished to show the last event. */
    private var quietAt = 0L
    private var turnEndsAt = 0L

    /** Whether the one who plays has fired. */
    private var fired = false

    init {
        start()
    }

    override val over get() = finished

    override fun begin() {
        war = CritterWar(seats.size, if (seats.size == 2) 3 else 2, casino.random)
        finished = false
        event = null
        startTurn()
    }

    private fun startTurn() {
        fired = false
        turnEndsAt = casino.now() + TURN_MS
        quietAt = casino.now()
        moved(600)
    }

    override fun act(member: Member, params: Params) {
        if (finished || fired || war.team != seatOf(member) || casino.now() < quietAt) throw GameException("WRONG_PHASE")
        fun number(name: String) = params(name)?.toIntOrNull() ?: illegal()
        fun direction() = number("direction").takeIf { it == 1 || it == -1 } ?: illegal()
        legally {
            when (params("type")) {
                "WALK" -> war.walk(direction())?.let(::show)
                "JUMP" -> show(war.jump(direction()))
                "FIRE" -> {
                    val weapon = CritterWar.Weapon.entries.firstOrNull { it.name == params("weapon") } ?: illegal()
                    fired(
                        when (weapon) {
                            CritterWar.Weapon.CONDOR -> war.strike(number("x"))
                            CritterWar.Weapon.PORTAL -> war.teleport(number("x"))
                            CritterWar.Weapon.QUAKE -> war.quake()
                            CritterWar.Weapon.TEA -> war.drink()
                            else -> war.fire(weapon, number("angle"), number("power"))
                        },
                    )
                }
                else -> illegal()
            }
        }
        // The taps on the way keep the same turn, so that one can walk quickly.
        casino.changed()
    }

    private fun show(result: CritterWar.Event) {
        event = result
        eventNumber++
        quietAt = casino.now() + result.duration + 150
    }

    private fun fired(result: CritterWar.Event) {
        show(result)
        fired = true
        quietAt += 900
        casino.newTurn()
        casino.changed()
    }

    private fun endTurn() {
        war.nextTurn()
        war.flood()
        if (war.over) finish() else if (war.critters[war.active].alive) startTurn() else endTurn()
    }

    private fun finish() {
        finished = true
        moved()
    }

    override fun tick(): Thought? {
        val now = casino.now()
        if (finished || now < quietAt) return null
        when {
            war.over -> finish()
            fired || now >= turnEndsAt || !war.critters[war.active].alive -> endTurn()
            playsAlone(war.team) && now >= continuesAt -> fired(CritterBot.play(war, casino.settings.botLevel, casino.random))
        }
        return null
    }

    override fun skipTurn() {
        if (finished || fired) throw GameException("WRONG_PHASE")
        endTurn()
    }

    override fun describe(viewer: Member?): Map<String, Any?> {
        fun flight(flight: CritterWar.Flight) = mapOf("critter" to flight.critter, "at" to flight.at, "path" to flight.path)
        val last = war.deaths.lastOrNull().orEmpty()
        val living = war.livingTeams
        return mapOf(
            "phase" to if (finished) "RESULT" else "PLAYING",
            "seats" to seats,
            "round" to round,
            "ground" to war.ground,
            "holes" to war.holes.flatMap { listOf(it.x, it.y, it.radius) },
            "water" to war.water,
            "wind" to war.wind,
            "critters" to war.critters.map { mapOf("team" to it.team, "x" to it.x.toInt(), "y" to it.y.toInt(), "health" to it.health, "facing" to it.facing) },
            "team" to war.team,
            "active" to war.active,
            "fired" to fired,
            "secondsLeft" to ((turnEndsAt - casino.now()) / 1000).toInt().coerceAtLeast(0),
            "event" to event?.let { event ->
                mapOf(
                    "number" to eventNumber,
                    "weapon" to event.weapon,
                    "shots" to event.shots.map(::flight),
                    "blasts" to event.blasts.map { listOf(it.x, it.y, it.radius, it.at) },
                    "moves" to event.moves.map(::flight),
                    "damages" to event.damages.entries.map { listOf(it.key, it.value.coerceAtMost(100)) },
                    "duration" to event.duration,
                )
            },
            "ranking" to if (finished) living + war.deaths.asReversed().flatten() else emptyList(),
            "winner" to if (finished && (living.isNotEmpty() || last.size == 1)) seats[living.firstOrNull() ?: last[0]] else null,
            "actor" to if (finished) null else seats[war.team],
            "actions" to if (!finished && !fired && war.team == seatOf(viewer)) war.weapons(war.team).map { it.name } else null,
        )
    }

    private companion object {
        const val TURN_MS = 60_000L
    }
}
