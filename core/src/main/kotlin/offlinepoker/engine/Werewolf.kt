package offlinepoker.engine

import java.util.Random

enum class Role { WOLF, SEER, WITCH, HUNTER, CUPID, VILLAGER }

/** The village and its wolves. Everybody chooses someone at night, so that nobody can tell who has a role. */
class Werewolf(val players: Int, roles: List<Role>) {
    enum class Phase { ROLES, CUPID, NIGHT, WITCH, HUNTER, SUCCESSOR, ELECTION, DAY, VOTE, OVER }
    enum class Winner { WOLVES, VILLAGE, LOVERS, NOBODY }

    val roles = roles.toList()
    val dead = BooleanArray(players)
    var phase = Phase.ROLES
        private set
    var night = 0
        private set

    /** What each player has chosen in this phase. -1 means nobody. */
    val choices = mutableMapOf<Int, Int>()

    /** Who the wolves attack, for the witch to know. -1 if they did not agree. */
    var victim = -1
        private set
    var healed = false
        private set
    var poisoned = false
        private set

    /** What the seer has found out, by player. */
    val seen = mutableMapOf<Int, Role>()

    /** The two lovers, or nobody. */
    var lovers = emptySet<Int>()
        private set

    /** Settles the ties of the village. -1 before the election. */
    var sheriff = -1
        private set

    /** Deaths since the last night or vote began, in order. */
    var deaths = emptyList<Int>()
        private set

    /** The last vote, by voter. */
    var lastVote = emptyMap<Int, Int>()
        private set
    private var hunterToShoot = -1
    private var dayFollows = false
    var winner: Winner? = null
        private set

    val alive get() = (0 until players).filter { !dead[it] }
    fun isWolf(player: Int) = roles[player] == Role.WOLF
    fun loverOf(player: Int) = if (player in lovers) lovers.first { it != player } else -1

    /** Those who still have to do something. The hunter and the sheriff do it once dead. */
    val waited: List<Int>
        get() = when (phase) {
            Phase.ROLES, Phase.NIGHT, Phase.ELECTION, Phase.VOTE, Phase.DAY -> alive.filter { it !in choices }
            Phase.CUPID -> alive.filter { roles[it] == Role.CUPID }
            Phase.WITCH -> alive.filter { roles[it] == Role.WITCH }
            Phase.HUNTER -> listOf(hunterToShoot)
            Phase.SUCCESSOR -> listOf(sheriff)
            Phase.OVER -> emptyList()
        }

    /** Those whom [player] may choose now. One never harms one's lover, nor a wolf its pack. */
    fun targets(player: Int): List<Int> = when {
        player !in waited -> emptyList()
        phase == Phase.CUPID -> alive
        phase == Phase.NIGHT -> alive.filter { it != player && !(isWolf(player) && (isWolf(it) || it == loverOf(player))) }
        phase == Phase.VOTE -> alive.filter { it != player && it != loverOf(player) }
        phase == Phase.WITCH -> if (poisoned) emptyList() else alive - player
        phase in listOf(Phase.ELECTION, Phase.HUNTER, Phase.SUCCESSOR) -> alive - player
        else -> emptyList()
    }

