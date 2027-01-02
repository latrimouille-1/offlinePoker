package offlinepoker.server

import offlinepoker.engine.Role
import offlinepoker.engine.Werewolf
import offlinepoker.engine.Werewolf.Phase
import offlinepoker.engine.WerewolfBot
import offlinepoker.engine.WerewolfView

/** The phones replace the narrator, and keep the secrets. Bots complete the village. */
class WerewolfTable(casino: TableContext) : SeatedTable(casino, 5, 8) {
    private lateinit var game: Werewolf
    private var phase = Phase.OVER

    /** Wolves accused by a bot that is the seer. */
    private val accused = mutableMapOf<Int, Int>()

    init {
        start()
    }

    override val over get() = game.phase == Phase.OVER

    override fun begin() {
        game = Werewolf(seats.size, casino.random)
        phase = Phase.OVER
        accused.clear()
        afterMove()
    }

    override fun act(member: Member, params: Params) {
        val seat = seatOf(member)
        fun target() = params("target")?.toIntOrNull() ?: -1
        if (seat < 0) throw GameException("WRONG_PHASE")
        legally {
            when (params("type")) {
                "READY" -> game.ready(seat)
                "CHOOSE" -> game.choose(seat, target())
                "BREW" -> game.brew(seat, params("heal") == "true", target())
                else -> illegal()
            }
        }
        afterMove()
    }

    private fun afterMove() {
        // Everyone chooses at the same time: only a new phase makes the other taps too late.
        if (game.phase != phase) {
            phase = game.phase
            moved(if (phase == Phase.DAY) 1500 else 500)
        } else casino.changed()
    }

    private fun view(seat: Int) = WerewolfView(
        seat, game.roles[seat], game.alive,
        if (game.isWolf(seat)) seats.indices.filter { game.isWolf(it) }.toSet() else emptySet(),
        if (game.roles[seat] == Role.SEER) game.seen else emptyMap(),
        accused.keys,
        if (game.phase == Phase.VOTE) game.choices.values.filter { it >= 0 } else emptyList(),
    )

    private fun playFor(seat: Int) {
        val random = casino.random
        when (game.phase) {
            Phase.ROLES -> game.ready(seat)
            Phase.DAY -> {
                if (game.roles[seat] == Role.SEER) game.alive.filter { game.seen[it] == true }.forEach { accused[it] = seat }
                game.ready(seat)
            }
            Phase.NIGHT -> game.choose(seat, WerewolfBot.nightTarget(view(seat), random))
            Phase.VOTE -> game.choose(seat, WerewolfBot.vote(view(seat), random))
            Phase.HUNTER -> game.choose(seat, (game.alive - seat).random())
            Phase.WITCH -> {
                val heal = !game.healed && (game.victim == seat || random.nextInt(3) > 0)
                val poison = if (!game.poisoned && game.night > 1 && random.nextInt(3) == 0) (game.alive - seat - game.victim).random() else -1
                game.brew(seat, heal, poison)
            }
            Phase.OVER -> Unit
        }
    }

    override fun tick(): Thought? {
        if (over || casino.now() < continuesAt) return null
        val seat = game.waited.firstOrNull(::playsAlone) ?: return null
        playFor(seat)
        // One bot at a time, so that votes can be followed.
        if (game.phase == phase) continuesAt = casino.now() + if (watched) 300 else 50
        afterMove()
        return null
    }

    /** The host does not wait for the others: a bot chooses for them. */
    override fun launch() {
        if (over) throw GameException("WRONG_PHASE")
        val before = game.phase
        if (before == Phase.DAY) game.startVote()
        else for (seat in game.waited) if (game.phase == before) playFor(seat)
        afterMove()
    }

    override fun skipTurn() = launch()

    override fun describe(viewer: Member?): Map<String, Any?> {
        val seat = seatOf(viewer)
        val role = if (seat >= 0) game.roles[seat] else null
        val dead = seat >= 0 && game.dead[seat]
        val all = game.phase == Phase.OVER || (dead && game.phase != Phase.HUNTER)
        val waited = game.waited
        val active = seat in waited
        fun known(other: Int) = all || other == seat || game.dead[other] || (role == Role.WOLF && game.isWolf(other))
        return mapOf(
            "phase" to if (over) "RESULT" else game.phase.name,
            "seats" to seats,
            "seat" to seat.takeIf { it >= 0 },
            "night" to game.night,
            "roles" to seats.indices.map { if (known(it)) game.roles[it].name else null },
            "dead" to game.dead.toList(),
            "allRoles" to game.roles.sorted().map { it.name },
            "deaths" to if (game.phase == Phase.ROLES || game.phase == Phase.WITCH) emptyList() else game.deaths,
            "hunter" to game.hunter.takeIf { it >= 0 },
            "seen" to if (role == Role.SEER) game.seen.entries.map { listOf(it.key, if (it.value) 1 else 0) } else emptyList(),
            "accused" to accused.entries.map { listOf(it.key, it.value) },
            // Votes are public, but at night only the wolves see the choices of their pack.
            "choices" to game.choices.filter { (chooser, _) ->
                game.phase == Phase.VOTE || (game.phase == Phase.NIGHT && (chooser == seat || (role == Role.WOLF && game.isWolf(chooser))))
            }.entries.map { listOf(it.key, it.value) },
            "lastVote" to game.lastVote.entries.map { listOf(it.key, it.value) },
            "waiting" to waited.size,
            "waitingFor" to if (game.phase in listOf(Phase.NIGHT, Phase.WITCH)) emptyList() else waited,
            "victim" to game.victim.takeIf { active && game.phase == Phase.WITCH },
            "healed" to if (role == Role.WITCH) game.healed else null,
            "poisoned" to if (role == Role.WITCH) game.poisoned else null,
            "wolvesWin" to if (over) game.wolvesWin else null,
            "actions" to if (active) listOf(game.phase.name) else null,
        )
    }
}
