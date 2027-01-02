package offlinepoker

import offlinepoker.engine.Blocks
import offlinepoker.engine.BlocksBot
import offlinepoker.engine.BombBot
import offlinepoker.engine.BombMaze
import offlinepoker.engine.BotLevel
import offlinepoker.engine.CritterBot
import offlinepoker.engine.CritterWar
import offlinepoker.engine.IllegalMoveException
import offlinepoker.engine.SnakeBot
import offlinepoker.engine.Snakes
import offlinepoker.server.Casino
import offlinepoker.server.GameException
import offlinepoker.server.GameType
import offlinepoker.server.Settings
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Suppress("UNCHECKED_CAST")
class ArcadeGamesTest {
    private var time = 1_000_000L
    private val casino = Casino("key", { time })
    private fun state(token: String? = null) = casino.awaitState(token, null, 0, 0)
    private fun frame(token: String? = null) = casino.awaitFrame(token, 0, 0)
    private fun input(token: String, vararg params: Pair<String, String>) =
        casino.input(token, (mapOf(*params) + ("table" to state()["table"].toString()))::get)

    private fun run(ms: Int) = repeat(ms / 50) {
        time += 50
        casino.step()
        if (it % 5 == 0) casino.tick()
    }

    @Test
    fun snakesTurnEatAndCrash() {
        val game = Snakes(22, 26, 2, Random(1))
        game.food.clear()
        val head = game.bodies[0].first()
        game.turn(0, 3)
        game.step()
        assertEquals(head + 1, game.bodies[0].first(), "a snake cannot turn back")
        game.food += head + 2
        repeat(4) { game.step() }
        assertEquals(7, game.bodies[0].size)
        // A U-turn on itself is deadly once the snake is long enough.
        game.turn(0, 0)
        game.turn(0, 3)
        game.step()
        game.step()
        assertTrue(game.alive[0])
        repeat(20) { if (!game.over) game.step() }
        assertTrue(game.over)
    }

    @Test
    fun bombsBurnCratesAndPlayers() {
        val game = BombMaze(2, Random(3))
        game.cells.indices.forEach { if (game.cells[it] == BombMaze.Cell.CRATE) game.cells[it] = BombMaze.Cell.FREE }
        game.cells[2] = BombMaze.Cell.CRATE
        game.drop(0)
        game.drop(0)
        assertEquals(1, game.bombs.size)
        assertEquals(setOf(0, 1, 2, 11, 22), game.blast(0, 2).toSet())
        game.people[0].wanted = 2
        repeat(20) { game.step(50) }
        game.people[0].wanted = 0
        assertTrue(game.people[0].cell >= 22)
        assertFalse(game.isFree(0), "nobody walks through a bomb")
        repeat(40) { game.step(50) }
        assertFalse(game.people[0].alive)
        assertTrue(game.over)
        assertTrue(game.cells[2] != BombMaze.Cell.CRATE)
    }

    @Test
    fun fullRowsDisappear() {
        val board = Blocks()
        assertEquals(0, board.drop(0, 0, 0))
        assertEquals(0, board.drop(0, 0, 4))
        assertEquals(1, board.drop(1, 0, 8))
        assertEquals(2, board.cells.count { it != 0 })
        assertTrue(board.raise(3))
        assertEquals(11, board.cells.count { it != 0 })
        assertEquals(0, board.cells[19 * 10 + 3])
    }

