package offlinepoker.server

import offlinepoker.engine.Bid
import offlinepoker.engine.PerudoBot
import offlinepoker.engine.PerudoGame
import offlinepoker.engine.PerudoGame.Claim

/** Everyone pays the same entry, and the last player with dice wins it all. */
class PerudoTable(casino: TableContext, private val rollDie: () -> Int) : Table(casino) {
    private enum class Phase { PLAYING, REVEAL, RESULT }

    private val entry = entry(casino)
    override val minimumStack = entry
    private var phase = Phase.RESULT
    private lateinit var game: PerudoGame
    private var continuesAt = 0L

    init {
        next()
    }

    override fun next() {
        if (phase != Phase.RESULT) throw GameException("WRONG_PHASE")
        refillBots()
        val seated = casino.members.filter { it.stack >= entry }
        if (seated.size < 2) throw GameException("NOT_ENOUGH_PLAYERS")
        game = PerudoGame(seated.map { it.id }, casino.settings.perudoDice, casino.random.nextInt(seated.size), rollDie)
        phase = Phase.PLAYING
        afterMove()
    }

    override fun act(member: Member, params: Params) {
        if (phase == Phase.REVEAL && params("type") == "CONTINUE") {
            game.nextRound()
            afterMove()
            return
        }
        if (phase != Phase.PLAYING) throw GameException("WRONG_PHASE")
        fun number(name: String) = params(name)?.toIntOrNull() ?: 0
        legally {
            when (params("type")) {
                "BID" -> game.bid(member.id, Bid(number("count"), number("face")))
                "LIAR" -> game.claim(member.id, Claim.LIAR)
                "EXACT" -> game.claim(member.id, Claim.EXACT)
                else -> throw GameException("ILLEGAL_MOVE")
            }
        }
        afterMove()
    }

    override fun skipTurn() {
        if (phase != Phase.PLAYING) throw GameException("WRONG_PHASE")
        val actor = game.actor!!
        if (game.bid == null) game.bid(actor.id, Bid(1, 2)) else game.claim(actor.id, Claim.LIAR)
        afterMove()
    }

    override fun leave(member: Member) {
        val playing = phase != Phase.RESULT
        // The bots' pace depends on who is seated, so the seat goes first.
        casino.removeSeat(member)
        if (playing) {
            game.remove(member.id)
            afterMove()
        } else casino.changed()
    }

    override fun tick(): Thought? {
        if (phase == Phase.RESULT || casino.now() < continuesAt) return null
        if (phase == Phase.REVEAL) {
            game.nextRound()
            afterMove()
            return null
        }
        val actor = game.actor ?: return null
        if (!isBot(actor.id)) return null
        when (val decision = PerudoBot.decide(game, casino.settings.botLevel, casino.random)) {
            is PerudoBot.Raise -> game.bid(actor.id, decision.bid)
            is PerudoBot.Challenge -> game.claim(actor.id, decision.claim)
        }
        afterMove()
        return null
    }

    private fun afterMove() {
        casino.newTurn()
        val watched = game.players.any { it.diceCount > 0 && !isBot(it.id) }
        val winner = game.winner
        when {
            winner != null -> {
                phase = Phase.RESULT
                for (member in casino.members) {
                    if (member.id == winner.id) member.receive(entry.toLong() * (game.players.size - 1))
                    else if (game.players.any { it.id == member.id }) member.receive(-entry.toLong())
                }
            }
            game.outcome != null -> {
                phase = Phase.REVEAL
                continuesAt = casino.now() + if (watched) REVEAL_MS else REVEAL_MS / 4
            }
            else -> {
                phase = Phase.PLAYING
                continuesAt = casino.now() + if (watched) 700 + botDelay() else botDelay(false)
            }
        }
        casino.changed()
    }

    private fun isBot(id: String) = casino.members.any { it.id == id && it.isBot }

    override fun describe(viewer: Member?): Map<String, Any?> {
        val myTurn = viewer != null && game.actor?.id == viewer.id
        return mapOf(
            "phase" to phase,
            "entry" to entry,
            "pot" to entry * game.players.size,
            "actor" to game.actor?.id,
            "bid" to game.bid?.let { mapOf("count" to it.count, "face" to it.face, "by" to game.bidderId) },
            "palifico" to game.palifico,
            "totalDice" to game.totalDice,
            "winner" to if (phase == Phase.RESULT) game.winner?.id else null,
            "canContinue" to (phase == Phase.RESULT && enoughPlayers(casino)),
            "outcome" to game.outcome?.let {
                mapOf(
                    "claim" to it.claim, "caller" to it.callerId, "actual" to it.actual,
                    "player" to it.playerId, "change" to it.change,
                )
            },
            // The smallest number of dice that can be bid on each face.
            "actions" to if (myTurn) game.minimumCounts() else null,
        )
    }

    override fun describe(member: Member, viewer: Member?): Map<String, Any?> {
        val player = game.players.firstOrNull { it.id == member.id } ?: return mapOf("diceCount" to null, "dice" to null)
        // Never send a player the dice that others are hiding.
        val visible = member === viewer || phase == Phase.REVEAL
        return mapOf(
            "stack" to if (phase == Phase.RESULT) member.stack else member.stack - entry,
            "diceCount" to player.diceCount,
            "dice" to if (visible) player.dice else null,
        )
    }

    companion object {
        const val REVEAL_MS = 7000L

        private fun entry(casino: TableContext) = minOf(casino.settings.smallBlind * 5, casino.settings.startingStack)

        fun enoughPlayers(casino: TableContext) = casino.members.count {
            it.stack >= entry(casino) || (it.isBot && casino.settings.rebuysAllowed)
        } >= 2
    }
}
