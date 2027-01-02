package offlinepoker.engine

import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Teams of guinea pigs on a hill that their weapons dig away. Distances are in pixels, and y goes down. */
class CritterWar(val teams: Int, perTeam: Int, private val random: Random) {
    enum class Weapon(val radius: Int, val damage: Int, val limited: Boolean) {
        ROCKET(34, 45, false), GRENADE(38, 50, false), DYNAMITE(62, 80, true), CONDOR(26, 32, true)
    }

    /** ([x], [y]) is between the feet. */
    class Critter(val team: Int, var x: Double, var y: Double) {
        var health = 100
        var facing = 1
        val alive get() = health > 0
    }

    class Hole(val x: Int, val y: Int, val radius: Int)

    /** A flight, as positions every [PATH_MS] milliseconds, from [at] milliseconds after the shot. */
    class Flight(val critter: Int, val at: Int, val path: List<Int>) {
        val end get() = at + path.size / 2 * PATH_MS
    }

    class Blast(val x: Int, val y: Int, val radius: Int, val at: Int)

    /** All that a shot, a jump or a fall does, for the phones to show it. */
    class Event(val weapon: Weapon?, val shots: List<Flight>, val blasts: List<Blast>, val moves: List<Flight>, val damages: Map<Int, Int>) {
        val duration get() = (shots.map { it.end } + blasts.map { it.at + 500 } + moves.map { it.end }).maxOrNull() ?: 0
    }

    /** The top of the ground every [GROUND_STEP] pixels, before any hole. */
    val ground: List<Int>
    val holes = mutableListOf<Hole>()
    private val solid = BooleanArray(WIDTH * HEIGHT)
    val critters = mutableListOf<Critter>()
    private val used = List(teams) { mutableSetOf<Weapon>() }
    var water = HEIGHT - 15
        private set
    var wind = 0
        private set
    var team = -1
        private set
    private val lastCritters = IntArray(teams) { -1 }
    var active = -1
        private set
    var turns = 0
        private set
    val deaths = mutableListOf<List<Int>>()

    init {
        val waves = List(4) { i -> Triple(random.nextDouble() * 2 * PI, (i + 1) * (0.7 + 0.6 * random.nextDouble()), 48.0 / (i + 1)) }
        ground = List(WIDTH / GROUND_STEP + 1) { i ->
            val part = i * GROUND_STEP.toDouble() / WIDTH
            val edge = minOf(part, 1 - part)
            val height = 255 - waves.sumOf { (phase, rate, size) -> size * sin(phase + part * 2 * PI * rate) }
            (height + if (edge < 0.05) (0.05 - edge) * 3600 else 0.0).toInt().coerceIn(120, HEIGHT)
        }
        for (x in 0 until WIDTH) {
            val (i, rest) = x / GROUND_STEP to x % GROUND_STEP
            val top = ground[i] + (ground[i + 1] - ground[i]) * rest / GROUND_STEP.toDouble()
            for (y in top.toInt().coerceAtLeast(0) until HEIGHT) solid[y * WIDTH + x] = true
        }
        val count = teams * perTeam
        val order = List(count) { it % teams }.shuffled(random)
        for ((i, owner) in order.withIndex()) {
            var x = (WIDTH * (0.08 + 0.84 * (i + 0.5) / count) + random.nextInt(20) - 10).toInt()
            // Not in the water.
            while (top(x) > water - 15) x += if (x < WIDTH / 2) 5 else -5
            critters += Critter(owner, x.toDouble(), top(x).toDouble()).also { it.facing = if (x < WIDTH / 2) 1 else -1 }
        }
        nextTurn()
    }

    val livingTeams get() = (0 until teams).filter { team -> critters.any { it.team == team && it.alive } }
    val over get() = livingTeams.size <= 1

    fun weapons(team: Int) = Weapon.entries.filter { it !in used[team] }

    fun isSolid(x: Int, y: Int) = x in 0 until WIDTH && y in 0 until HEIGHT && solid[y * WIDTH + x]
    private fun top(x: Int) = (0 until HEIGHT).firstOrNull { isSolid(x, it) } ?: HEIGHT