    /** Says that one is ready, in the phases where there is nothing to choose. */
    fun ready(player: Int) {
        if ((phase != Phase.ROLES && phase != Phase.DAY) || player !in waited) illegal()
        choices[player] = -1
        if (waited.isNotEmpty()) return
        when {
            phase == Phase.DAY -> startVote()
            Role.CUPID in roles -> phase = Phase.CUPID
            else -> startNight()
        }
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

    /** Cupid makes two people fall in love, and may be one of them. */
    fun join(player: Int, one: Int, two: Int) {
        if (phase != Phase.CUPID || player !in waited || one == two || one !in alive || two !in alive) illegal()
        lovers = setOf(one, two)
        startNight()
    }

    fun choose(player: Int, target: Int) {
        val targets = targets(player)
        // Nobody may abstain, except a wolf who has only its lover left to eat.
        if (player !in waited || (target !in targets && (target != -1 || targets.isNotEmpty()))) illegal()
        when (phase) {
            Phase.NIGHT -> {
                choices[player] = target
                if (roles[player] == Role.SEER) seen[target] = roles[target]
                if (waited.isEmpty()) endNight()
            }
            Phase.ELECTION -> {
                choices[player] = target
                if (waited.isEmpty()) endElection()
            }
            Phase.VOTE -> {
                choices[player] = target
                if (waited.isEmpty()) endVote()
            }
            Phase.HUNTER -> {
                hunterToShoot = -1
                kill(listOf(target))
                goOn()
            }
            Phase.SUCCESSOR -> {
                sheriff = target
                goOn()
            }
            else -> illegal()
        }
    }

    private fun endNight() {
        // Wolves who do not agree eat nobody.
        victim = choices.filterKeys(::isWolf).values.toSet().singleOrNull() ?: -1
        val witch = alive.any { roles[it] == Role.WITCH }
        if (witch && !(healed && poisoned)) phase = Phase.WITCH else dawn(listOf(victim))
    }

    /** The witch heals the victim, or not, and poisons [target], or nobody if it is -1. */
    fun brew(player: Int, heal: Boolean, target: Int) {
        if (phase != Phase.WITCH || player !in waited || (heal && (healed || victim < 0))) illegal()
        if (target != -1 && target !in targets(player)) illegal()
        if (heal) healed = true
        if (target >= 0) poisoned = true
        dawn(listOf(if (heal) -1 else victim, target))
    }

    private fun dawn(victims: List<Int>) {
        deaths = emptyList()
        dayFollows = true
        kill(victims)
        goOn()
    }

    /** The one with the most votes. In case of a tie, the sheriff is right if they voted for one of the tied. */
    private fun endVote() {
        lastVote = choices.toMap()
        val tied = mostChosen(choices.values)
        val condemned = tied.singleOrNull() ?: lastVote[sheriff]?.takeIf { it in tied } ?: -1
        deaths = emptyList()
        dayFollows = false
        kill(listOf(condemned))
        goOn()
    }

    private fun endElection() {
        val tied = mostChosen(choices.values)
        // Votes are given one after the other: in case of a tie, the first one to be chosen wins.
        sheriff = choices.values.first { it in tied }
        choices.clear()
        phase = Phase.DAY
    }

    /** Buries people, and the lovers who die of grief. */
    private fun kill(victims: List<Int>) {
        for (player in victims) {
            if (player < 0 || dead[player]) continue
            dead[player] = true
            deaths = deaths + player
            if (roles[player] == Role.HUNTER) hunterToShoot = player
            kill(listOf(loverOf(player)))
        }
    }

    /** What the last deaths lead to, until the next day or night. */
    private fun goOn() {
        choices.clear()
        val result = result()
        when {
            // The hunter may still change a victory of the wolves.
            hunterToShoot >= 0 && alive.isNotEmpty() && (result == null || result == Winner.WOLVES) -> phase = Phase.HUNTER
            result != null -> {
                winner = result
                phase = Phase.OVER
            }
            sheriff >= 0 && dead[sheriff] -> phase = Phase.SUCCESSOR
            dayFollows && sheriff < 0 -> phase = Phase.ELECTION
            dayFollows -> phase = Phase.DAY
            else -> startNight()
        }
    }

    private fun result(): Winner? {
        val alive = alive
        return when {
            alive.isEmpty() -> Winner.NOBODY
            alive.toSet() == lovers -> Winner.LOVERS
            alive.none(::isWolf) -> Winner.VILLAGE
            alive.all(::isWolf) -> Winner.WOLVES
            else -> null
        }
    }

    private fun mostChosen(targets: Collection<Int>): Set<Int> {
        val counts = targets.groupingBy { it }.eachCount()
        return counts.filterValues { it == counts.values.max() }.keys
    }

    private fun illegal(): Nothing = throw IllegalMoveException("ILLEGAL_MOVE")

    companion object {
        /** At most a quarter of wolves, and the roles in the order of their importance. */
        fun rolesFor(players: Int): List<Role> {
            val wolves = maxOf(1, players / 4)
            val special = listOf(Role.SEER, Role.WITCH, Role.HUNTER, Role.CUPID).take(maxOf(2, players - 4))
            return List(wolves) { Role.WOLF } + special + List(players - wolves - special.size) { Role.VILLAGER }
        }
    }
}

/** What someone at the table knows, which is all that a bot may use. */
class WerewolfView(
    val me: Int,
    val role: Role,
    val alive: List<Int>,
    /** Those who may be chosen now. */
    val targets: List<Int>,
    /** The wolves, for a wolf. */
    val pack: Set<Int>,
    /** What the rest of the pack has chosen this night, for a wolf. */
    val packChoices: Collection<Int>,
    val lover: Int,
    val seen: Map<Int, Role>,
    /** Who the seer has accused in public. */
    val accused: Set<Int>,
    /** Votes already given today, which everyone sees. */
    val votes: Collection<Int>,
)

object WerewolfBot {
    fun nightTarget(view: WerewolfView, random: Random): Int {
        if (view.targets.isEmpty()) return -1
        view.packChoices.firstOrNull { it in view.targets }?.let { return it }
        return (if (view.role == Role.SEER) view.targets.filter { it !in view.seen }.ifEmpty { view.targets } else view.targets).random(random)
    }

    /** Someone to get rid of. */
    fun vote(view: WerewolfView, random: Random): Int {
        val others = (view.targets - view.pack).ifEmpty { view.targets }.let { all -> (all - view.lover).ifEmpty { all } }
        val known = others.filter { view.seen[it] == Role.WOLF }
        if (known.isNotEmpty()) return known.random(random)
        val accused = others.filter { it in view.accused }
        if (accused.isNotEmpty()) return accused.random(random)
        // Bots tend to follow, but never against someone they know to be innocent.
        val candidates = others.filter { it !in view.seen }.ifEmpty { others }
        val popular = view.votes.filter { it in candidates }
        return if (popular.isNotEmpty() && random.nextInt(3) > 0) popular.toList().random(random) else candidates.random(random)
    }

    /** Someone to trust as sheriff. */
    fun friend(view: WerewolfView, random: Random): Int {
        if (view.lover in view.targets) return view.lover
        val candidates = view.targets.filter { it !in view.accused && view.seen[it] != Role.WOLF }.ifEmpty { view.targets }
        return candidates.filter { it in view.pack || it in view.seen }.ifEmpty { candidates }.random(random)
    }
}

internal fun <T> Collection<T>.random(random: Random): T = elementAt(random.nextInt(size))

internal fun <T> Collection<T>.randomOrNull(random: java.util.Random): T? = if (isEmpty()) null else random(random)
