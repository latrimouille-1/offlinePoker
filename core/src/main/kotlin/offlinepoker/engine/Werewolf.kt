package offlinepoker.engine

import java.util.Random

enum class Role { WOLF, SEER, WITCH, HUNTER, VILLAGER }

/** The village and its wolves. Everybody chooses someone at night, so that nobody can tell who has a role. */
class Werewolf(val players: Int, private val random: Random, roles: List<Role> = rolesFor(players).shuffled(random)) {
    enum class Phase { ROLES, NIGHT, WITCH, DAY, VOTE, HUNTER, OVER }

    val roles = roles.toList()
    val dead = BooleanArray(players)
    var phase = Phase.ROLES
        private set
    var night = 0
        private set

    /** What each player has chosen in this phase. -1 means nobody. */
    val choices = mutableMapOf<Int, Int>()

    /** Who the wolves attack, for the witch to know. */
    var victim = -1
        private set
    var healed = false
        private set
    var poisoned = false
        private set

    /** What the seer has found out, by player. */
    val seen = mutableMapOf<Int, Boolean>()

    /** Deaths of the last night or vote. */
    var deaths = emptyList<Int>()
        private set

    /** The last vote, by voter. */
    var lastVote = emptyMap<Int, Int>()
        private set
    var hunter = -1
        private set
    private var dayFollows = false
    var wolvesWin = false
        private set

    val alive get() = (0 until players).filter { !dead[it] }
    fun isWolf(player: Int) = roles[player] == Role.WOLF

    /** Those who still have to do something. */
    val waited: List<Int>
        get() = when (phase) {
            Phase.ROLES, Phase.NIGHT, Phase.VOTE, Phase.DAY -> alive.filter { it !in choices }
            Phase.WITCH -> alive.filter { roles[it] == Role.WITCH }
            Phase.HUNTER -> listOf(hunter)
            Phase.OVER -> emptyList()
        }

    /** Says that one is ready, in the phases where there is nothing to choose. */
    fun ready(player: Int) {
        if ((phase != Phase.ROLES && phase != Phase.DAY) || player !in waited) illegal()
        choices[player] = -1
        if (waited.isNotEmpty()) return
        if (phase == Phase.ROLES) startNight() else startVote()
    }

    fun startVote() {
        if (phase != Phase.DAY) illegal()
        choices.clear()
        phase = Phase.VOTE
    }

    private fun startNight() {
        choices.clear()
        night++
        victim = -1
        phase = Phase.NIGHT
    }

    fun choose(player: Int, target: Int) {
        if (player !in waited || (target != -1 && (target !in 0 until players || dead[target]))) illegal()
        when (phase) {
            Phase.NIGHT -> {
                if (target == -1 || target == player || (isWolf(player) && isWolf(target))) illegal()
                choices[player] = target
                if (roles[player] == Role.SEER) seen[target] = isWolf(target)
                if (waited.isEmpty()) endNight()
            }
            Phase.VOTE -> {
                if (target == player) illegal()
                choices[player] = target
                if (waited.isEmpty()) endVote()
            }
            Phase.HUNTER -> {
                hunter = -1
                if (target >= 0) {
                    deaths = listOf(target)
                    dead[target] = true
                } else deaths = emptyList()
                goOn()
            }
            else -> illegal()
        }
    }

    private fun endNight() {
        victim = mostChosen(choices.filterKeys(::isWolf).values) ?: choices.filterKeys(::isWolf).values.random(random)
        val witch = alive.any { roles[it] == Role.WITCH }
        if (witch && !(healed && poisoned)) phase = Phase.WITCH else dawn(listOf(victim))
    }

    /** The witch heals the victim, or not, and poisons [target], or nobody if it is -1. */
    fun brew(player: Int, heal: Boolean, target: Int) {
        if (phase != Phase.WITCH || player !in waited || (heal && healed)) illegal()
        if (target != -1 && (poisoned || target !in alive || target == player)) illegal()
        if (heal) healed = true
        if (target >= 0) poisoned = true
        dawn(listOfNotNull(victim.takeIf { !heal }, target.takeIf { it >= 0 }).distinct())
    }

    private fun dawn(victims: List<Int>) {
        deaths = victims
        dayFollows = true
        bury()
    }

    private fun endVote() {
        lastVote = choices.toMap()
        val target = mostChosen(choices.values.filter { it >= 0 })
        // The village only condemns someone with more votes than anybody else, and than abstentions.
        val condemned = target?.takeIf { choices.values.count { vote -> vote == it } > choices.values.count { vote -> vote == -1 } }
        deaths = listOfNotNull(condemned)
        dayFollows = false
        bury()
    }

    private fun bury() {
        choices.clear()
        for (player in deaths) dead[player] = true
        hunter = deaths.firstOrNull { roles[it] == Role.HUNTER } ?: -1
        if (hunter >= 0 && winner() == null) phase = Phase.HUNTER else goOn()
    }

    private fun goOn() {
        choices.clear()
        val winner = winner()
        when {
            winner != null -> {
                wolvesWin = winner
                phase = Phase.OVER
            }
            dayFollows -> phase = Phase.DAY
            else -> startNight()
        }
    }

    /** True if the wolves have won, false if the village has, and null if the game goes on. */
    private fun winner(): Boolean? {
        val wolves = alive.count(::isWolf)
        return if (wolves == 0) false else if (wolves * 2 >= alive.size) true else null
    }

    private fun mostChosen(targets: Collection<Int>): Int? {
        val counts = targets.groupingBy { it }.eachCount()
        val most = counts.values.maxOrNull() ?: return null
        return counts.filterValues { it == most }.keys.singleOrNull()
    }

    private fun illegal(): Nothing = throw IllegalMoveException("ILLEGAL_MOVE")

    companion object {
        fun rolesFor(players: Int): List<Role> {
            val wolves = if (players >= 7) 2 else 1
            val special = listOf(Role.SEER, Role.WITCH) + if (players >= 6) listOf(Role.HUNTER) else emptyList()
            return List(wolves) { Role.WOLF } + special + List(players - wolves - special.size) { Role.VILLAGER }
        }
    }
}

/** What someone at the table knows, which is all that a bot may use. */
class WerewolfView(
    val me: Int,
    val role: Role,
    val alive: List<Int>,
    /** The other wolves, for a wolf. */
    val pack: Set<Int>,
    val seen: Map<Int, Boolean>,
    /** Who the seer has accused in public. */
    val accused: Set<Int>,
    /** Votes already given today, which everyone sees. */
    val votes: Collection<Int>,
)

object WerewolfBot {
    fun nightTarget(view: WerewolfView, random: Random): Int {
        val others = view.alive - view.me - view.pack
        return (if (view.role == Role.SEER) others.filter { it !in view.seen }.ifEmpty { others } else others).random(random)
    }

    fun vote(view: WerewolfView, random: Random): Int {
        val others = view.alive - view.me - view.pack
        val known = others.filter { view.seen[it] == true }
        if (known.isNotEmpty()) return known.random(random)
        val accused = others.filter { it in view.accused }
        if (accused.isNotEmpty()) return accused.random(random)
        // Bots tend to follow, but never against someone they know to be innocent.
        val candidates = others.filter { view.seen[it] != false }.ifEmpty { others }
        val popular = view.votes.filter { it in candidates }
        return if (popular.isNotEmpty() && random.nextInt(3) > 0) popular.toList().random(random) else candidates.random(random)
    }
}

internal fun <T> Collection<T>.random(random: Random): T = elementAt(random.nextInt(size))
