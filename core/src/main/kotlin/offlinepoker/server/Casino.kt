package offlinepoker.server

import offlinepoker.engine.BlackjackRound
import offlinepoker.engine.Bot
import offlinepoker.engine.BotLevel
import offlinepoker.engine.Card
import offlinepoker.engine.Checkers
import offlinepoker.engine.ConnectFour
import offlinepoker.engine.Reversi
import offlinepoker.engine.Tarot
import java.security.SecureRandom

data class Settings(
    val startingStack: Int = 1000,
    /** The small blind at poker, and the smallest bet in the other games. */
    val smallBlind: Int = 10,
    /** Number of poker hands between two doublings of the blinds, or 0 to keep them constant. */
    val doubleBlindsEvery: Int = 0,
    val rebuysAllowed: Boolean = true,
    /** Dice of each player at the start of a game of perudo. */
    val perudoDice: Int = 5,
    val tarotPlayers: Int = 4,
    /** Rounds of the property game before the richest wins, or 0 to play until only one is left. */
    val estatesRounds: Int = 30,
    val botLevel: BotLevel = BotLevel.NORMAL,
)

/**
 * The people, their chips, and the table where they all play. All public methods are thread-safe.
 *
 * Everyone first gathers in the lobby. The host then opens the casino, and leads the group from the
 * hall to a table and back. Chips follow the players from game to game.
 *
 * Browsers follow the game by long polling: every change increments the version and wakes the
 * requests waiting in [awaitState].
 */
