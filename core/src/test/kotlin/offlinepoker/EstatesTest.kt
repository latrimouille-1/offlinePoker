package offlinepoker

import offlinepoker.engine.BotLevel
import offlinepoker.engine.Estates
import offlinepoker.engine.Estates.Companion.BOARD
import offlinepoker.engine.Estates.Phase
import offlinepoker.engine.EstatesBot
import offlinepoker.engine.IllegalMoveException
import offlinepoker.engine.Offer
import offlinepoker.engine.Site
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EstatesTest {
    private fun game(players: Int = 3, rounds: Int = 0) = Estates(players, rounds, Random(1))
    private fun Estates.give(player: Int, vararg sites: Int) = sites.forEach { owner[it] = player }

    @Test
    fun theBoardIsComplete() {
        assertEquals(40, BOARD.size)
        assertEquals(listOf(2, 3, 3, 3, 3, 3, 3, 2, 4, 2), Estates.GROUPS.map { it.size })
        assertEquals(28, BOARD.count { it.isProperty })
        assertTrue(BOARD.filter { it.kind == Site.Kind.STREET }.all { it.rents.size == 6 && it.rents == it.rents.sorted() })
        assertEquals(listOf(50, 50, 100, 100, 150, 150, 200, 200), (0..7).map { BOARD[Estates.GROUPS[it][0]].houseCost })
    }

    @Test
    fun buyingAndPayingRent() {
        val game = game()
        game.roll(0, listOf(1, 2))
        assertEquals(Phase.BUY, game.phase)
        game.buy(0)
        assertEquals(1440, game.cash[0])
        assertFailsWith<IllegalMoveException> { game.roll(0) }
        game.endTurn(0)
        game.roll(1, listOf(1, 2))
        assertEquals(1496 to 1444, game.cash[1] to game.cash[0])

        game.give(0, 1)
        assertEquals(8, game.rent(3), "twice as much for a whole group")
        game.houses[3] = 3
        assertEquals(180, game.rent(3))
        game.give(0, 5, 15)
        assertEquals(50, game.rent(5))
        game.give(0, 12)
        assertEquals(28, game.rent(12, 7))
        game.give(0, 28)
        assertEquals(70, game.rent(12, 7))
        game.mortgaged[12] = true
        assertEquals(0, game.rent(12, 7))
    }

    @Test
    fun doublesAndJail() {
        val game = game(2)
        game.give(1, *BOARD.indices.filter { BOARD[it].isProperty }.toIntArray())
        game.mortgaged.fill(true)
        game.position[0] = 8
        game.roll(0, listOf(1, 1))
        assertEquals(Phase.ROLL, game.phase, "a double rolls again")
        game.roll(0, listOf(5, 5))
        game.roll(0, listOf(2, 2))
        assertEquals(1 to Estates.JAIL, game.jail[0] to game.position[0], "the third double leads to jail")
        assertEquals(Phase.END, game.phase)
        for (attempt in 1..3) {
            game.endTurn(0)
            game.position[1] = 18
            game.roll(1, listOf(1, 1))
            game.position[1] = 17
            game.roll(1, listOf(1, 2))
            game.endTurn(1)
            val before = game.cash[0]
            game.roll(0, listOf(4, 6))
            assertEquals(if (attempt < 3) attempt + 1 else 0, game.jail[0])
            assertEquals(if (attempt < 3) 0 else 50, before - game.cash[0])
        }
        assertEquals(20, game.position[0])
    }

    @Test
    fun auctions() {
        val game = game()
        game.cash[2] = 70
        game.roll(0, listOf(1, 2))
        game.decline(0)
        assertEquals(Phase.AUCTION, game.phase)
        assertFailsWith<IllegalMoveException> { game.bid(2, 71) }
        game.bid(1, 20)
        assertFailsWith<IllegalMoveException> { game.bid(0, 20) }
        assertFailsWith<IllegalMoveException> { game.pass(1) }
        game.pass(0)
        game.bid(2, 30)
        game.bid(1, 70)
        // The last other bidder cannot follow.
        assertEquals(1 to 1430, game.owner[3] to game.cash[1])
        assertEquals(Phase.END, game.phase)
    }

    @Test
    fun housesAreBuiltEvenly() {
        val game = game()
        game.give(0, 6, 8)
        assertFalse(game.canBuild(0, 6))
        game.give(0, 9)
        game.build(0, 6)
        assertFalse(game.canBuild(0, 6))
        assertFalse(game.canMortgage(0, 8), "not while the group is built")
        game.build(0, 8)
        game.build(0, 9)
        game.build(0, 9)
        assertFalse(game.canSell(0, 8))
        assertEquals(1300, game.cash[0])
        game.sell(0, 9)
        assertEquals(1325, game.cash[0])
        assertEquals(29, game.housesLeft)
        assertFailsWith<IllegalMoveException> { game.propose(Offer(0, 1, setOf(6), emptySet(), takeCash = 100)) }
    }

    @Test
    fun debtsAndBankruptcy() {
        val game = game()
        game.give(1, 37, 39)
        game.houses[39] = 5
        game.houses[37] = 5
        game.give(0, 1, 5)
        game.position[0] = 36
        game.cash[0] = 100
        game.roll(0, listOf(1, 2))
        assertEquals(Phase.DEBT to 0, game.phase to game.actor)
        assertTrue(game.mustGiveUp(0))
        game.mortgage(0, 5)
        game.giveUp(0)
        assertEquals(listOf(1, 1), listOf(game.owner[1], game.owner[5]))
        assertEquals(1700, game.cash[1])
        assertEquals(1 to Phase.ROLL, game.current to game.phase)
        // Someone who can still pay has to.
        game.give(2, 11, 13, 14)
        game.cash[2] = 0
        game.endForTest(1)
        game.position[2] = 1
        game.roll(2, listOf(1, 2))
        assertEquals(Phase.DEBT, game.phase)
        assertFailsWith<IllegalMoveException> { game.giveUp(2) }
        for (site in listOf(11, 13, 14)) if (game.phase == Phase.DEBT) game.mortgage(2, site)
        assertEquals(20, game.cash[2])
        assertEquals(Phase.END, game.phase)
    }

    /** Ends a turn without going anywhere that matters. */
    private fun Estates.endForTest(player: Int) {
        position[player] = 17
        roll(player, listOf(1, 2))
        endTurn(player)
    }

    @Test
    fun exchanges() {
        val game = game()
        game.give(0, 1)
        game.give(1, 3)
        game.propose(Offer(0, 1, emptySet(), setOf(3), giveCash = 200))
        assertFailsWith<IllegalMoveException> { game.answer(0, true) }
        game.answer(1, true)
        assertEquals(listOf(0, 1300, 1700), listOf(game.owner[3], game.cash[0], game.cash[1]))
        assertEquals(Phase.ROLL, game.phase)
        assertFailsWith<IllegalMoveException> { game.propose(Offer(0, 1, setOf(1), emptySet())) }
        assertFailsWith<IllegalMoveException> { game.propose(Offer(0, 1, setOf(5), emptySet(), takeCash = 10)) }
        game.propose(Offer(0, 1, setOf(1), emptySet(), takeCash = 1700))
        assertFalse(EstatesBot.accepts(game, game.offer!!, BotLevel.NORMAL), "bots do not accept bad deals")
    }

    private fun simulate(levels: List<BotLevel>, rounds: Int, random: Random): Estates {
        val game = Estates(levels.size, rounds, random)
        var steps = 0
        while (game.phase != Phase.OVER && steps++ < 60_000) {
            val player = game.actor ?: game.alive.first { EstatesBot.isWaitedFor(game, it) }
            EstatesBot.act(game, player, levels[player], random)
            assertTrue(game.cash.all { it >= 0 })
            assertTrue(game.housesLeft >= 0 && game.hotelsLeft >= 0)
            for (site in 0..39) if (game.houses[site] > 0) {
                assertTrue(game.hasGroup(game.owner[site], site) && !game.mortgaged[site])
                assertTrue(game.group(site).all { game.houses[it] - game.houses[site] in -1..1 })
            }
        }
        return game
    }

    @Test
    fun wholeGamesEnd() {
        val random = Random(5)
        for (players in listOf(2, 4, 8)) for (level in BotLevel.entries) {
            val games = List(25) { simulate(List(players) { level }, 0, random) }
            val finished = games.filter { it.phase == Phase.OVER }
            println("Estates, $players $level bots: ${finished.size}/25 finished, median ${finished.map { it.round }.sorted().getOrNull(finished.size / 2)} rounds, " +
                "${games.sumOf { game -> game.events.count { it.type == "DEAL" } } / 25.0} deals")
            if (level != BotLevel.EASY) assertTrue(finished.size >= 20, "$players $level ${finished.size}")
            val short = simulate(List(players) { level }, 20, random)
            assertTrue(short.round <= 21)
            assertEquals(Phase.OVER, short.phase)
        }
        val wins = (0 until 120).count { i ->
            val game = simulate(List(4) { if (it == i % 4) BotLevel.HARD else BotLevel.EASY }, 60, random)
            game.ranking()[0] == i % 4
        }
        println("Estates, a hard bot wins $wins of 120 games against three easy ones")
        assertTrue(wins > 45)
    }
}
