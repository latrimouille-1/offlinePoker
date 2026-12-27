package offlinepoker

import offlinepoker.engine.Bid
import offlinepoker.engine.BotLevel
import offlinepoker.engine.IllegalMoveException
import offlinepoker.engine.PerudoBot
import offlinepoker.engine.PerudoGame
import offlinepoker.engine.PerudoGame.Claim
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PerudoTest {
    private val random = Random(3)

    /** A game where the dice come up as listed, player after player, then at random. */
    private fun game(dice: String, perPlayer: Int, players: Int = 2): PerudoGame {
        val rolls = dice.filter { it.isDigit() }.map { it.digitToInt() }.iterator()
        return PerudoGame(List(players) { "abc"[it].toString() }, perPlayer, 0) { if (rolls.hasNext()) rolls.next() else 1 + random.nextInt(6) }
    }

    private fun PerudoGame.counts() = players.map { it.diceCount }

    @Test
    fun bidsMustGoUp() {
        val game = game("", 5)
        assertFalse(game.canBid(Bid(2, 1)), "nobody starts with ones")
        assertEquals(listOf(null, 1, 1, 1, 1, 1), game.minimumCounts())
        game.bid("a", Bid(5, 4))
        // Half the dice for ones, one more for the same face, and as many for higher ones.
        assertEquals(listOf(3, null, null, 6, 5, 5), game.minimumCounts())
        assertFailsWith<IllegalMoveException> { game.bid("a", Bid(6, 4)) }
        assertFailsWith<IllegalMoveException> { game.bid("b", Bid(5, 3)) }
        assertFailsWith<IllegalMoveException>("more dice do not allow a lower face") { game.bid("b", Bid(6, 3)) }
        assertTrue(game.canBid(Bid(7, 6)), "both may go up")
        assertFailsWith<IllegalMoveException> { game.bid("b", Bid(11, 4)) }
        game.bid("b", Bid(3, 1))
        assertEquals(listOf(4, 7, 7, 7, 7, 7), game.minimumCounts())
    }

    @Test
    fun wrongBidCostsTheBidderADie() {
        val game = game("551 236", 3)
        assertFailsWith<IllegalMoveException> { game.claim("a", Claim.LIAR) }
        game.bid("a", Bid(4, 5))
        game.claim("b", Claim.LIAR)
        assertEquals(3, game.outcome!!.actual, "the one is wild")
        assertEquals("a", game.outcome!!.playerId)
        assertNull(game.actor)
        game.nextRound()
        assertEquals(listOf(2, 3), game.counts())
        assertEquals("a", game.actor!!.id)
        assertNull(game.bid)
    }

    @Test
    fun rightBidCostsTheChallengerADie() {
        val game = game("551 236", 3)
        game.bid("a", Bid(3, 5))
        game.claim("b", Claim.LIAR)
        game.nextRound()
        assertEquals(listOf(3, 2), game.counts())
        assertEquals("b", game.actor!!.id)
    }

    @Test
    fun exactClaimWinsADieBackUpToTheStartingNumber() {
        val game = game("551 236  22 336", 3)
        game.bid("a", Bid(4, 5))
        game.claim("b", Claim.LIAR) // a loses a die.
        game.nextRound()
        game.bid("a", Bid(1, 3))
        game.bid("b", Bid(2, 3))
        game.claim("a", Claim.EXACT)
        assertEquals(1, game.outcome!!.change)
        game.nextRound()
        assertEquals(listOf(3, 3), game.counts())

        val full = game("551 236", 3)
        full.bid("a", Bid(3, 5))
        full.claim("b", Claim.EXACT)
        assertEquals(0, full.outcome!!.change)
        full.nextRound()
        full.bid("b", Bid(6, 6))
        full.claim("a", Claim.EXACT)
        if (full.outcome!!.actual != 6) assertEquals(-1, full.outcome!!.change)
    }

    @Test
    fun palificoLocksTheFaceAndTamesTheOnes() {
        // a falls to one die while three players are left.
        val game = game("23 45 66  1 15 36", 2, players = 3)
        game.bid("a", Bid(6, 2))
        game.claim("b", Claim.LIAR)
        game.nextRound()
        assertTrue(game.palifico)
        game.bid("a", Bid(1, 5))
        assertEquals(listOf(null, null, null, null, 2, null), game.minimumCounts())
        game.claim("b", Claim.LIAR)
        assertEquals(1, game.outcome!!.actual, "ones are not wild")
    }

    @Test
    fun lastPlayerWithDiceWins() {
        val game = game("2 3", 1)
        assertFalse(game.palifico)
        game.bid("a", Bid(2, 6))
        game.claim("b", Claim.LIAR)
        game.nextRound()
        assertEquals("b", game.winner!!.id)
        assertNull(game.actor)
    }

    @Test
    fun playersMayLeaveAtAnyTime() = repeat(3000) {
        val game = PerudoGame(listOf("a", "b", "c", "d"), 1 + random.nextInt(3), 0) { 1 + random.nextInt(6) }
        val present = mutableListOf("a", "b", "c", "d")
        var steps = 0
        while (game.winner == null) {
            assertTrue(steps++ < 1000)
            if (present.size > 1 && random.nextInt(8) == 0) {
                val leaver = present.removeAt(random.nextInt(present.size))
                game.remove(leaver)
                if (game.winner == null) assertEquals(0, game.players.first { it.id == leaver }.diceCount)
            } else step(game, BotLevel.NORMAL)
        }
        assertTrue(game.winner!!.diceCount > 0)
    }

    private fun step(game: PerudoGame, level: BotLevel) {
        val actor = game.actor
        if (actor == null) {
            game.nextRound()
            return
        }
        when (val decision = PerudoBot.decide(game, level, random)) {
            is PerudoBot.Raise -> game.bid(actor.id, decision.bid)
            is PerudoBot.Challenge -> game.claim(actor.id, decision.claim)
        }
    }

    @Test
    fun betterBotsWinMoreOften() {
        fun winRate(level: BotLevel, others: BotLevel): Double {
            val games = 1500
            return (0 until games).count { number ->
                val game = PerudoGame(listOf("a", "b", "c", "d"), 3, number % 4) { 1 + random.nextInt(6) }
                while (game.winner == null) step(game, if (game.actor?.id == "a") level else others)
                game.winner!!.id == "a"
            } / games.toDouble()
        }
        val hard = winRate(BotLevel.HARD, BotLevel.NORMAL)
        val easy = winRate(BotLevel.EASY, BotLevel.NORMAL)
        println("Perudo win rate against three normal bots: hard $hard, easy $easy")
        assertTrue(hard > 0.25, "hard: $hard")
        assertTrue(easy < 0.23, "easy: $easy")
    }
}
