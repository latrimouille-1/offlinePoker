package offlinepoker.server

import offlinepoker.engine.BotLevel

/** A race where each phone runs its own llama, and tells the others how far it is. Distances are in decimeters. */
class LlamasTable(casino: TableContext) : ArenaTable(casino, 8) {
    private class Runner(val look: String) {
        var x = 0.0
        var finishedAt = 0L

        /** Spits received since the start. */
        var hits = 0
        var spits = 0
        var lastSpit = -1

        /** For bots. */
        var speed = START_SPEED
        var slowUntil = 0L
        var next = 0
    }

    /** What there is on the way: a place, and a kind among [KINDS]. */
    private var course = emptyList<Pair<Int, Int>>()
    private var runners = emptyList<Runner>()
    private val looks = mutableMapOf<String, String>()
    private val ready = mutableSetOf<Int>()
    private val arrivals = mutableListOf<Int>()

    init {
        start()
    }

    override fun begin() {
        ready.clear()
        phase = Phase.READY
        moved()
    }

    /** The color of the wool, the poncho, the hat and the accessory. */
    private fun look(seat: Int) = looks.getOrPut(seats[seat]) { LOOKS.joinToString("") { casino.random.nextInt(it).toString() } }

    override fun act(member: Member, params: Params) {
        val seat = seatOf(member)
        if (phase != Phase.READY || seat < 0) throw GameException("WRONG_PHASE")
        params("look")?.let { look ->
            if (look.length != LOOKS.size || look.indices.any { look[it].digitToIntOrNull() !in 0 until LOOKS[it] }) illegal()
            looks[member.id] = look
        }
        if (params("type") == "READY") ready += seat
        if (seats.indices.all { it in ready || playsAlone(it) }) launch() else casino.changed()
    }

    private operator fun IntRange.contains(value: Int?) = value != null && value >= first && value <= last

    override fun launch() {
        if (phase != Phase.READY) throw GameException("WRONG_PHASE")
        val random = casino.random
        course = buildList {
            var x = 400
            while (x < LENGTH - 200) {
                add(x to random.nextInt(KINDS))
                // The llamas are faster at the end, and need more room.
                x += 130 + random.nextInt(150) + x / 60
            }
        }
        runners = seats.indices.map { Runner(look(it)) }
        arrivals.clear()
        countDown()
    }

    override fun left(seat: Int) {
        if (phase == Phase.READY && seats.indices.all { it in ready || playsAlone(it) }) launch()
    }

    override fun play(seat: Int, params: Params) {
        if (elapsed < 0) return
        val runner = runners[seat]
        when (params("type")) {
            "RUN" -> {
                val x = params("x")?.toDoubleOrNull() ?: illegal()
                // Nobody runs faster than a llama that finds every boost.
                runner.x = x.coerceIn(runner.x, maxOf(runner.x, elapsed / 1000.0 * TOP_SPEED))
                arrive(seat)
            }
            "SPIT" -> spit(seat)
            else -> illegal()
        }
    }

    /** Slows the llama that is just ahead. */
    private fun spit(seat: Int) {
        val runner = runners[seat]
        val target = runners.indices.filter { runners[it].x > runner.x && runners[it].finishedAt == 0L }.minByOrNull { runners[it].x }
        runner.spits++
        runner.lastSpit = target ?: -1
        if (target == null) return
        runners[target].hits++
        runners[target].slowUntil = elapsed + SLOWED_MS
    }

    private fun arrive(seat: Int) {
        val runner = runners[seat]
        if (runner.x < LENGTH || runner.finishedAt > 0) return
        runner.finishedAt = elapsed
        arrivals += seat
    }

    override fun run() {
        for (seat in seats.indices) if (playsAlone(seat) && runners[seat].finishedAt == 0L) botRuns(seat)
        frameChanged()
        val first = arrivals.firstOrNull()?.let { runners[it].finishedAt }
        if (arrivals.size == seats.size || (first != null && elapsed > first + LAST_CHANCE_MS) || elapsed > LONGEST_MS) {
            finish(arrivals + (seats.indices - arrivals.toSet()).sortedByDescending { runners[it].x })
        }
    }

    private fun botRuns(seat: Int) {
        val runner = runners[seat]
        val level = casino.settings.botLevel
        val slow = elapsed < runner.slowUntil
        runner.speed = minOf(runner.speed + ACCELERATION * STEP_MS / 1000.0, FULL_SPEED)
        runner.x += (if (slow) runner.speed * 0.4 else runner.speed) * STEP_MS / 1000.0
        while (runner.next < course.size && course[runner.next].first < runner.x) {
            val kind = course[runner.next++].second
            val skill = when (level) { BotLevel.EASY -> 80; BotLevel.NORMAL -> 88; BotLevel.HARD -> 94 }
            if (kind == HERB) {
                if (casino.random.nextInt(100) < skill) {
                    if (casino.random.nextInt(2) == 0) spit(seat) else runner.x += 40
                }
            } else if (casino.random.nextInt(100) >= skill) {
                runner.slowUntil = elapsed + STUMBLE_MS
                runner.speed = START_SPEED
            }
        }
        arrive(seat)
    }

    override fun picture(viewer: Member?): Map<String, Any?> {
        if (phase == Phase.READY) return emptyMap()
        return mapOf(
            "elapsed" to elapsed,
            "runners" to runners.map { listOf(it.x.toInt(), it.hits, it.spits, it.lastSpit, if (elapsed < it.slowUntil) 1 else 0, it.finishedAt) },
        )
    }

    override fun describe(viewer: Member?): Map<String, Any?> {
        val seat = seatOf(viewer)
        return super.describe(viewer) + mapOf(
            "looks" to seats.indices.map(::look),
            "ready" to seats.indices.map { it in ready || playsAlone(it) },
            "course" to if (phase == Phase.READY) emptyList() else course.flatMap { listOf(it.first, it.second) },
            "length" to LENGTH,
            "times" to if (phase == Phase.RESULT) runners.map { it.finishedAt } else emptyList(),
            "actions" to if (phase == Phase.READY && seat >= 0 && seat !in ready) listOf("READY") else null,
        )
    }

    companion object {
        /** Cactus, rock, puddle, and a herb that gives strength or something to spit. */
        private const val KINDS = 4
        private const val HERB = 3
        private val LOOKS = intArrayOf(6, 8, 5, 5)
        const val LENGTH = 6000

        // In decimeters per second. The phones use the same numbers.
        private const val START_SPEED = 85.0
        private const val FULL_SPEED = 125.0
        private const val ACCELERATION = 4.0
        private const val TOP_SPEED = 190.0
        private const val SLOWED_MS = 1500L
        private const val STUMBLE_MS = 800L
        private const val LAST_CHANCE_MS = 15_000L
        private const val LONGEST_MS = 180_000L
    }
}