    @Test
    fun betterBotsWinMoreOften() {
        val random = Random(5)
        fun share(rounds: Int, play: () -> Int?): Double {
            val winners = List(rounds) { play() }.filterNotNull()
            return winners.count { it == 0 }.toDouble() / winners.size
        }
        fun levels(seat: Int) = if (seat == 0) BotLevel.HARD else BotLevel.EASY
        val snakes = share(150) {
            val game = Snakes(22, 26, 2, random)
            for (i in 0 until 2000) {
                if (game.over) break
                for (seat in 0..1) game.turn(seat, SnakeBot.choose(game, seat, levels(seat), random))
                game.step()
                if (i > 400 && i % 40 == 0) game.shrink()
            }
            game.alive.indexOf(true).takeIf { it >= 0 }
        }
        val bombs = share(100) {
            val game = BombMaze(2, random)
            while (!game.over) {
                for (seat in 0..1) {
                    val person = game.people[seat]
                    if (!person.alive || person.cell != person.target) continue
                    val (direction, bomb) = BombBot.choose(game, seat, levels(seat), random)
                    if (bomb) game.drop(seat)
                    person.wanted = direction
                }
                game.step(50)
            }
            game.people.indexOfFirst { it.alive }.takeIf { it >= 0 }
        }
        val lines = BotLevel.entries.map { level ->
            val board = Blocks()
            var total = 0
            for (i in 0 until 400) {
                val shape = random.nextInt(7)
                val (rotation, column) = BlocksBot.choose(board, shape, level, random)
                total += board.drop(shape, rotation, column).also { if (it < 0) return@map total }
            }
            total
        }
        println("Hard against easy: snakes $snakes, bombs $bombs. Lines of blocks by level: $lines")
        assertTrue(snakes > 0.65 && bombs > 0.65)
        assertTrue(lines[2] > 120)
    }

    private fun open(game: GameType, bots: Int): String {
        val token = casino.join("Ana")
        casino.addBots(bots)
        casino.openCasino(Settings())
        casino.openTable(game)
        return token
    }

    @Test
    fun aRoundOfEachGameEnds() {
        for ((game, bots) in listOf(GameType.SNAKES to 3, GameType.SNAKES to 7, GameType.BOMBS to 7, GameType.BLOCKS to 2)) {
            time = 1_000_000L
            val casino = Casino("key", { time })
            casino.join("Ana")
            casino.addBots(bots)
            casino.openCasino(Settings())
            casino.openTable(game)
            val before = casino.awaitFrame(null, 0, 0)["frame"] as Long
            var steps = 0
            while (casino.awaitState(null, null, 0, 0)["phase"].toString() != "RESULT") {
                time += 50
                casino.step()
                assertTrue(steps++ < 20 * 1500, "$game does not end")
            }
            val state = casino.awaitState(null, null, 0, 0)
            assertEquals(bots + 1, (state["ranking"] as List<*>).toSet().size)
            assertEquals(if (state["winner"] == null) 0 else 1, (state["wins"] as List<Int>).sum())
            assertTrue(casino.awaitFrame(null, 0, 0)["frame"] as Long > before)
            println("$game with $bots bots ends after ${steps / 20} s")
        }
    }

    @Test
    fun blocksAreCheckedAndAttack() {
        val token = open(GameType.BLOCKS, 1)
        run(4000)
        val board = "0".repeat(190) + "8888888880"
        assertEquals("ILLEGAL_MOVE", assertFailsWith<GameException> { input(token, "type" to "LOCK", "board" to "x", "lines" to "0") }.code)
        input(token, "type" to "LOCK", "board" to board, "lines" to "4")
        val frame = frame(token)
        assertEquals(board, (frame["boards"] as List<String>)[0])
        assertEquals(listOf(0, 4), frame["pending"])
        input(token, "type" to "OVER")
        assertEquals(1, (state()["ranking"] as List<Int>)[0])
        assertEquals("WRONG_PHASE", assertFailsWith<GameException> { input(token, "type" to "HERE") }.code)
    }

    @Test
    fun llamasRunWithTheirLooks() {
        val token = open(GameType.LLAMAS, 3)
        assertEquals("READY", state()["phase"].toString())
        fun act(vararg params: Pair<String, String>) = casino.act(token, (mapOf(*params) + ("turn" to state()["turn"].toString()))::get)
        assertEquals("ILLEGAL_MOVE", assertFailsWith<GameException> { act("type" to "READY", "look" to "9000") }.code)
        act("type" to "READY", "look" to "5743")
        assertEquals("5743", (state()["looks"] as List<String>)[0])
        assertEquals("PLAYING", state()["phase"].toString())
        run(5000)
        input(token, "type" to "RUN", "x" to "999999")
        val runners = frame()["runners"] as List<List<Number>>
        assertTrue(runners[0][0].toInt() < 300, "nobody can jump to the end")
        input(token, "type" to "RUN", "x" to "1")
        assertEquals(runners[0][0], (frame()["runners"] as List<List<Number>>)[0][0])
        run(100_000)
        assertEquals("RESULT", state()["phase"].toString())
        assertEquals(0, (state()["ranking"] as List<Int>).last())
        println("Llamas of the bots arrive after ${state()["times"]} ms")
    }

