package offlinepoker.server

import offlinepoker.engine.ActionType
import offlinepoker.engine.Bot
import offlinepoker.engine.BotLevel
import offlinepoker.engine.Card
import offlinepoker.engine.Hand
import offlinepoker.engine.HandEvaluator
import offlinepoker.engine.HandPlayer
import offlinepoker.engine.IllegalMoveException
import offlinepoker.engine.TurnView
import java.security.SecureRandom

/** A refused request. The browser translates [code] into a message for the player. */
class GameException(val code: String) : Exception(code)

data class Settings(
    val startingStack: Int = 1000,
    val smallBlind: Int = 10,
    /** Number of hands between two doublings of the blinds, or 0 to keep them constant. */
    val doubleBlindsEvery: Int = 0,
    val rebuysAllowed: Boolean = true,
    val botLevel: BotLevel = BotLevel.NORMAL,
)

enum class Phase { LOBBY, PLAYING, HAND_OVER, GAME_OVER }

/**
 * The table: who is seated, their chips, and the current hand. All public methods are thread-safe.
 *
 * Browsers follow the game by long polling: every change increments the version and wakes the
 * requests waiting in [awaitState].
 */
class GameRoom(
    private val hostKey: String,
    private val now: () -> Long = System::currentTimeMillis,
    private val newDeck: () -> List<Card> = { Card.fullDeck().shuffled(SecureRandom()) },
) {
    private class Member(
        val id: String,
        var token: String,
        val name: String,
        var stack: Int,
        var lastSeen: Long,
        /** Set for computer players only. The number picks the name shown by the browsers. */
        val botNumber: Int? = null,
        val bot: Bot? = null,
    ) {
        var pendingPolls = 0
        var shownConnected = true
        var removed = false
    }

    private val lock = Object()
    private val random = SecureRandom()
    private val members = mutableListOf<Member>()
    private var settings = Settings()
    private var phase = Phase.LOBBY
    private var hand: Hand? = null
    private var handNumber = 0
    private var dealerSeat = -1
    private var nextRunoutAt = 0L
    private var botActsAt = 0L
    private var nextMemberId = 1

    // Starting from the clock keeps versions from a previous run of the app from matching.
    private var version = now()

    fun isHost(key: String?) = key == hostKey

    // ---- Seats ----

    /** Seats a player and returns their secret token. */
    fun join(rawName: String): String = synchronized(lock) {
        val name = rawName.filter { !it.isISOControl() }.trim().take(MAX_NAME_LENGTH)
        if (name.isEmpty()) throw GameException("NAME_REQUIRED")
        val existing = members.firstOrNull { it.name.equals(name, ignoreCase = true) }
        if (existing != null) {
            // A player whose browser lost its token gets their seat back by giving the same name.
            if (existing.removed || isConnected(existing)) throw GameException("NAME_TAKEN")
            existing.token = newToken()
            existing.lastSeen = now()
            changed()
            return existing.token
        }
        if (members.size >= MAX_PLAYERS) {
            // Before the game, bots give up their seats to people.
            val bot = members.lastOrNull { it.bot != null }
            if (phase != Phase.LOBBY || bot == null) throw GameException("TABLE_FULL")
            removeSeat(bot)
        }
        val member = Member("p${nextMemberId++}", newToken(), name, settings.startingStack, now())
        members += member
        changed()
        member.token
    }

    fun rebuy(token: String?) = synchronized(lock) {
        val member = memberFor(token)
        if (phase != Phase.HAND_OVER || !settings.rebuysAllowed || member.stack > 0) throw GameException("WRONG_PHASE")
        member.stack = settings.startingStack
        changed()
    }

    // ---- Playing ----

    /** [turn] is the version the player was looking at, so that a late double tap is never replayed. */
    fun act(token: String?, type: ActionType, raiseTo: Int, turn: Long) = synchronized(lock) {
        play(memberFor(token).id, type, raiseTo, turn)
    }

    fun nextHand(token: String?) = synchronized(lock) {
        memberFor(token)
        if (phase != Phase.HAND_OVER) throw GameException("WRONG_PHASE")
        startHand()
    }

    // ---- Host controls ----

    /** Seats up to [count] computer players, as long as there are free seats. */
    fun addBots(count: Int) = synchronized(lock) {
        if (members.size >= MAX_PLAYERS) throw GameException("TABLE_FULL")
        repeat(minOf(count, MAX_PLAYERS - members.size)) {
            val number = (0 until MAX_PLAYERS).first { number -> members.none { it.botNumber == number } }
            members += Member(
                "p${nextMemberId++}", newToken(), "bot-$number", settings.startingStack, now(),
                number, Bot(aggression = random.nextDouble()),
            )
        }
        changed()
    }

    fun startGame(newSettings: Settings) = synchronized(lock) {
        if (phase != Phase.LOBBY) throw GameException("WRONG_PHASE")
        val valid = newSettings.smallBlind in 1..100_000 &&
            newSettings.startingStack in newSettings.smallBlind * 4..1_000_000 &&
            newSettings.doubleBlindsEvery in 0..1000
        if (!valid) throw GameException("INVALID_SETTINGS")
        if (members.size < 2) throw GameException("NOT_ENOUGH_PLAYERS")
        settings = newSettings
        members.forEach { it.stack = newSettings.startingStack }
        handNumber = 0
        dealerSeat = random.nextInt(members.size)
        startHand()
    }

    fun backToLobby() = synchronized(lock) {
        hand = null
        phase = Phase.LOBBY
        members.removeAll { it.removed }
        members.forEach { it.stack = settings.startingStack }
        changed()
    }

    /** Checks if possible, otherwise folds, on behalf of a player who is away. */
    fun skipTurn(turn: Long) = synchronized(lock) {
        val current = hand ?: throw GameException("WRONG_PHASE")
        val actor = current.actor ?: throw GameException("WRONG_PHASE")
        play(actor.id, if (current.legalActions()!!.canCheck) ActionType.CHECK else ActionType.FOLD, 0, turn)
    }

    fun kick(memberId: String) = synchronized(lock) {
        val member = members.firstOrNull { it.id == memberId && !it.removed } ?: throw GameException("UNKNOWN_PLAYER")
        member.token = newToken()
        val current = hand
        if (phase == Phase.PLAYING && current != null && current.players.any { it.id == memberId }) {
            // The seat stays until the end of the hand, because its bets are still in the pot.
            member.removed = true
            turnVersion = version + 1
            current.forceFold(memberId)
            afterMove(current)
        } else {
            removeSeat(member)
            changed()
        }
    }

    // ---- State ----

    /** Waits until the state differs from [since] or [timeoutMs] elapses, then describes it. */
    fun awaitState(token: String?, hostKey: String?, since: Long, timeoutMs: Long): Map<String, Any?> =
        synchronized(lock) {
            val member = members.firstOrNull { it.token == token }
            member?.let {
                it.pendingPolls++
                it.lastSeen = now()
                refreshConnections()
            }
            try {
                val deadline = System.nanoTime() + timeoutMs * 1_000_000
                while (version == since) {
                    val left = (deadline - System.nanoTime()) / 1_000_000
                    if (left <= 0) break
                    lock.wait(left)
                }
            } finally {
                member?.let {
                    it.pendingPolls--
                    it.lastSeen = now()
                }
            }
            describe(members.firstOrNull { it.token == token }, isHost(hostKey))
        }

    /** To be called a few times per second: plays for the bots, reveals all-in boards and notices disconnections. */
    fun tick() {
        synchronized(lock) {
            refreshConnections()
            val current = hand
            if (current != null && current.awaitingRunout && now() >= nextRunoutAt) {
                current.advanceRunout()
                afterMove(current)
            }
        }
        playBotTurn()
    }

    private fun playBotTurn() {
        val bot: Bot
        val view: TurnView
        val turn: Long
        val level: BotLevel
        val id: String
        synchronized(lock) {
            val current = hand ?: return
            val actor = current.actor ?: return
            bot = members.first { it.id == actor.id }.bot ?: return
            if (now() < botActsAt) return
            view = TurnView.of(current)
            turn = turnVersion
            level = settings.botLevel
            id = actor.id
        }
        // Thinking takes a moment on a phone, so the lock is not held meanwhile.
        val move = bot.decide(view, level)
        synchronized(lock) {
            // The host may have removed the bot or stopped the game while it was thinking.
            if (phase == Phase.PLAYING && turn == turnVersion) play(id, move.type, move.raiseTo, turn)
        }
    }

    // ---- Internals, called with the lock held ----

    /** Version at which the current player's turn began. */
    private var turnVersion = 0L

    private fun play(playerId: String, type: ActionType, raiseTo: Int, turn: Long) {
        val current = hand
        if (phase != Phase.PLAYING || current == null) throw GameException("WRONG_PHASE")
        if (turn != turnVersion) throw GameException("NOT_YOUR_TURN")
        try {
            current.act(playerId, type, raiseTo)
        } catch (e: IllegalMoveException) {
            throw GameException(e.message!!)
        }
        turnVersion = version + 1
        afterMove(current)
    }

    private fun startHand() {
        if (settings.rebuysAllowed) {
            members.filter { it.bot != null && it.stack == 0 }.forEach { it.stack = settings.startingStack }
        }
        val seated = members.filter { it.stack > 0 }
        if (seated.size < 2) throw GameException("NOT_ENOUGH_PLAYERS")
        do dealerSeat = (dealerSeat + 1) % members.size while (members[dealerSeat].stack == 0)
        handNumber++
        val smallBlind = smallBlindFor(handNumber)
        val newHand = Hand(
            seats = seated.map { it.id to it.stack },
            dealerIndex = seated.indexOf(members[dealerSeat]),
            smallBlind = smallBlind,
            bigBlind = smallBlind * 2,
            deck = newDeck(),
        )
        hand = newHand
        phase = Phase.PLAYING
        turnVersion = version + 1
        afterMove(newHand)
    }

    private fun smallBlindFor(number: Int): Int {
        if (settings.doubleBlindsEvery == 0) return settings.smallBlind
        val doublings = ((number - 1) / settings.doubleBlindsEvery).coerceAtMost(10)
        return settings.smallBlind shl doublings
    }

    private fun afterMove(current: Hand) {
        if (current.actor?.id?.let(::isBot) == true) {
            // Bots take their time while people are playing, and finish quickly once they have folded.
            val watched = current.players.any { !it.folded && !isBot(it.id) }
            botActsAt = now() + if (watched) 450 + random.nextInt(600) else 250
        }
        if (current.awaitingRunout) nextRunoutAt = now() + RUNOUT_DELAY_MS
        if (current.finished) {
            for (player in current.players) members.first { it.id == player.id }.stack = player.stack
            members.filter { it.removed }.forEach(::removeSeat)
            val survivors = members.filter { it.stack > 0 }
            val gameEnded = !settings.rebuysAllowed && (survivors.size < 2 || survivors.all { it.bot != null })
            phase = if (gameEnded) Phase.GAME_OVER else Phase.HAND_OVER
        }
        changed()
    }

    private fun isBot(id: String) = members.any { it.id == id && it.bot != null }

    private fun removeSeat(member: Member) {
        val seat = members.indexOf(member)
        members.removeAt(seat)
        if (seat <= dealerSeat) dealerSeat--
    }

    private fun memberFor(token: String?) =
        members.firstOrNull { it.token == token } ?: throw GameException("UNKNOWN_PLAYER")

    private fun newToken() = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }

    private fun isConnected(member: Member) =
        member.bot != null || member.pendingPolls > 0 || now() - member.lastSeen < DISCONNECTED_AFTER_MS

    private fun refreshConnections() {
        val stale = members.filter { it.shownConnected != isConnected(it) }
        if (stale.isEmpty()) return
        stale.forEach { it.shownConnected = !it.shownConnected }
        changed()
    }

    private fun changed() {
        version++
        lock.notifyAll()
    }

    private fun describe(viewer: Member?, isHost: Boolean): Map<String, Any?> {
        val current = hand
        val smallBlind = current?.smallBlind ?: settings.smallBlind
        return mapOf(
            "version" to version,
            "turn" to turnVersion,
            "phase" to phase,
            "isHost" to isHost,
            "you" to viewer?.id,
            "handNumber" to handNumber,
            "smallBlind" to smallBlind,
            "bigBlind" to smallBlind * 2,
            "rebuysAllowed" to settings.rebuysAllowed,
            "board" to current?.board.orEmpty().map { it.toString() },
            "street" to current?.street,
            "pot" to (current?.potTotal ?: 0),
            "currentBet" to (current?.currentBet ?: 0),
            "actor" to current?.actor?.id,
            "runout" to (current?.awaitingRunout ?: false),
            "revealed" to (current?.cardsRevealed ?: false),
            "pots" to current?.pots.orEmpty().map { mapOf("amount" to it.amount, "winners" to it.winners) },
            "players" to members.map { describe(it, viewer, current) },
            "actions" to current?.takeIf { viewer != null && it.actor?.id == viewer.id }?.legalActions()?.let {
                mapOf(
                    "canCheck" to it.canCheck,
                    "callAmount" to it.callAmount,
                    "canRaise" to it.canRaise,
                    "minRaiseTo" to it.minRaiseTo,
                    "maxRaiseTo" to it.maxRaiseTo,
                )
            },
        )
    }

    private fun describe(member: Member, viewer: Member?, current: Hand?): Map<String, Any?> {
        val seat: HandPlayer? = current?.players?.firstOrNull { it.id == member.id }
        // Never send a player cards that they are not allowed to see.
        val visible = seat != null &&
            (member === viewer || (current.cardsRevealed && !seat.folded))
        return mapOf(
            "id" to member.id,
            "name" to member.name,
            "bot" to member.botNumber,
            "connected" to member.shownConnected,
            "stack" to if (phase == Phase.PLAYING && seat != null) seat.stack else member.stack,
            "inHand" to (seat != null),
            "dealer" to (seat != null && current.players[current.dealerIndex] === seat),
            "bet" to (seat?.bet ?: 0),
            "folded" to (seat?.folded ?: false),
            "allIn" to (seat?.allIn ?: false),
            "lastAction" to seat?.lastAction,
            "won" to (seat?.won ?: 0),
            "cards" to if (visible) seat!!.holeCards.map { it.toString() } else null,
            "value" to if (visible) {
                HandEvaluator.evaluate(seat!!.holeCards + current!!.board)
                    .let { mapOf("category" to it.category, "ranks" to it.ranks) }
            } else null,
        )
    }

    companion object {
        const val MAX_PLAYERS = 8
        const val MAX_NAME_LENGTH = 12
        const val RUNOUT_DELAY_MS = 1800L
        const val DISCONNECTED_AFTER_MS = 6000L
    }
}