    fun nextTurn() {
        if (over) return
        turns++
        do team = (team + 1) % teams while (team !in livingTeams)
        val mine = critters.indices.filter { critters[it].team == team && critters[it].alive }
        active = mine.firstOrNull { it > lastCritters[team] } ?: mine[0]
        lastCritters[team] = active
        wind = random.nextInt(21) - 10
        if (turns > RISING_AFTER * teams) water -= 10
    }

    // ---- Moves ----

    /** Walks a few pixels. Returns the fall if there is one. */
    fun walk(direction: Int): Event? {
        val critter = critters[active]
        critter.facing = direction
        repeat(8) {
            val x = critter.x + direction
            var y = critter.y.toInt()
            while (y > critter.y - 5 && isSolid(x.toInt(), y - 1)) y--
            if (isSolid(x.toInt(), y - 1) || x < 2 || x > WIDTH - 3) return null
            while (y < critter.y + 6 && !isSolid(x.toInt(), y)) y++
            critter.x = x
            critter.y = y.toDouble()
            if (!isSolid(x.toInt(), y)) return tumble(mapOf(active to (direction * 40.0 to 0.0)), 0, null)
        }
        return null
    }

    fun jump(direction: Int): Event {
        critters[active].facing = direction
        return tumble(mapOf(active to (direction * 95.0 to -165.0)), 0, null)
    }

    /** The course of a shot, and where it bursts, or null if it is lost. */
    fun aim(weapon: Weapon, degrees: Int, power: Int): Pair<List<Int>, Pair<Int, Int>?> {
        val critter = critters[active]
        val angle = degrees * PI / 180
        val speed = power * (if (weapon == Weapon.DYNAMITE) 2.0 else 4.3)
        return fly(weapon, critter.x + cos(angle) * 12, critter.y - 8 - sin(angle) * 12, cos(angle) * speed, -sin(angle) * speed)
    }

    private fun fly(weapon: Weapon, startX: Double, startY: Double, startVx: Double, startVy: Double): Pair<List<Int>, Pair<Int, Int>?> {
        var x = startX
        var y = startY
        var vx = startVx
        var vy = startVy
        val path = mutableListOf(x.toInt(), y.toInt())
        val bounces = weapon == Weapon.GRENADE || weapon == Weapon.DYNAMITE
        val fuse = if (bounces) 3000 else 12_000
        var time = 0
        while (time < fuse) {
            time += PATH_MS
            vy += GRAVITY * PATH_MS / 1000
            if (weapon == Weapon.ROCKET) vx += wind * 6.0 * PATH_MS / 1000
            val parts = maxOf(1, (hypot(vx, vy) * PATH_MS / 1000 / 2).toInt())
            for (i in 1..parts) {
                val nextX = x + vx * PATH_MS / 1000 / parts
                val nextY = y + vy * PATH_MS / 1000 / parts
                if (!bounces) {
                    x = nextX
                    y = nextY
                    val hit = isSolid(x.toInt(), y.toInt()) || (time > 120 && critters.any { it.alive && hypot(it.x - x, it.y - 7 - y) < 9 })
                    if (!hit) continue
                    path += listOf(x.toInt(), y.toInt())
                    return path to (x.toInt() to y.toInt())
                }
                val keeps = if (weapon == Weapon.GRENADE) 0.5 else 0.15
                val blockedX = isSolid(nextX.toInt(), y.toInt())
                val blockedY = isSolid(x.toInt(), nextY.toInt())
                if (!blockedX && !blockedY && !isSolid(nextX.toInt(), nextY.toInt())) {
                    x = nextX
                    y = nextY
                    continue
                }
                if (blockedX) vx = -vx * keeps
                if (blockedY || !blockedX) {
                    vy = -vy * keeps
                    vx *= 0.7
                }
                break
            }
            path += listOf(x.toInt(), y.toInt())
            if (y > water || x < -200 || x > WIDTH + 200) return path to null
        }
        return path to (x.toInt() to y.toInt())
    }

    fun fire(weapon: Weapon, degrees: Int, power: Int): Event {
        check(weapon)
        critters[active].facing = if (cos(degrees * PI / 180) >= 0) 1 else -1
        val (path, end) = aim(weapon, degrees.coerceIn(-90, 270), power.coerceIn(5, 100))
        val shot = Flight(-1, 0, path)
        return burst(weapon, listOf(shot), listOfNotNull(end?.let { (x, y) -> Blast(x, y, weapon.radius, shot.end) }))
    }