    @Test
    fun critterWarsEndAndDigTheGround() {
        val random = Random(9)
        var turns = 0
        val winners = List(60) { round ->
            val war = CritterWar(2, 2, random)
            var steps = 0
            while (!war.over) {
                assertTrue(steps++ < 200)
                // Each level starts half of the games.
                val level = if ((war.team + round) % 2 == 0) BotLevel.HARD else BotLevel.EASY
                val event = CritterBot.play(war, level, random)
                assertTrue(event.duration < 20_000)
                for (critter in war.critters) if (critter.alive) assertTrue(war.isSolid(critter.x.toInt(), critter.y.toInt()) && critter.y <= war.water)
                do {
                    war.nextTurn()
                    war.flood()
                } while (!war.over && !war.critters[war.active].alive)
            }
            turns += steps
            war.livingTeams.firstOrNull()?.let { (it + round) % 2 }
        }.filterNotNull()
        val share = winners.count { it == 0 }.toDouble() / winners.size
        println("Critters, hard against easy: $share, turns per game: ${turns / 60}")
        assertTrue(share > 0.6)
    }

    @Test
    fun strongWeaponsAreUsedOnce() {
        val war = CritterWar(2, 2, Random(2))
        val before = (0 until CritterWar.WIDTH * CritterWar.HEIGHT).count { war.isSolid(it % CritterWar.WIDTH, it / CritterWar.WIDTH) }
        war.strike(400)
        assertEquals(5, war.holes.size)
        assertTrue((0 until CritterWar.WIDTH * CritterWar.HEIGHT).count { war.isSolid(it % CritterWar.WIDTH, it / CritterWar.WIDTH) } < before - 2000)
        assertFailsWith<IllegalMoveException> { war.strike(100) }
        val x = war.critters[war.active].x
        repeat(3) { war.walk(1) }
        assertTrue(war.critters[war.active].x != x)
    }

    @Test
    fun everyWeaponDoesItsWork() {
        for (weapon in CritterWar.Weapon.entries.filter { it.aimed }) {
            val war = CritterWar(2, 3, Random(4))
            val event = war.fire(weapon, if (weapon == CritterWar.Weapon.SPIT) -40 else 60, 45)
            val blasts = when (weapon) { CritterWar.Weapon.POTATO -> 5; CritterWar.Weapon.CORN -> 6; else -> 1 }
            assertEquals(blasts, event.blasts.size, weapon.name)
            assertEquals(if (weapon == CritterWar.Weapon.SPIT) 0 else blasts, war.holes.size)
            if (weapon.limited) assertFailsWith<IllegalMoveException> { war.fire(weapon, 60, 45) }
        }
        val war = CritterWar(2, 3, Random(4))
        assertFailsWith<IllegalMoveException> { war.drink() }
        assertFailsWith<IllegalMoveException> { war.fire(CritterWar.Weapon.TEA, 0, 10) }
        val me = war.critters[war.active]
        me.health = 30
        war.drink()
        assertEquals(80, me.health)
        war.teleport(400)
        assertTrue(me.x == 400.0 && war.isSolid(400, me.y.toInt()) && !war.isSolid(400, me.y.toInt() - 1))
        war.quake()
        assertTrue(war.critters.all { it.team == war.team || it.health <= 85 })
    }

    @Test
    fun aCritterGameEndsAtTheTable() {
        val token = open(GameType.CRITTERS, 3)
        var steps = 0
        while (state()["phase"] != "RESULT") {
            time += 250
            casino.tick()
            if (steps++ % 40 == 0 && state(token)["actions"] != null) {
                runCatching { casino.act(token, mapOf("type" to "WALK", "direction" to "1", "turn" to state()["turn"].toString())::get) }
            }
            assertTrue(steps < 4 * 3600)
        }
        assertEquals(4, (state()["ranking"] as List<*>).toSet().size)
        println("Critters with 3 bots and someone who does not fire: ${steps / 240} min")
    }
}
