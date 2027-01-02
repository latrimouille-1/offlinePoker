package offlinepoker.engine

import java.util.Random
import kotlin.math.abs

/** Survivors search a town full of zombies together for four crates, and leave. */
class Horde(
    val survivors: Int,
    private val difficulty: Int,
    private val random: Random,
    /** How many more zombies come in each group on average. Below zero, groups come less often. */
    private val threat: Double = THREATS[difficulty][survivors - 1],
) {
    enum class Talent { RUNNER, FIGHTER, SHOOTER, SCOUT, SHADOW, MEDIC }

    /** Each of the [dice] with at least [atLeast] kills. Loud weapons attract zombies. */
    enum class Weapon(val dice: Int, val atLeast: Int, val damage: Int, val range: Int, val loud: Boolean, val single: Boolean = false) {
        PAN(1, 4, 1, 0, false), CROWBAR(1, 3, 1, 0, false), MACHETE(2, 4, 2, 0, false), AXE(1, 3, 2, 0, false), CHAINSAW(5, 5, 2, 0, true),
        PISTOL(1, 3, 1, 1, true), SUBMACHINE(3, 4, 1, 1, true), SHOTGUN(2, 4, 2, 1, true), RIFLE(2, 3, 1, 3, true),

        /** Burns a whole place, once. */
        MOLOTOV(0, 0, 3, 1, true, true),
    }

    enum class Zombie(val steps: Int, val toughness: Int, val points: Int) { WALKER(1, 1, 1), RUNNER(2, 1, 1), BRUTE(1, 2, 1), GIANT(1, 3, 5) }

    class Survivor(val talent: Talent, var place: Int) {
        var life = LIFE
        var points = 0
        var bandages = if (talent == Talent.MEDIC) 2 else 0
        val weapons = mutableListOf<Weapon>()
        val standing get() = life > 0
        val level get() = if (points >= 32) 3 else if (points >= 18) 2 else if (points >= 7) 1 else 0
    }

    class Place(val building: Int) {
        /** Places that can be walked to. */
        val open = mutableSetOf<Int>()
        val doors = mutableSetOf<Int>()
        var crate = false
        var noise = 0
        val zombies = mutableListOf<Zombie>()
    }

    data class Event(val kind: String, val who: Int = -1, val value: Int = 0, val dice: List<Int> = emptyList(), val thing: String? = null, val place: Int = -1)

    val places = List(SIZE * SIZE) { i ->
        val (row, column) = i / SIZE to i % SIZE
        Place(if (row % 3 == 0 || column % 3 == 0) -1 else row / 3 * 2 + column / 3)
    }
    val exit: Int
    val entrances: List<Int>
    val team: List<Survivor>
    private val visited = mutableSetOf<Int>()
    var current = 0
        private set
    var actions = 0
        private set
    var searched = false
        private set
    private var moved = false
    var round = 1
        private set
    var won = false
        private set
    var lost = false
        private set
    val events = mutableListOf<Event>()

    init {
        fun near(i: Int) = listOf(i - SIZE, i + SIZE, i - 1, i + 1).filter { it in places.indices && abs(it / SIZE - i / SIZE) + abs(it % SIZE - i % SIZE) == 1 }
        for (i in places.indices) places[i].open += near(i).filter { places[it].building == places[i].building }
        for (building in 0 until 4) {
            val rooms = places.indices.filter { places[it].building == building }
            places[rooms.random(random)].crate = true
            for (room in rooms.shuffled(random).take(2)) near(room).filter { places[it].building < 0 }.random(random).let {
                places[room].doors += it
                places[it].doors += room
            }
        }
        val sides = listOf(SIZE / 2, SIZE * (SIZE / 2), SIZE * (SIZE / 2) + SIZE - 1, SIZE * SIZE - 1 - SIZE / 2).shuffled(random)
        val start = sides[0]
        exit = SIZE * SIZE - 1 - start
        entrances = (listOf(0, SIZE - 1, SIZE * (SIZE - 1), SIZE * SIZE - 1).shuffled(random)).take(1 + survivors / 2)
        val firsts = listOf(Weapon.PISTOL, Weapon.AXE, Weapon.CROWBAR, Weapon.PAN, Weapon.PISTOL, Weapon.CROWBAR).take(survivors).shuffled(random)
        team = Talent.entries.shuffled(random).take(survivors).mapIndexed { i, talent -> Survivor(talent, start).also { it.weapons += firsts[i] } }
        arrive()
        beginTurn()
    }

    val over get() = won || lost
    val one get() = team[current]
    val cratesLeft get() = places.count { it.crate }

    /** The danger follows the one who has the most points. */
    val danger get() = team.maxOf { it.level }

    private fun beginTurn() {
        actions = if (one.level > 0) 4 else 3
        searched = false
        moved = false
    }

    private fun roll(count: Int) = List(count) { random.nextInt(6) + 1 }

    private fun arrive() {
        for (entrance in entrances) spawn(entrance, random.nextDouble() > (3 + difficulty) / 6.0 + minOf(threat, 0.0))
    }

    private fun spawn(place: Int, nobody: Boolean) {
        if (nobody || places.sumOf { it.zombies.size } >= 60) return
        val kind = when (random.nextInt(10)) { in 0..4 -> Zombie.WALKER; in 5..6 -> Zombie.RUNNER; in 7..8 -> Zombie.BRUTE; else -> if (danger > 1) Zombie.GIANT else Zombie.WALKER }
        val count = when (kind) {
            Zombie.WALKER -> 1 + danger + random.nextInt(2)
            Zombie.RUNNER, Zombie.BRUTE -> 1 + danger / 2
            Zombie.GIANT -> 1
        }
        repeat(count + (random.nextDouble() * 2 * maxOf(threat, 0.0) + random.nextDouble()).toInt()) { places[place].zombies += kind }
    }

    /** Places in a straight line through open ways, no further than [range]. */
    fun sight(from: Int, range: Int): List<Int> {
        val seen = mutableListOf(from)
        for (step in listOf(-SIZE, SIZE, -1, 1)) {
            var at = from
            for (i in 1..range) {
                if (at + step !in places[at].open) break
                at += step
                seen += at
            }
        }
        return seen
    }

    /** Zombies around hold back those who leave, except a shadow. */
    fun moveCost() = (1 + if (one.talent == Talent.SHADOW) 0 else places[one.place].zombies.size.coerceAtMost(2)) - if (one.talent == Talent.RUNNER && !moved) 1 else 0
    fun moves() = if (actions >= moveCost()) places[one.place].open.toList() else emptyList()
    fun doors() = if (actions > 0) places[one.place].doors.filter { it !in places[one.place].open } else emptyList()
    fun targets(weapon: Weapon) = if (actions > 0) sight(one.place, weapon.range).filter { places[it].zombies.isNotEmpty() && (!weapon.single || it != one.place) } else emptyList()
    private val calm get() = actions > 0 && places[one.place].zombies.isEmpty()
    val canSearch get() = calm && !searched && places[one.place].building >= 0
    val canTake get() = calm && places[one.place].crate
    fun healable() = if (actions > 0) team.indices.filter { i -> team[i].let { it.place == one.place && (if (it.standing) it.life < LIFE && one.bandages > 0 else i != current) } } else emptyList()

    private fun check(allowed: Boolean) {
        if (over || !allowed) throw IllegalMoveException("ILLEGAL_MOVE")
    }

    fun move(place: Int) {
        check(place in moves())
        actions -= moveCost()
        moved = true
        one.place = place
        leaveTown()
    }

    /** The team has won when everyone who stands has reached the exit with all the crates. */
    private fun leaveTown() {
        if (cratesLeft == 0 && team.any { it.standing } && team.all { !it.standing || it.place == exit }) won = true
    }

    fun openDoor(room: Int) {
        check(room in doors())
        actions--
        val here = one.place
        places[here].open += room
        places[room].open += here
        places[here].noise++
        events += Event("DOOR", current)
        val building = maxOf(places[here].building, places[room].building)
        // Some zombies were waiting inside.
        if (visited.add(building)) for (i in places.indices) if (places[i].building == building && random.nextDouble() * 5 < 2 + difficulty + minOf(threat * 3, 0.0)) spawn(i, false)
    }

    fun search() {
        check(canSearch)
        actions--
        searched = true
        repeat(if (one.talent == Talent.SCOUT) 2 else 1) {
            when (val found = random.nextInt(12)) {
                in 0..2 -> {
                    one.bandages++
                    events += Event("FOUND", current, thing = "BANDAGE")
                }
                else -> {
                    val weapon = (Weapon.entries - Weapon.PAN).let { it[(found - 3 + random.nextInt(it.size)) % it.size] }
                    one.weapons += weapon
                    events += Event("FOUND", current, thing = weapon.name)
                    // The weakest weapon is left behind when there are too many.
                    if (one.weapons.size > WEAPONS) one.weapons -= one.weapons.minBy { if (it.single) 2.5 else strength(it) }
                }
            }
        }
    }

    internal fun strength(weapon: Weapon) = weapon.dice * (7 - weapon.atLeast) / 6.0 * (if (weapon.damage > 1) 1.6 else 1.0) + weapon.range * 0.25

    fun take() {
        check(canTake)
        actions--
        places[one.place].crate = false
        one.points += 5
        events += Event("CRATE", current, cratesLeft)
        leaveTown()
    }

    /** Dresses a wound with a bandage, or helps someone up. */
    fun heal(index: Int) {
        check(index in healable())
        actions--
        val other = team[index]
        if (other.standing) {
            one.bandages--
            other.life++
        } else other.life = if (one.talent == Talent.MEDIC) 2 else 1
        events += Event("HEALED", index)
    }

    /** Hits the worst zombies that the weapon can kill first. A giant takes two hits of a heavy weapon at once. */
    fun attack(weapon: Weapon, place: Int) {
        check(weapon in one.weapons && place in targets(weapon))
        actions--
        val zombies = places[place].zombies
        if (weapon.loud) places[one.place].noise++
        var points = 0
        if (weapon.single) {
            one.weapons -= weapon
            // Nobody is ever left without a weapon.
            if (one.weapons.none { !it.single }) one.weapons += Weapon.PAN
            points = zombies.sumOf { it.points }
            events += Event("BURNED", current, zombies.size, place = place)
            zombies.clear()
        } else {
            val bonus = (if (one.talent == if (weapon.range > 0) Talent.SHOOTER else Talent.FIGHTER) 1 else 0) + if (one.level > 1) 1 else 0
            val dice = roll(weapon.dice + bonus)
            var hits = dice.count { it >= weapon.atLeast }
            var killed = 0
            while (hits > 0) {
                val victim = zombies.filter { it.toughness <= weapon.damage || (it == Zombie.GIANT && weapon.damage > 1 && hits > 1) }.maxByOrNull { it.points * 10 + it.steps } ?: break
                hits -= if (victim == Zombie.GIANT && weapon.damage < 3) 2 else 1
                zombies -= victim
                points += victim.points
                killed++
            }
            events += Event("SHOT", current, killed, dice, weapon.name, place)
        }
        one.points += points
    }

    fun endTurn() {
        check(true)
        do {
            current++
            if (current == team.size) {
                attackTeam()
                current = 0
                round++
            }
        } while (!lost && !team[current].standing)
        if (!over) beginTurn()
    }

    private fun attackTeam() {
        // Everyone moves from where they were, whatever the order of the places.
        val walking = places.flatMapIndexed { place, it -> it.zombies.map { zombie -> zombie to place } }
        places.forEach { it.zombies.clear() }
        for ((zombie, from) in walking) {
            var place = from
            repeat(zombie.steps) {
                val prey = team.indices.filter { team[it].standing && team[it].place == place }
                if (prey.isNotEmpty()) {
                    val index = prey.maxBy { team[it].life * 10 + random.nextInt(10) }
                    team[index].life--
                    events += Event(if (team[index].standing) "BITTEN" else "FELL", index, thing = zombie.name)
                } else place = destination(place)?.let { goal -> Steps.toward(place, goal) { places[it].open } } ?: place
            }
            places[place].zombies += zombie
        }
        places.forEach { it.noise = 0 }
        if (team.none { it.standing }) lost = true else {
            arrive()
            events += Event("ARRIVE")
        }
    }

    /** Someone in sight, or the loudest place that can be reached. */
    private fun destination(from: Int): Int? {
        val far = Steps.distances(from) { places[it].open }
        fun standing(place: Int) = team.count { it.standing && it.place == place }
        return sight(from, SIZE).filter { standing(it) > 0 }.minByOrNull { far.getValue(it) }
            ?: far.keys.filter { standing(it) + places[it].noise > 0 }.maxByOrNull { (standing(it) + places[it].noise) * 20 - far.getValue(it) }
    }

    companion object {
        const val SIZE = 7
        const val LIFE = 3
        const val WEAPONS = 3

        /** By difficulty, then by number of survivors, so that bots win 75, 50 or 25 % of their games. */
        private val THREATS = listOf(
            listOf(-0.28, 0.57, 1.35, 1.55, 2.43, 2.45),
            listOf(-0.31, 0.38, 1.32, 1.49, 2.45, 2.68),
            listOf(-0.29, 0.42, 1.41, 1.36, 2.6, 4.2),
        )
    }
}