    /** The condor drops its stones on both sides of [x]. */
    fun strike(x: Int): Event {
        check(Weapon.CONDOR)
        val shots = mutableListOf<Flight>()
        val blasts = mutableListOf<Blast>()
        for (i in -2..2) {
            val (path, end) = fly(Weapon.CONDOR, x.coerceIn(0, WIDTH) + i * 26.0 - 30, -20.0, 30.0, 120.0)
            val shot = Flight(-1, 900 + (i + 2) * 180, path)
            shots += shot
            if (end != null) blasts += Blast(end.first, end.second, Weapon.CONDOR.radius, shot.end)
        }
        return burst(Weapon.CONDOR, shots, blasts)
    }

    private fun check(weapon: Weapon) {
        if (weapon in used[team]) throw IllegalMoveException("ILLEGAL_MOVE")
        if (weapon.limited) used[team] += weapon
    }

    /** What a blast does to a critter, from 0 to 1. */
    fun effect(critter: Critter, x: Int, y: Int, radius: Int) = (1 - hypot(critter.x - x, critter.y - 7 - y) / (radius + 18)).coerceAtLeast(0.0)

    private fun burst(weapon: Weapon, shots: List<Flight>, blasts: List<Blast>): Event {
        val pushes = mutableMapOf<Int, Pair<Double, Double>>()
        val damages = mutableMapOf<Int, Int>()
        for (blast in blasts) {
            dig(blast)
            for ((i, critter) in critters.withIndex()) {
                val effect = effect(critter, blast.x, blast.y, blast.radius)
                if (!critter.alive || effect <= 0) continue
                damages.merge(i, (weapon.damage * minOf(1.0, effect * 1.35)).toInt(), Int::plus)
                val distance = hypot(critter.x - blast.x, critter.y - 7 - blast.y).coerceAtLeast(1.0)
                val (vx, vy) = pushes[i] ?: (0.0 to 0.0)
                val force = 90 + 210 * effect
                pushes[i] = vx + (critter.x - blast.x) / distance * force to vy + (critter.y - 7 - blast.y) / distance * force - 70 * effect
            }
        }
        val event = tumble(pushes, blasts.maxOfOrNull { it.at } ?: 0, weapon, shots, blasts, damages)
        return event
    }

    private fun dig(blast: Blast) {
        holes += Hole(blast.x, blast.y, blast.radius)
        for (y in maxOf(0, blast.y - blast.radius)..minOf(HEIGHT - 1, blast.y + blast.radius)) {
            for (x in maxOf(0, blast.x - blast.radius)..minOf(WIDTH - 1, blast.x + blast.radius)) {
                if ((x - blast.x) * (x - blast.x) + (y - blast.y) * (y - blast.y) <= blast.radius * blast.radius) solid[y * WIDTH + x] = false
            }
        }
    }

    /** Throws some critters, makes those without ground fall, and counts the damage. */
    private fun tumble(
        pushes: Map<Int, Pair<Double, Double>>, at: Int, weapon: Weapon?,
        shots: List<Flight> = emptyList(), blasts: List<Blast> = emptyList(), damages: MutableMap<Int, Int> = mutableMapOf(),
    ): Event {
        val moves = mutableListOf<Flight>()
        for ((i, critter) in critters.withIndex()) {
            if (!critter.alive) continue
            val push = pushes[i]
            if (push == null && isSolid(critter.x.toInt(), critter.y.toInt())) continue
            val (path, hurt) = fall(critter, push ?: (0.0 to 0.0))
            moves += Flight(i, at, path)
            if (hurt > 0) damages.merge(i, hurt, Int::plus)
        }
        val before = livingTeams
        for ((i, damage) in damages) critters[i].health = (critters[i].health - damage).coerceAtLeast(0)
        val lost = before - livingTeams.toSet()
        if (lost.isNotEmpty()) deaths += lost
        return Event(weapon, shots, blasts, moves, damages)
    }

