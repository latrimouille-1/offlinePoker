package offlinepoker.engine

import java.util.Random

data class Bid(val count: Int, val face: Int)

class PerudoPlayer internal constructor(val id: String, var diceCount: Int) {
    var dice: List<Int> = emptyList()
        internal set

    /** Set once this player has started a "palifico" round, which happens once per game. */
    internal var hadPalifico = false
}

/**
 * Perudo, also known as liar's dice. Players hide their dice and bid in turn on how many dice show a
 * given face around the whole table. Ones are wild, except in a "palifico" round, which a player
 * starts when down to a single die.
 */
class PerudoGame(ids: List<String>, val startingDice: Int, firstIndex: Int, private val roll: () -> Int) {
    enum class Claim { LIAR, EXACT }

    /** The end of a round: [actual] dice matched the bid, and [playerId]'s number of dice changes by [change]. */
    class Outcome(val claim: Claim, val callerId: String, val bid: Bid, val actual: Int, val playerId: String, val change: Int)

    val players = ids.map { PerudoPlayer(it, startingDice) }.toMutableList()
    var bid: Bid? = null
        private set
    var bidderId: String? = null
        private set
    var palifico = false
        private set

    /** Set while the dice are shown, until [nextRound]. */
    var outcome: Outcome? = null
        private set
    private var actorIndex = firstIndex

    init {
        require(players.size >= 2)
        rollAll()
    }

    val totalDice get() = players.sumOf { it.diceCount }
    val winner: PerudoPlayer? get() = players.singleOrNull { it.diceCount > 0 }
    val actor: PerudoPlayer? get() = if (outcome == null && winner == null) players[actorIndex] else null

    fun canBid(new: Bid): Boolean {
        if (new.count !in 1..totalDice || new.face !in 1..6) return false
        val old = bid ?: return palifico || new.face != 1 // Nobody may start with ones.
        if (palifico) return new.face == old.face && new.count > old.count
        return when {
            old.face == 1 && new.face == 1 -> new.count > old.count
            // Ones are half as frequent as the other faces, which count them too.
            new.face == 1 -> new.count * 2 >= old.count
            old.face == 1 -> new.count > old.count * 2
            // A house rule: unlike in the usual game, more dice do not allow a lower face.
            else -> new.face >= old.face && new.count >= old.count && new != old
        }
    }

    /** The smallest legal number of dice for each face from 1 to 6, or null where there is none. */
    fun minimumCounts() = (1..6).map { face -> (1..totalDice).firstOrNull { canBid(Bid(it, face)) } }

    fun bid(playerId: String, new: Bid) {
        checkTurn(playerId)
        if (!canBid(new)) throw IllegalMoveException("INVALID_BID")
        bid = new
        bidderId = playerId
        actorIndex = nextIndex(actorIndex)
    }

    /** Challenges the last bid, by calling it a lie or exactly right. */
    fun claim(playerId: String, claim: Claim) {
        checkTurn(playerId)
        val current = bid ?: throw IllegalMoveException("INVALID_BID")
        val actual = players.sumOf { player -> player.dice.count { matches(it, current.face) } }
        val caller = players[actorIndex]
        outcome = when (claim) {
            Claim.LIAR -> Outcome(claim, playerId, current, actual, if (actual < current.count) bidderId!! else playerId, -1)
            Claim.EXACT -> {
                val gain = if (caller.diceCount < startingDice) 1 else 0
                Outcome(claim, playerId, current, actual, playerId, if (actual == current.count) gain else -1)
            }
        }
    }

    /** Applies the outcome, then rolls the dice again if at least two players are left. */
    fun nextRound() {
        if (outcome == null) return
        applyOutcome()
        startRound()
    }

    /** Removes a player who left. If the dice were not shown yet, the round starts again. */
    fun remove(playerId: String) {
        val player = players.firstOrNull { it.id == playerId } ?: return
        if (player.diceCount == 0) return
        if (outcome != null) applyOutcome()
        // Someone may leave just after winning.
        if (winner != null) return
        player.diceCount = 0
        if (players[actorIndex].diceCount == 0) actorIndex = nextIndex(actorIndex)
        startRound()
    }

