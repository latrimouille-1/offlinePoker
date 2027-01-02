package offlinepoker

import offlinepoker.engine.BotLevel
import offlinepoker.engine.HeroBot
import offlinepoker.engine.Heroes
import offlinepoker.engine.Horde
import offlinepoker.engine.HordeBot
import offlinepoker.engine.Ruins
import offlinepoker.engine.RuinsBot
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AdventuresTest {
    /** About 75, 50 and 25 % of victories for bots alone. */
    private fun checkLevels(wins: List<Int>) {
        assertTrue(wins[0] in 58..90 && wins[1] in 33..67 && wins[2] in 10..42, "$wins")
    }

    @Test
    fun expeditionsEnd() {
        for (heroes in 1..5) {
            val wins = (0..2).map { difficulty ->
                val random = Random(6)
                var rounds = 0
                val kinds = mutableSetOf<String>()
                val won = (0 until 100).count {
                    val game = Ruins(heroes, difficulty, random)
                    var steps = 0
                    while (!game.over) {
                        assertTrue(steps++ < 20_000)
                        RuinsBot.act(game)
                        assertTrue(game.party.all { it.life in 0..it.maximum && it.energy in 0..Ruins.ENERGY })
                    }
                    rounds += game.round
                    kinds += game.events.map { it.kind }
                    game.won
                }
                println("Ruins with $heroes, $difficulty: won $won%, ${rounds / 100} rounds, ${kinds.size} events")
                won
            }
            checkLevels(wins)
        }
    }

    @Test
    fun floorsCanBeFinished() {
        val random = Random(8)
        repeat(200) {
            val game = Ruins(1 + it % 5, it % 3, random)
            val all = game.rooms.indices
            for (room in all) for (door in game.rooms[room].doors) assertTrue(room in game.rooms[door].doors)
            assertEquals(1, all.count { room -> game.rooms[room].content == Ruins.Content.KEY })
            assertEquals(1, all.count { room -> game.rooms[room].content == Ruins.Content.STAIRS })
            // Nothing sees through walls.
            for (room in game.sight(game.hero.room, 3)) assertTrue(game.rooms[room].explored)
        }
    }

    @Test
    fun hordesAreBeatenSometimes() {
        for (survivors in 1..6) {
            val wins = (0..2).map { difficulty ->
                val random = Random(7)
                var rounds = 0
                val dangers = IntArray(4)
                val won = (0 until 100).count {
                    val game = Horde(survivors, difficulty, random)
                    var steps = 0
                    while (!game.over) {
                        assertTrue(steps++ < 20_000)
                        HordeBot.act(game)
                        assertTrue(game.team.all { it.life in 0..Horde.LIFE && it.weapons.size <= Horde.WEAPONS })
                    }
                    rounds += game.round
                    dangers[game.danger]++
                    game.won
                }
                println("Horde with $survivors, $difficulty: won $won%, ${rounds / 100} rounds, dangers ${dangers.toList()}")
                won
            }
            checkLevels(wins)
        }
    }

    @Test
    fun companiesSlayMonsters() {
        val random = Random(9)
        // Luck matters a lot in this game, so that only many games show a difference.
        var surplus = 0.0
        for (players in listOf(2, 4, 6)) {
            var turns = 0
            var byMonsters = 0
            val kinds = mutableSetOf<String>()
            val cards = mutableSetOf<String>()
            val wins = (0 until 600).count { i ->
                val game = Heroes(players, random)
                val strong = i % players
                fun level(seat: Int) = if (seat == strong) BotLevel.HARD else BotLevel.EASY
                fun count() = game.seats.sumOf { seat -> seat.hand.size + seat.company.size + seat.company.count { it.item != null } }
                var steps = 0
                while (!game.over) {
                    assertTrue(steps++ < 20_000)
                    assertEquals(3, game.monsters.size)
                    when {
                        game.answers.isNotEmpty() -> game.answers.first().let { HeroBot.answer(game, it, level(it), random) }
                        game.phase != Heroes.Phase.PLAY -> game.proceed()
                        else -> HeroBot.act(game, level(game.current), random)
                    }
                    assertTrue(count() <= 90)
                }
                turns += game.turns
                kinds += game.events.map { it.kind }
                cards += game.events.mapNotNull { it.card }
                if (game.seats[game.winner].trophies.size == 3) byMonsters++
                game.winner == strong
            }
            println("Heroes with $players: hard wins $wins/600, ${turns / 600 / players} rounds, $byMonsters by monsters, $kinds, ${cards.size} cards")
            surplus += wins * players / 600.0 - 1
        }
        assertTrue(surplus > 0.15)
    }
}