    /** Moves a critter until it lands, and returns its course and how much it is hurt. */
    private fun fall(critter: Critter, push: Pair<Double, Double>): Pair<List<Int>, Int> {
        var (vx, vy) = push
        val path = mutableListOf(critter.x.toInt(), critter.y.toInt())
        repeat(400) {
            vy += GRAVITY * PATH_MS / 1000
            val parts = maxOf(1, hypot(vx, vy).toInt() * PATH_MS / 1000)
            for (i in 1..parts) {
                val x = critter.x + vx * PATH_MS / 1000 / parts
                val y = critter.y + vy * PATH_MS / 1000 / parts
                // Body against a wall.
                if (isSolid(x.toInt(), (critter.y - 7).toInt())) vx = -vx * 0.3 else critter.x = x
                if (vy < 0 && isSolid(critter.x.toInt(), (y - 13).toInt())) {
                    vy = 0.0
                    continue
                }
                if (vy >= 0 && isSolid(critter.x.toInt(), y.toInt())) {
                    var feet = y.toInt()
                    while (isSolid(critter.x.toInt(), feet - 1)) feet--
                    critter.y = feet.toDouble()
                    path += listOf(critter.x.toInt(), feet)
                    return path to ((abs(vy) - 260) / 7).toInt().coerceAtLeast(0)
                }
                critter.y = y
            }
            path += listOf(critter.x.toInt(), critter.y.toInt())
            if (critter.y > water) return path to 1000
        }
        return path to 1000
    }

    /** Drowns those whom the water has reached. */
    fun flood() = critters.withIndex().filter { (_, critter) -> critter.alive && critter.y > water }.map { it.index }.let { wet ->
        val before = livingTeams
        wet.forEach { critters[it].health = 0 }
        (before - livingTeams.toSet()).takeIf { it.isNotEmpty() }?.let { deaths += it }
        wet.isNotEmpty()
    }

    fun giveUp(team: Int) {
        if (team !in livingTeams) return
        critters.filter { it.team == team }.forEach { it.health = 0 }
        deaths += listOf(team)
    }

    companion object {
        const val WIDTH = 800
        const val HEIGHT = 400
        const val GROUND_STEP = 8
        const val PATH_MS = 40
        private const val GRAVITY = 210.0

        /** Turns of each team before the water rises. */
        private const val RISING_AFTER = 10
    }
}

object CritterBot {
    /** Tries many shots in its head, as good as its level, and plays the best one. */
    fun play(war: CritterWar, level: BotLevel, random: Random): CritterWar.Event {
        val me = war.critters[war.active]
        val enemies = war.critters.filter { it.alive && it.team != war.team }
        fun judge(x: Int, y: Int, weapon: CritterWar.Weapon): Double {
            var score = 0.0
            for (critter in war.critters) {
                if (!critter.alive) continue
                val damage = weapon.damage * minOf(1.0, war.effect(critter, x, y, weapon.radius) * 1.35)
                score += if (critter.team == war.team) -2 * damage else minOf(damage, critter.health.toDouble()) + if (damage >= critter.health) 30 else 0
            }
            return score - enemies.minOf { hypot(it.x - x, it.y - y) } / 50
        }
        var best = Triple(CritterWar.Weapon.ROCKET, if (me.facing > 0) 45 else 135, 60)
        var bestScore = -60.0
        val weapons = war.weapons(war.team) - CritterWar.Weapon.CONDOR
        repeat(when (level) { BotLevel.EASY -> 30; BotLevel.NORMAL -> 90; BotLevel.HARD -> 220 }) {
            val weapon = weapons.random(random)
            val degrees = random.nextInt(200) - 10
            val power = 20 + random.nextInt(81)
            val (x, y) = war.aim(weapon, degrees, power).second ?: return@repeat
            val score = judge(x, y, weapon) - if (weapon.limited) 15 else 0
            if (score > bestScore) {
                bestScore = score
                best = Triple(weapon, degrees, power)
            }
        }
        if (CritterWar.Weapon.CONDOR in war.weapons(war.team) && bestScore < 20 && random.nextInt(2) == 0) return war.strike(enemies.random(random).x.toInt())
        val shake = when (level) { BotLevel.EASY -> 7; BotLevel.NORMAL -> 3; BotLevel.HARD -> 1 }
        fun error() = random.nextInt(2 * shake + 1) - shake
        return war.fire(best.first, best.second + error(), (best.third + error()).coerceIn(5, 100))
    }
}
