package offlinepoker.server

import offlinepoker.engine.Bot
import offlinepoker.engine.IllegalMoveException

/** A refused request. The browser translates [code] into a message for the player. */
class GameException(val code: String) : Exception(code)

enum class GameType {
    POKER, BLACKJACK, ROULETTE, BACCARAT, SIC_BO, HORSES, PERUDO, TAROT, CHESS, ESTATES,
    YAMS, LUDO, CONNECT_FOUR, CHECKERS, REVERSI, BATTLESHIP,
    DRAWING, WEREWOLF, CATEGORIES,
    SEVEN, SEVEN_REVENGE,
    VALLEY, STARS, TOYS, HEROES, RUINS, HORDE,
    SNAKES, BOMBS, BLOCKS, LLAMAS, CRITTERS, SETTLERS,
}

/** Someone in the casino. */
class Member(
    val id: String,
    var token: String,
    val name: String,
    /** Chips owned. The tables only change it when a round ends, so that a round can be cancelled. */
    var stack: Int,
    var lastSeen: Long,
    /** Set for computer players only. The number picks the name shown by the browsers. */
    val botNumber: Int? = null,
    val bot: Bot? = null,
) {
    var rebuys = 0
    var pendingPolls = 0
    var shownConnected = true

    /** Set for someone who left in the middle of some games, and stays seated until its end. */
    var removed = false
    val isBot get() = bot != null

    /** Adds [net] chips, which may be negative. */
    fun receive(net: Long) {
        stack = (stack + net).coerceIn(0, Casino.MAX_STACK.toLong()).toInt()
    }
}

/** What a table may use of the casino. */
interface TableContext {
    val members: List<Member>
    val settings: Settings
    val random: java.security.SecureRandom
    fun now(): Long

    /** Wakes every phone up. To be called after each change. */
    fun changed()

    /** Outdates the taps made on the previous state of the game. To be called before [changed]. */
    fun newTurn()
    fun removeSeat(member: Member)

    /** Seats one more bot, or returns false if the casino is full. */
    fun addBot(): Boolean
}

typealias Params = (String) -> String?

/** Something to compute without blocking the phones. The result is applied if the turn is still the same. */
typealias Thought = () -> (() -> Unit)

/** The game being played. Every method is called with the casino's lock held. */
abstract class Table(protected val casino: TableContext) {
    /** The fewest chips needed to take part. Below that, a player may rebuy. */
    abstract val minimumStack: Int

    /** How the game that has just ended did, for the log of the evening, or null while it goes on. */
    open val outcome: Outcome? get() = null

    /** Plays for [member]. The casino has already refused outdated taps. */
    abstract fun act(member: Member, params: Params)

    open fun bet(member: Member, params: Params): Unit = throw GameException("WRONG_PHASE")

    /** Starts the next round. */
    abstract fun next()

    /** Starts the round without waiting for those who have not bet. */
    open fun launch(): Unit = throw GameException("WRONG_PHASE")

    /** Plays for someone who is away. */
    abstract fun skipTurn()

    /** Removes [member] from the round and from the casino. */
    abstract fun leave(member: Member)

    /**
     * Games that change all the time also have a fast channel. This number grows with each change, and the
     * phones wait for the next one.
     */
    open val frameNumber: Long get() = 0

    /** What changed on the fast channel since frame [since], for [viewer]. */
    open fun frame(viewer: Member?, since: Long): Map<String, Any?> = emptyMap()

    /** Something done on the fast channel. */
    open fun input(member: Member, params: Params): Unit = throw GameException("WRONG_PHASE")

    /** Called every [STEP_MS] milliseconds. */
    open fun step() = Unit

    /** Called a few times per second. */
    abstract fun tick(): Thought?

    abstract fun describe(viewer: Member?): Map<String, Any?>
    abstract fun describe(member: Member, viewer: Member?): Map<String, Any?>

    companion object {
        const val STEP_MS = 50L
    }

    protected fun legally(move: () -> Unit) = try {
        move()
    } catch (e: IllegalMoveException) {
        throw GameException(e.message!!)
    }

    protected fun botDelay(watched: Boolean = true) = if (watched) 450L + casino.random.nextInt(600) else 250L

    /** Bots that can no longer play come back when people may do so too. */
    protected fun refillBots() {
        if (!casino.settings.rebuysAllowed) return
        for (bot in casino.members.filter { it.isBot && it.stack < minimumStack }) {
            bot.receive(casino.settings.startingStack.toLong())
            bot.rebuys++
        }
    }
}