/** Plays a survivor. Everything is in sight, apart from what waits behind closed doors. */
object HordeBot {
    fun act(game: Horde) {
        val one = game.one
        val places = game.places
        if (game.actions == 0) return game.endTurn()
        game.healable().firstOrNull { !game.team[it].standing }?.let { return game.heal(it) }
        val here = places[one.place].zombies
        fun killable(weapon: Horde.Weapon, place: Int) = places[place].zombies.count { it.toughness <= weapon.damage || (weapon.damage > 1 && weapon.dice > 1) }
        val shots = one.weapons.distinct().flatMap { weapon -> game.targets(weapon).map { weapon to it } }.filter { killable(it.first, it.second) > 0 }
        val best = shots.maxByOrNull { (weapon, place) ->
            val count = killable(weapon, place)
            (if (weapon.single) (if (count > 3) 5.0 else -10.0) else minOf(count.toDouble(), game.strength(weapon))) + if (place == one.place) 2.0 else 0.0
        }?.takeIf { !it.first.single || killable(it.first, it.second) > 3 }
        val leaving = game.cratesLeft == 0
        // Nobody fights forever once everything has been found.
        if (best != null && (here.isNotEmpty() || !leaving)) return game.attack(best.first, best.second)
        if (game.canTake) return game.take()
        game.healable().firstOrNull { game.team[it].life < 2 }?.let { return game.heal(it) }
        if (game.canSearch && !leaving && one.weapons.maxOf(game::strength) < 1.5) return game.search()

        // Closed doors are ways too, which cost an action.
        val links = { place: Int -> places[place].open + places[place].doors }
        val far = Steps.distances(one.place, links)
        val fallen = game.team.filter { !it.standing }.map { it.place }.filter { far.getValue(it) <= 4 }
        val goal = fallen.minByOrNull { far.getValue(it) }
            ?: if (leaving) game.exit else places.indices.filter { places[it].crate }.minBy { far.getValue(it) }
        val step = Steps.toward(one.place, goal, links) ?: return if (game.canSearch) game.search() else game.endTurn()
        when {
            step in game.doors() -> game.openDoor(step)
            step in game.moves() && (places[step].zombies.size <= one.life || here.isNotEmpty() || leaving) -> game.move(step)
            game.canSearch -> game.search()
            else -> game.endTurn()
        }
    }
}