class Casino(
    private val hostKey: String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newDeck: () -> List<Card> = { Card.fullDeck().shuffled(SecureRandom()) },
    private val newShoe: () -> List<Card> = { BlackjackRound.shoe().shuffled(SecureRandom()) },
    private val spin: () -> Int = { SecureRandom().nextInt(37) },
    private val rollDie: () -> Int = { SecureRandom().nextInt(6) + 1 },
    private val newTarotDeck: () -> List<Int> = { Tarot.deck.shuffled(SecureRandom()) },
) {
    private val lock = Object()
    private val members = mutableListOf<Member>()
    private var settings = Settings()
    private var open = false
    private var game: GameType? = null
    private var table: Table? = null
    private var nextMemberId = 1

    /** Tells the tables apart, since frames may arrive after the game has changed. */
    private var tableNumber = 0

    // Starting from the clock keeps versions from a previous run of the app from matching.
    private var version = clock()

    /** Version at which the current turn began. */
    private var turnVersion = 0L

    private val context = object : TableContext {
        override val members: List<Member> get() = this@Casino.members
        override val settings get() = this@Casino.settings
        override val random = SecureRandom()
        override fun now() = clock()
        override fun changed() = this@Casino.changed()
        override fun newTurn() {
            turnVersion = version + 1
        }

        override fun removeSeat(member: Member) {
            this@Casino.members.remove(member)
        }

        override fun addBot() = this@Casino.addBot()
    }

    private val tarotSheet = TarotSheet()

    /** Tarot keeps its own sheet, but the log also tells who won each time. */
    private val log = SessionLog(clock)

    /** Whether the game that has just ended is already in the log. */
    private var logged = false

    /** Chips or points of everyone when they sat down at the table. */
    private var before = emptyMap<Member, Int>()

    private fun wealth(member: Member) =
        if (game == GameType.TAROT) tarotSheet.points(member) else member.stack - settings.startingStack * member.rebuys

    fun isHost(key: String?) = key == hostKey

    // ---- People ----

    /** Lets a player in and returns their secret token. */
    fun join(rawName: String): String = synchronized(lock) {
        val name = rawName.filter { !it.isISOControl() }.trim().take(MAX_NAME_LENGTH)
        if (name.isEmpty()) throw GameException("NAME_REQUIRED")
        val existing = members.firstOrNull { it.name.equals(name, ignoreCase = true) }
        if (existing != null) {
            // A player whose browser lost its token gets their seat back by giving the same name.
            if (existing.removed || isConnected(existing)) throw GameException("NAME_TAKEN")
            existing.token = newToken()
            existing.lastSeen = clock()
            changed()
            return existing.token
        }
        if (members.size >= MAX_PLAYERS) {
            // Between games, bots give up their seats to people.
            val bot = members.lastOrNull { it.isBot }
            if (table != null || bot == null) throw GameException("TABLE_FULL")
            members.remove(bot)
        }
        val member = Member("p${nextMemberId++}", newToken(), name, settings.startingStack, clock())
        members += member
        changed()
        member.token
    }

    fun rebuy(token: String?) = synchronized(lock) {
        val member = memberFor(token)
        // Tables only take the chips at the end of a round: here, the player has really lost them all.
        if (!canRebuy(member)) throw GameException("WRONG_PHASE")
        member.receive(settings.startingStack.toLong())
        member.rebuys++
        changed()
    }

    // ---- Playing ----

    /** The "turn" parameter is the one the player was looking at, so that a late tap is never replayed. */
    fun act(token: String?, params: Params) = synchronized(lock) {
        val member = memberFor(token)
        checkTurn(params)
        currentTable().act(member, params)
    }

    fun bet(token: String?, params: Params) = synchronized(lock) {
        val member = memberFor(token)
        checkTurn(params)
        currentTable().bet(member, params)
    }

    fun next(token: String?) = synchronized(lock) {
        memberFor(token)
        currentTable().next()
    }

    // ---- Host controls ----

    /** Seats up to [count] computer players, as long as there are free seats. */
    fun addBots(count: Int) = synchronized(lock) {
        if (members.size >= MAX_PLAYERS) throw GameException("TABLE_FULL")
        repeat(count.coerceAtMost(MAX_PLAYERS)) { addBot() }
        changed()
    }

    /** Gives everyone their chips and leads them to the hall. */
    fun openCasino(newSettings: Settings) = synchronized(lock) {
        if (open) throw GameException("WRONG_PHASE")
        val valid = newSettings.smallBlind in 1..100_000 &&
            newSettings.startingStack in newSettings.smallBlind * 4..1_000_000 &&
            newSettings.doubleBlindsEvery in 0..1000 && newSettings.perudoDice in 1..6
        if (!valid) throw GameException("INVALID_SETTINGS")
        settings = newSettings
        resetChips()
        open = true
        changed()
    }

    /** Leads everyone to a game. Its own options are in [params], and keep their last value when absent. */
    fun openTable(newGame: GameType, params: Params = { null }) = synchronized(lock) {
        if (!open || table != null) throw GameException("WRONG_PHASE")
        fun option(name: String, current: Int, allowed: IntRange): Int {
            val value = (params(name) ?: return current).toIntOrNull()
            return value?.takeIf { it in allowed } ?: throw GameException("INVALID_SETTINGS")
        }
        settings = settings.copy(
            doubleBlindsEvery = option("doubleBlindsEvery", settings.doubleBlindsEvery, 0..1000),
            perudoDice = option("perudoDice", settings.perudoDice, 1..6),
            tarotPlayers = option("tarotPlayers", settings.tarotPlayers, 3..5),
            estatesRounds = option("estatesRounds", settings.estatesRounds, 0..200),
        )
        table = when (newGame) {
            GameType.POKER -> {
                if (!PokerTable.enoughPlayers(context)) throw GameException("NOT_ENOUGH_PLAYERS")
                PokerTable(context, newDeck)
            }
            GameType.BLACKJACK -> BlackjackTable(context, newShoe)
            GameType.ROULETTE -> RouletteTable(context, spin)
            GameType.BACCARAT -> BaccaratTable(context, newShoe)
            GameType.SIC_BO -> SicBoTable(context, rollDie)
            GameType.HORSES -> HorseTable(context)
            GameType.TAROT -> {
                if (option("tarotReset", 0, 0..1) == 1) tarotSheet.clear()
                TarotTable(context, tarotSheet, newTarotDeck)
            }
            GameType.CHESS -> ChessTable(context, params("first"), params("second"))
            GameType.ESTATES -> EstatesTable(context)
            GameType.YAMS -> YamsTable(context, rollDie)
            GameType.LUDO -> LudoTable(context, option("horses", 2, 1..4), rollDie)
            GameType.CONNECT_FOUR -> DuelTable(context, params("first"), params("second"), ::ConnectFour)
            GameType.CHECKERS -> DuelTable(context, params("first"), params("second"), ::Checkers)
            GameType.REVERSI -> DuelTable(context, params("first"), params("second"), ::Reversi)
            GameType.DRAWING -> DrawingTable(context, option("turnsEach", 2, 1..5))
            GameType.WEREWOLF -> WerewolfTable(context, option("villagers", 8, 5..8))
            GameType.VALLEY -> ValleyTable(context)
            GameType.STARS -> StarsTable(context)
            GameType.TOYS -> ToysTable(context, params("first"), params("second"))
            GameType.HEROES -> HeroesTable(context)
            GameType.RUINS -> RuinsTable(context, option("team", 4, 1..5), option("difficulty", 1, 0..2))
            GameType.HORDE -> HordeTable(context, option("team", 4, 1..6), option("difficulty", 1, 0..2))
            GameType.SEVEN -> SevenTable(context, false, option("target", 200, 50..500))
            GameType.SEVEN_REVENGE -> SevenTable(context, true, option("target", 200, 50..500))
            GameType.CATEGORIES -> CategoriesTable(context, option("letters", 5, 1..10), option("seconds", 90, 30..300))
            GameType.SNAKES -> SnakesTable(context)
            GameType.BOMBS -> BombsTable(context)
            GameType.BLOCKS -> BlocksTable(context)
            GameType.LLAMAS -> LlamasTable(context)
            GameType.SETTLERS -> SettlersTable(context)
            GameType.CRITTERS -> CrittersTable(context)
            GameType.BATTLESHIP -> BattleshipTable(context, params("first"), params("second"))
            GameType.PERUDO -> {
                if (!PerudoTable.enoughPlayers(context)) throw GameException("NOT_ENOUGH_PLAYERS")
                PerudoTable(context, rollDie)
            }
        }
        game = newGame
        logged = false
        before = members.associateWith(::wealth)
        tableNumber++
        changed()
    }

    /** Leaves the table. A round in progress is cancelled, and everyone keeps the chips they had before it. */
    fun backToHall() = synchronized(lock) {
        closeTable()
        changed()
    }

    fun backToLobby() = synchronized(lock) {
        closeTable()
        open = false
        resetChips()
        changed()
    }

    fun launch() = synchronized(lock) { currentTable().launch() }

    fun skipTurn(params: Params) = synchronized(lock) {
        checkTurn(params)
        currentTable().skipTurn()
    }

    fun kick(memberId: String) = synchronized(lock) {
        val member = members.firstOrNull { it.id == memberId && !it.removed } ?: throw GameException("UNKNOWN_PLAYER")
        member.token = newToken()
        table?.leave(member) ?: members.remove(member)
        changed()
    }

    // ---- State ----

    fun tarotStatistics(): Map<String, Any?> = synchronized(lock) { tarotSheet.describe() }

    fun sessionLog(): Map<String, Any?> = synchronized(lock) { log.describe() }

    /** Waits until the state differs from [since] or [timeoutMs] elapses, then describes it. */
    fun awaitState(token: String?, hostKey: String?, since: Long, timeoutMs: Long): Map<String, Any?> =
        synchronized(lock) {
            val member = members.firstOrNull { it.token == token }
            member?.let {
                it.pendingPolls++
                it.lastSeen = clock()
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
                    it.lastSeen = clock()
                }
            }
            describe(members.firstOrNull { it.token == token }, isHost(hostKey))
        }

    /** Waits for a change on the fast channel after frame [since], and describes it. */
    fun awaitFrame(token: String?, since: Long, timeoutMs: Long): Map<String, Any?> = synchronized(lock) {
        val member = members.firstOrNull { it.token == token }
        member?.lastSeen = clock()
        val deadline = System.nanoTime() + timeoutMs * 1_000_000
        while (table.let { it != null && it.frameNumber == since }) {
            val left = (deadline - System.nanoTime()) / 1_000_000
            if (left <= 0) break
            lock.wait(left)
        }
        val table = table ?: return mapOf("table" to null)
        mapOf("table" to tableNumber, "frame" to table.frameNumber) + table.frame(members.firstOrNull { it.token == token }, since)
    }

    fun input(token: String?, params: Params) = synchronized(lock) {
        val member = memberFor(token)
        // Taps meant for the previous game are too late.
        if (params("table")?.toIntOrNull() != tableNumber) throw GameException("WRONG_PHASE")
        currentTable().input(member, params)
        lock.notifyAll()
    }

    /** To be called every [Table.STEP_MS] milliseconds, for the games that never stop. */
    fun step() = synchronized(lock) {
        val table = table ?: return
        val before = table.frameNumber
        table.step()
        if (table.frameNumber != before) lock.notifyAll()
    }

    /** To be called a few times per second: plays for the bots and the house, and notices disconnections. */
    fun tick() {
        val turn: Long
        val thought = synchronized(lock) {
            refreshConnections()
            turn = turnVersion
            table?.tick()
        } ?: return
        val apply = thought()
        // The game may have moved on in the meantime, if the host removed a player or left the table.
        synchronized(lock) { if (turn == turnVersion) apply() }
    }

    // ---- Internals, called with the lock held ----

    private fun addBot(): Boolean {
        if (members.size >= MAX_PLAYERS) return false
        val number = (0 until MAX_PLAYERS).first { number -> members.none { it.botNumber == number } }
        members += Member(
            "p${nextMemberId++}", newToken(), "bot-$number", settings.startingStack, clock(),
            number, Bot(aggression = context.random.nextDouble()),
        )
        return true
    }

    private fun canRebuy(member: Member) =
        open && settings.rebuysAllowed && member.stack < (table?.minimumStack ?: settings.smallBlind)

    private fun currentTable() = table ?: throw GameException("WRONG_PHASE")

    private fun closeTable() {
        val game = game
        if (game in CHIP_GAMES || game == GameType.TAROT) {
            // Those who came during the game started with nothing won.
            log.addGains(game!!, if (game == GameType.TAROT) "POINTS" else "CHIPS", members.map {
                it to wealth(it) - (before[it] ?: if (game == GameType.TAROT) 0 else settings.startingStack)
            })
        }
        table = null
        this.game = null
        members.removeAll { it.removed }
        context.newTurn()
    }

    /** Starts the evening afresh. */
    private fun resetChips() {
        members.forEach {
            it.stack = settings.startingStack
            it.rebuys = 0
        }
        tarotSheet.clear()
        log.clear()
    }

    private fun checkTurn(params: Params) {
        if (params("turn")?.toLongOrNull() != turnVersion) throw GameException("NOT_YOUR_TURN")
    }

    private fun memberFor(token: String?) =
        members.firstOrNull { it.token == token } ?: throw GameException("UNKNOWN_PLAYER")

    private fun newToken() = ByteArray(16).also(context.random::nextBytes).joinToString("") { "%02x".format(it) }

    private fun isConnected(member: Member) =
        member.isBot || member.pendingPolls > 0 || clock() - member.lastSeen < DISCONNECTED_AFTER_MS

    private fun refreshConnections() {
        val stale = members.filter { it.shownConnected != isConnected(it) }
        if (stale.isEmpty()) return
        stale.forEach { it.shownConnected = !it.shownConnected }
        changed()
    }

    private fun changed() {
        val outcome = table?.outcome
        if (outcome != null && !logged) log.add(game!!, outcome)
        logged = outcome != null
        version++
        lock.notifyAll()
    }

    private fun describe(viewer: Member?, isHost: Boolean): Map<String, Any?> {
        val table = table
        return mapOf(
            "version" to version,
            "turn" to turnVersion,
            "phase" to if (open) "HALL" else "LOBBY",
            "game" to game,
            "table" to tableNumber,
            "isHost" to isHost,
            "you" to viewer?.id,
            "startingStack" to settings.startingStack,
            "minimumBet" to settings.smallBlind,
            "logStarted" to !log.isBlank,
            "tarotStarted" to !tarotSheet.isBlank,
            "canRebuy" to (viewer != null && canRebuy(viewer)),
            "players" to members.map { member ->
                mapOf(
                    "id" to member.id,
                    "name" to member.name,
                    "bot" to member.botNumber,
                    "connected" to member.shownConnected,
                    "stack" to member.stack,
                    "rebuys" to member.rebuys,
                ) + table?.describe(member, viewer).orEmpty()
            },
        ) + table?.describe(viewer).orEmpty()
    }

    companion object {
        private val CHIP_GAMES = setOf(
            GameType.POKER, GameType.BLACKJACK, GameType.ROULETTE, GameType.BACCARAT, GameType.SIC_BO, GameType.HORSES, GameType.PERUDO,
        )
        const val MAX_PLAYERS = 8
        const val MAX_NAME_LENGTH = 12
        const val MAX_STACK = 100_000_000
        const val DISCONNECTED_AFTER_MS = 6000L
    }
}
