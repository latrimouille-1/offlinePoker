package offlinepoker

import offlinepoker.engine.BotLevel
import offlinepoker.engine.StarBot
import offlinepoker.engine.StarCard
import offlinepoker.engine.Stars
import offlinepoker.engine.ToyBot
import offlinepoker.engine.Toys
import offlinepoker.engine.Valley
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NewBoardsTest {
    @Test
    fun valleysAreFilledAndCounted() {
        val random = Random(3)
        var wins = 0
        val done = mutableSetOf<Valley.Mission>()
        val finals = mutableListOf<Int>()
        repeat(150) { i ->
            val players = 2 + i % 3
            val game = Valley(players, random)
            val strong = i % players
            val scores = IntArray(players)
            var tiles = 0
            while (!game.over) {
                val player = game.current
                val tile = game.hands[player]!!
                val space = game.botPlace(if (player == strong) BotLevel.HARD else BotLevel.EASY)
                val gains = game.place(player, space)
                if (tile.crop != Valley.Crop.HOUSE) assertEquals(game.group(space).size, gains.points[player])
                gains.points.forEach { (winner, points) -> scores[winner] += points }
                tiles++
            }
            assertTrue(tiles >= game.spaces.size / 2)
            for (player in 0 until players) {
                assertEquals(scores[player] + game.endPoints(player).sum(), game.scores[player])
                done += game.missions[player].filter { game.fulfils(player, it) }
            }
            finals += game.scores.max()
            if (game.scores[strong] == game.scores.max()) wins++
        }
        println("Valley: hard wins $wins/150, best scores ${finals.average()}, missions ${done.size}")
        assertTrue(wins > 75)
        assertEquals(Valley.Mission.entries.size, done.size)
    }

    @Test
    fun starWarsEnd() {
        val random = Random(4)
        var turns = 0
        val bought = mutableSetOf<StarCard>()
        val wins = (0 until 200).count { i ->
            val players = if (i < 140) 2 else 3 + i % 2
            val game = Stars(players, random)
            val strong = i % players
            var steps = 0
            while (!game.over) {
                assertTrue(steps++ < 20_000)
                val level = if (game.current == strong) BotLevel.HARD else BotLevel.EASY
                if (!StarBot.act(game, level, random)) game.endTurn()
                if (steps % 50 == 0) bought += game.sides.flatMap { it.discard + it.deck }
            }
            if (i < 140) turns += game.turns
            i < 140 && game.living == listOf(strong)
        }
        println("Stars: hard wins $wins/140, ${turns / 140} turns, ${bought.size} cards seen")
        assertTrue(wins > 80)
        assertTrue(bought.size > 28)
    }

    @Test
    fun toyDuelsEnd() {
        val random = Random(5)
        var homes = 0
        var moves = 0
        val wins = (0 until 200).count { i ->
            val game = Toys(random)
            assertEquals(game.regions.sumOf { it.medals }, game.regions.reversed().sumOf { it.medals })
            while (!game.over) {
                assertTrue(moves++ < 200 * 200)
                val side = game.turn
                val before = game.racks[side].size
                val move = ToyBot.choose(game, if (side == i % 2) BotLevel.HARD else BotLevel.EASY, random)
                ToyBot.play(game, move)
                assertTrue(game.racks.all { it.size <= Toys.RACK })
                if (move is ToyBot.Place && move.toy == Toys.Toy.DINOSAUR) assertEquals(before - 1, game.racks[side].size)
            }
            if (game.bases[game.home(1 - game.winner)].owner >= 0) homes++
            game.winner == i % 2
        }
        println("Toys: hard wins $wins/200, $homes by the headquarters, ${moves / 200} moves")
        assertTrue(wins > 120)
    }
}
