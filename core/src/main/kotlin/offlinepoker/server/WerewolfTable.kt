package offlinepoker.server

import offlinepoker.engine.Role
import offlinepoker.engine.Werewolf
import offlinepoker.engine.Werewolf.Phase
import offlinepoker.engine.WerewolfBot
import offlinepoker.engine.WerewolfView

/** The phones replace the narrator, and keep the secrets. Bots complete the village up to [villagers]. */
class WerewolfTable(casino: TableContext, villagers: Int) : SeatedTable(casino, villagers, 8) {
    private lateinit var game: Werewolf
    private var phase = Phase.OVER

    /** Wolves accused by a bot that is the seer. */
    private val accused = mutableMapOf<Int, Int>()

    init {
        start()
    }

    override val over get() = game.phase == Phase.OVER

    override val outcome: Outcome?
        get() = when (game.winner) {
            null -> null
            Werewolf.Winner.WOLVES -> seats.indices.filter(game::isWolf)
            Werewolf.Winner.VILLAGE -> seats.indices.filter { !game.isWolf(it) }
            Werewolf.Winner.LOVERS -> game.lovers
            Werewolf.Winner.NOBODY -> emptyList()
        }?.let { Outcome(seated, it.toSet()) }

    override fun begin() {
        game = Werewolf(seats.size, Werewolf.rolesFor(seats.size).shuffled(casino.random))
        phase = Phase.OVER
        accused.clear()
        afterMove()
    }

    override fun act(member: Member, params: Params) {
        val seat = seatOf(member)
        fun target(name: String = "target") = params(name)?.toIntOrNull() ?: -1
        if (seat < 0) throw GameException("WRONG_PHASE")
        legally {
            when (params("type")) {
                "READY" -> game.ready(seat)
                "JOIN" -> game.join(seat, target("one"), target("two"))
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
            moved(if (phase == Phase.DAY || phase == Phase.ELECTION) 1500 else 500)
        } else casino.changed()
    }

    private fun view(seat: Int): WerewolfView {
        val pack = if (game.isWolf(seat)) seats.indices.filter(game::isWolf).toSet() else emptySet()
        return WerewolfView(
            seat, game.roles[seat], game.alive, game.targets(seat),
            pack,
            if (game.phase == Phase.NIGHT) game.choices.filterKeys { it in pack }.values else emptyList(),
            game.loverOf(seat),
            if (game.roles[seat] == Role.SEER) game.seen else emptyMap(),
            accused.keys,
            if (game.phase == Phase.VOTE || game.phase == Phase.ELECTION) game.choices.values else emptyList(),
        )
    }

    private fun playFor(seat: Int) {
        val random = casino.random
        val view = view(seat)
        when (game.phase) {
            Phase.ROLES -> game.ready(seat)
            Phase.CUPID -> game.alive.shuffled(random).let { (one, two) -> game.join(seat, one, two) }
            Phase.DAY -> {
                if (game.roles[seat] == Role.SEER) {
                    game.alive.filter { game.seen[it] == Role.WOLF && it != game.loverOf(seat) }.forEach { accused[it] = seat }
                }
                game.ready(seat)
            }
            Phase.NIGHT -> game.choose(seat, WerewolfBot.nightTarget(view, random))
            Phase.VOTE, Phase.HUNTER -> game.choose(seat, WerewolfBot.vote(view, random))
            Phase.ELECTION, Phase.SUCCESSOR -> game.choose(seat, WerewolfBot.friend(view, random))
            Phase.WITCH -> {
                val dear = game.victim == seat || (game.victim >= 0 && game.victim == game.loverOf(seat))
                val heal = !game.healed && game.victim >= 0 && (dear || random.nextInt(3) > 0)
                val suspects = game.targets(seat) - game.victim - game.loverOf(seat)
                val poison = if (suspects.isNotEmpty() && game.night > 1 && random.nextInt(3) == 0) WerewolfBot.vote(view, random) else -1
                game.brew(seat, heal, poison)
            }
            Phase.OVER -> Unit
        }
    }

    override fun tick(): Thought? {
        if (over || casino.now() < continuesAt) return null
        val waited = game.waited
        // A wolf that is a bot follows the people of its pack, because wolves who disagree eat nobody.
        val seat = waited.firstOrNull { seat ->
            playsAlone(seat) && !(phase == Phase.NIGHT && game.isWolf(seat) && waited.any { game.isWolf(it) && !playsAlone(it) })
        } ?: return null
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
        // The dead who still have something to choose do not know more than before.
        val dead = seat >= 0 && game.dead[seat]
        val waited = game.waited
        val active = seat in waited
        val all = over || (dead && game.phase != Phase.HUNTER && game.phase != Phase.SUCCESSOR)
        fun known(other: Int) = all || other == seat || game.dead[other] || (role == Role.WOLF && game.isWolf(other))
        return mapOf(
            "phase" to if (over) "RESULT" else game.phase.name,
            "seats" to seats,
            "seat" to seat.takeIf { it >= 0 },
            "night" to game.night,
            "roles" to seats.indices.map { if (known(it)) game.roles[it].name else null },
            "dead" to game.dead.toList(),
            "allRoles" to game.roles.sorted().map { it.name },
            "deaths" to if (game.phase in listOf(Phase.ROLES, Phase.CUPID, Phase.WITCH)) emptyList() else game.deaths,
            "sheriff" to game.sheriff.takeIf { it >= 0 },
            "lovers" to if (all || seat in game.lovers || (role == Role.CUPID)) game.lovers.toList() else emptyList(),
            "seen" to if (role == Role.SEER) game.seen.entries.map { listOf(it.key, it.value.name) } else emptyList(),
            "accused" to accused.entries.map { listOf(it.key, it.value) },
            // Votes are public, but at night only the wolves see the choices of their pack.
            "choices" to game.choices.filter { (chooser, _) ->
                game.phase == Phase.VOTE || game.phase == Phase.ELECTION ||
                    (game.phase == Phase.NIGHT && (chooser == seat || (role == Role.WOLF && game.isWolf(chooser))))
            }.entries.map { listOf(it.key, it.value) },
            "lastVote" to game.lastVote.entries.map { listOf(it.key, it.value) },
            "waiting" to waited.size,
            "waitingFor" to if (game.phase in listOf(Phase.CUPID, Phase.NIGHT, Phase.WITCH)) emptyList() else waited,
            "victim" to game.victim.takeIf { active && game.phase == Phase.WITCH && it >= 0 },
            "healed" to if (role == Role.WITCH) game.healed else null,
            "poisoned" to if (role == Role.WITCH) game.poisoned else null,
            "won" to game.winner,
            "targets" to if (active) game.targets(seat) else emptyList(),
            "actions" to if (active) listOf(game.phase.name) else null,
        )
    }
}