    /** Whoever lost or won the die starts the next round, or the next player if it was their last one. */
    private fun applyOutcome() {
        val result = outcome ?: return
        val index = players.indexOfFirst { it.id == result.playerId }
        players[index].diceCount += result.change
        actorIndex = if (players[index].diceCount > 0) index else nextIndex(index)
        outcome = null
    }

    fun matches(die: Int, face: Int) = die == face || (die == 1 && !palifico)

    private fun startRound() {
        bid = null
        bidderId = null
        val starter = players[actorIndex]
        palifico = starter.diceCount == 1 && !starter.hadPalifico && startingDice > 1 && players.count { it.diceCount > 0 } > 2
        if (palifico) starter.hadPalifico = true
        rollAll()
    }

    private fun rollAll() = players.forEach { player -> player.dice = List(player.diceCount) { roll() }.sorted() }

    private fun nextIndex(from: Int): Int =
        (1..players.size).map { (from + it) % players.size }.first { players[it].diceCount > 0 }

    private fun checkTurn(playerId: String) {
        if (actor?.id != playerId) throw IllegalMoveException("NOT_YOUR_TURN")
    }
}

/** A computer player, who only uses its own dice, the bids and the number of dice around the table. */
object PerudoBot {
    sealed interface Decision
    data class Raise(val bid: Bid) : Decision
    data class Challenge(val claim: PerudoGame.Claim) : Decision

    fun decide(game: PerudoGame, level: BotLevel, random: Random): Decision {
        val me = game.actor!!
        val hidden = game.totalDice - me.diceCount
        fun chance(bid: Bid, exactly: Boolean = false, hint: Int = 0): Double {
            val mine = me.dice.count { game.matches(it, bid.face) } + hint
            val odds = if (bid.face == 1 || game.palifico) 1.0 / 6 else 1.0 / 3
            val needed = bid.count - mine
            val unknown = hidden - hint
            return if (exactly) exactly(unknown, needed, odds) else (maxOf(needed, 0)..unknown).sumOf { exactly(unknown, it, odds) }
        }

        fun misjudged(value: Double) = value + random.nextGaussian() * level.misjudgement
        val current = game.bid
        val options = game.minimumCounts().flatMapIndexed { i, minimum ->
            if (minimum == null) emptyList() else (minimum..minOf(minimum + 1, game.totalDice)).map { Bid(it, i + 1) }
        }
        val best = options.maxByOrNull { misjudged(chance(it)) }
        if (current == null) {
            // Start with something plausible, not always the safest bid.
            val plausible = options.filter { chance(it) > 0.6 }
            return Raise(if (plausible.isEmpty()) best!! else plausible[random.nextInt(plausible.size)])
        }

        // People tend to bid on what they have: often assume that the bidder holds one matching die.
        val hint = if (level != BotLevel.EASY && hidden > 0 && random.nextDouble() < 0.6) 1 else 0
        val lie = misjudged(1 - chance(current, hint = hint))
        val exact = chance(current, exactly = true, hint = hint)
        if (level == BotLevel.HARD && exact > 0.5 && exact > lie) return Challenge(PerudoGame.Claim.EXACT)
        // A bid that is probably wrong may still go unchallenged.
        if (best == null || lie > chance(best) + 0.12) return Challenge(PerudoGame.Claim.LIAR)
        return Raise(best)
    }

    /** The chance that exactly [hits] dice out of [dice] match. */
    private fun exactly(dice: Int, hits: Int, odds: Double): Double {
        if (hits !in 0..dice) return 0.0
        var result = 1.0
        for (i in 1..hits) result *= odds * (dice - hits + i) / i
        repeat(dice - hits) { result *= 1 - odds }
        return result
    }
}
