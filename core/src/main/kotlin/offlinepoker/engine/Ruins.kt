package offlinepoker.engine

import java.util.Random
import kotlin.math.abs

/**
 * An expedition into a lost Inca city, where everyone is on the same side. Three floors are explored room by room,
 * and a serpent guards the last one. The torches burn down with every round.
 */
class Ruins(
    val heroes: Int,
    private val difficulty: Int,
    private val random: Random,
    /** Makes the monsters stronger and more numerous. */
    private val threat: Double = THREATS[difficulty][heroes - 1],
) {
    enum class Role(val life: Int, val attack: Int, val armor: Int, val range: Int) {
        /** Power: strikes every monster in the room. */
        WARRIOR(8, 3, 2, 0),

        /** Power: an arrow with three more dice. */
        ARCHER(6, 2, 1, 2),

        /** Power: heals all those in the room. */
        HEALER(6, 2, 1, 0),

        /** Traps do nothing to them. Power: two more actions. */
        SCOUT(6, 2, 1, 0),

        /** Power: lightning on every monster in sight. */
        SHAMAN(5, 2, 1, 1),
    }

    enum class Beast(val life: Int, val attack: Int, val armor: Int, val steps: Int) {
        SPIDER(1, 1, 0, 2), SNAKE(1, 2, 0, 1), JAGUAR(2, 2, 0, 2), MUMMY(3, 2, 1, 1), STATUE(4, 3, 2, 1), SERPENT(8, 4, 1, 1)
    }

    enum class Content { NOTHING, CHEST, SHRINE, KEY, STAIRS }
    enum class Loot { BLADE, SHIELD, POTION, HEART, TORCH, ENERGY }

    class Hero(val role: Role) {
        var room = 0
        var life = role.life
        var maximum = role.life
        var attack = role.attack
        var armor = role.armor
        var potions = 1
        var energy = 1
        val standing get() = life > 0
    }

    class Monster(val beast: Beast, var room: Int, var life: Int) {
        /** Monsters sleep until their room is found. */
        var awake = false
    }

    class Room {
        val doors = mutableSetOf<Int>()
        var content = Content.NOTHING
        var trap = false
        var explored = false
    }

    /** Something to tell, with the [dice] that hit and the [value] that matters. */
    data class Event(val kind: String, val hero: Int = -1, val beast: Beast? = null, val value: Int = 0, val dice: List<Int> = emptyList(), val loot: Loot? = null)

    val party = Role.entries.shuffled(random).let { roles -> List(heroes) { Hero(roles[it % roles.size]) } }
    var rooms = List(SIZE * SIZE) { Room() }
        private set
    var monsters = mutableListOf<Monster>()
        private set
    var floor = 0
        private set
    var light = 36 - difficulty * 3 - heroes * 2
        private set
    var hasKey = false
        private set
    var current = 0
        private set
    var actions = ACTIONS
        private set
    var round = 1
        private set
    var won = false
        private set
    var lost = false
        private set
    val events = mutableListOf<Event>()

    init {
        enter()
    }

    val over get() = won || lost
    val hero get() = party[current]
    private fun links(room: Int): Iterable<Int> = rooms[room].doors
    fun monstersIn(room: Int) = monsters.filter { it.room == room && it.awake }

    /** Builds the next floor, and brings everyone to its entrance. */
    private fun enter() {
        floor++
        hasKey = false
        rooms = List(SIZE * SIZE) { Room() }
        fun join(a: Int, b: Int) {
            rooms[a].doors += b
            rooms[b].doors += a
        }
        fun around(room: Int) = listOf(room - SIZE, room + SIZE, room - 1, room + 1)
            .filter { it in rooms.indices && abs(it / SIZE - room / SIZE) + abs(it % SIZE - room % SIZE) == 1 }
        val start = SIZE * SIZE - 1 - random.nextInt(SIZE)
        // A maze, with a few more doors so that there are several ways.
        val reached = mutableListOf(start)
        while (reached.size < rooms.size) {
            val room = reached[if (random.nextInt(3) == 0) random.nextInt(reached.size) else reached.size - 1]
            val next = around(room).filter { it !in reached }.randomOrNull(random)
            if (next == null) reached.add(0, reached.removeLast()) else {
                join(room, next)
                reached += next
            }
        }
        repeat(4) { rooms.indices.toList().random(random).let { join(it, around(it).random(random)) } }
        val far = Steps.distances(start, ::links)
        val places = rooms.indices.filter { it != start }.shuffled(random).toMutableList()
        fun pick(distance: Int) = places.filter { far.getValue(it) >= distance }.ifEmpty { places }.first().also { places -= it }
        val stairs = pick(minOf(4, far.values.max()))
        val key = pick(3)
        rooms[stairs].content = Content.STAIRS
        if (floor < FLOORS) rooms[key].content = Content.KEY
        repeat(3 + heroes / 2) { rooms[pick(1)].content = Content.CHEST }
        rooms[pick(2)].content = Content.SHRINE
        repeat(4) { rooms[places.random(random)].trap = true }

        monsters = mutableListOf()
        fun add(beast: Beast, room: Int) {
            monsters += Monster(beast, room, if (beast == Beast.SERPENT) (4 + heroes * maxOf(1.0, 2 + threat)).toInt() else life(beast))
        }
        val quiet = rooms.indices.filter { far.getValue(it) >= 2 && it != stairs }
        repeat((floor + heroes * (1 + threat / 4) + random.nextDouble()).toInt()) { add(wild(), quiet.random(random)) }
        add(if (floor == 1) Beast.JAGUAR else Beast.MUMMY, if (floor < FLOORS) key else stairs)
        if (floor == FLOORS) add(Beast.SERPENT, stairs)

        for (member in party) {
            member.room = start
            // Someone alone has nobody to help them up.
            if (heroes == 1) member.potions += 2
            if (floor > 1) {
                member.life = minOf(member.maximum, maxOf(member.life, 0) + 3)
                member.energy = minOf(ENERGY, member.energy + 1)
            }
        }
        rooms[start].explored = true
        events += Event("FLOOR", value = floor)
    }

    private fun life(beast: Beast) = (beast.life + more(0.3)).coerceAtLeast(1)

    /** Zero, one or more, for [rate] times the threat on average. */
    private fun more(rate: Double) = Math.floor(threat * rate + random.nextDouble()).toInt()

    private fun wild() = when (floor) {
        1 -> listOf(Beast.SPIDER, Beast.SPIDER, Beast.SNAKE, Beast.SNAKE, Beast.JAGUAR)
        2 -> listOf(Beast.SPIDER, Beast.SNAKE, Beast.JAGUAR, Beast.JAGUAR, Beast.MUMMY)
        else -> listOf(Beast.SNAKE, Beast.JAGUAR, Beast.MUMMY, Beast.MUMMY, Beast.STATUE)
    }.random(random)

    private fun roll(count: Int, atLeast: Int) = List(count) { random.nextInt(6) + 1 }.let { dice -> dice to dice.count { it >= atLeast } }

    /** Rooms in a straight line from [room] through open doors, no further than [range], among those already found. */
    fun sight(room: Int, range: Int): List<Int> {
        val seen = mutableListOf(room)
        for (step in listOf(-SIZE, SIZE, -1, 1)) {
            var at = room
            repeat(range) {
                val next = at + step
                if (next !in rooms[at].doors || !rooms[next].explored) return@repeat
                // A blocked way stays blocked, since the next step starts from the same room.
                seen += next
                at = next
            }
        }
        return seen.distinct()
    }

    fun moves() = if (actions > 0) rooms[hero.room].doors.toList() else emptyList()
    fun targets() = if (actions > 0) sight(hero.room, hero.role.range).filter { monstersIn(it).isNotEmpty() } else emptyList()
    fun fallen() = if (actions > 0) party.indices.filter { !party[it].standing && party[it].room == hero.room } else emptyList()
    val canOpen get() = actions > 0 && monstersIn(hero.room).isEmpty() && rooms[hero.room].content in listOf(Content.CHEST, Content.SHRINE, Content.KEY)
    val canDrink get() = actions > 0 && hero.potions > 0 && hero.life < hero.maximum
    val canDescend get() = floor < FLOORS && hasKey && rooms[hero.room].content == Content.STAIRS && party.all { !it.standing || it.room == hero.room }
    val canUsePower get() = hero.standing && hero.energy > 0 && when (hero.role) {
        Role.WARRIOR -> monstersIn(hero.room).isNotEmpty()
        Role.ARCHER -> targets().isNotEmpty()
        Role.HEALER -> party.any { it.room == hero.room && it.standing && it.life < it.maximum }
        Role.SCOUT -> true
        Role.SHAMAN -> sight(hero.room, POWER_RANGE).any { monstersIn(it).isNotEmpty() }
    } && (actions > 0 || hero.role == Role.SCOUT)

    private fun check(allowed: Boolean) {
        if (over || !allowed) throw IllegalMoveException("ILLEGAL_MOVE")
    }

    fun move(room: Int) {
        check(room in moves())
        actions--
        hero.room = room
        val entered = rooms[room]
        if (entered.explored) return
        entered.explored = true
        monsters.filter { it.room == room }.forEach { it.awake = true }
        monstersIn(room).firstOrNull()?.let { events += Event("FOUND", current, it.beast, monstersIn(room).size) }
        if (!entered.trap) return
        entered.trap = false
        if (hero.role == Role.SCOUT) {
            events += Event("DISARMED", current)
            return
        }
        val (dice, hits) = roll(3, 4)
        hurt(current, hits)
        events += Event("TRAP", current, value = hits, dice = dice)
    }

    private fun hurt(index: Int, damage: Int) {
        val member = party[index]
        member.life = (member.life - damage).coerceAtLeast(0)
        if (member.standing) return
        if (damage > 0) events += Event("FELL", index)
        if (party.none { it.standing }) lost = true
        if (index == current) actions = 0
    }

    private fun strike(monster: Monster, count: Int) {
        val (dice, hits) = roll(count, 4)
        val damage = (hits - roll(monster.beast.armor, 5).second).coerceAtLeast(0)
        monster.life -= damage
        events += Event(if (monster.life > 0) "STRIKE" else "KILL", current, monster.beast, damage, dice)
        if (monster.life > 0) return
        monsters -= monster
        hero.energy = minOf(ENERGY, hero.energy + 1)
        if (monster.beast == Beast.SERPENT) won = true
    }

    /** The one that is the closest to fall is aimed at. */
    fun attack(room: Int) {
        check(room in targets())
        actions--
        strike(monstersIn(room).minBy { it.life }, hero.attack)
    }

    fun power(room: Int = -1) {
        check(canUsePower && (hero.role != Role.ARCHER || room in targets()))
        hero.energy--
        if (hero.role != Role.SCOUT) actions--
        events += Event("POWER", current)
        when (hero.role) {
            Role.WARRIOR -> monstersIn(hero.room).forEach { strike(it, hero.attack + 1) }
            Role.ARCHER -> strike(monstersIn(room).maxBy { it.life }, hero.attack + 3)
            Role.HEALER -> party.filter { it.room == hero.room && it.standing }.forEach { it.life = minOf(it.maximum, it.life + 3) }
            Role.SCOUT -> actions += 2
            Role.SHAMAN -> sight(hero.room, POWER_RANGE).flatMap(::monstersIn).forEach { strike(it, hero.attack) }
        }
    }

    /** Opens a chest, prays at a shrine or takes the key. */
    fun open() {
        check(canOpen)
        actions--
        val room = rooms[hero.room]
        when (room.content) {
            Content.KEY -> {
                hasKey = true
                events += Event("KEY", current)
            }
            Content.SHRINE -> {
                party.filter { it.room == hero.room }.forEach { it.life = minOf(it.maximum, it.life + 4) }
                events += Event("PRAYED", current)
            }
            else -> {
                val loot = listOf(Loot.BLADE, Loot.BLADE, Loot.SHIELD, Loot.POTION, Loot.POTION, Loot.HEART, Loot.TORCH, Loot.TORCH, Loot.ENERGY).random(random)
                when (loot) {
                    Loot.BLADE -> hero.attack++
                    Loot.SHIELD -> hero.armor++
                    Loot.POTION -> hero.potions++
                    Loot.HEART -> {
                        hero.maximum += 2
                        hero.life += 2
                    }
                    Loot.TORCH -> light += 4
                    Loot.ENERGY -> hero.energy = ENERGY
                }
                events += Event("LOOT", current, loot = loot)
            }
        }
        room.content = Content.NOTHING
    }

    fun drink() {
        check(canDrink)
        actions--
        hero.potions--
        hero.life = minOf(hero.maximum, hero.life + 4)
        events += Event("DRANK", current)
    }

    fun raise(index: Int) {
        check(index in fallen())
        actions--
        party[index].life = 2
        events += Event("RAISED", index)
    }

    fun descend() {
        check(canDescend)
        enter()
        current = 0
        actions = ACTIONS
    }

    /** The next hero, or the monsters after the last one. */
    fun endTurn() {
        check(true)
        do {
            current++
            if (current == party.size) {
                beasts()
                current = 0
                round++
            }
        } while (!lost && !party[current].standing)
        actions = ACTIONS
    }

    private fun beasts() {
        for (monster in monsters.filter { it.awake }) {
            var attacked = false
            repeat(monster.beast.steps) {
                if (attacked || lost) return@repeat
                val prey = party.indices.filter { party[it].standing && party[it].room == monster.room }
                if (prey.isEmpty()) {
                    val far = Steps.distances(monster.room, ::links)
                    val nearest = party.filter { it.standing }.minByOrNull { far.getValue(it.room) } ?: return@repeat
                    if (far.getValue(nearest.room) <= 5) monster.room = Steps.toward(monster.room, nearest.room, ::links) ?: monster.room
                    return@repeat
                }
                attacked = true
                for (index in prey.shuffled(random).take(if (monster.beast == Beast.SERPENT) maxOf(2, heroes - 1) else 1)) {
                    val (dice, hits) = roll((monster.beast.attack + more(0.25)).coerceAtLeast(1), 4)
                    val damage = (hits - roll(party[index].armor, 5).second).coerceAtLeast(0)
                    events += Event("BITE", index, monster.beast, damage, dice)
                    if (damage > 0) hurt(index, damage)
                }
            }
        }
        light--
        if (light <= 0) {
            lost = true
            events += Event("DARK")
        }
        // Dawdling attracts newcomers.
        if (!lost && round % (6 - difficulty) == 0) rooms.indices.filter { room -> rooms[room].explored && party.none { it.room == room } }.randomOrNull(random)?.let {
            val beast = wild()
            monsters += Monster(beast, it, life(beast)).also { new -> new.awake = true }
            events += Event("COMES", beast = monsters.last().beast)
        }
    }

    companion object {
        const val SIZE = 5
        const val FLOORS = 3
        const val ACTIONS = 3
        const val ENERGY = 3
        private const val POWER_RANGE = 2

        /** By difficulty, then by number of heroes, so that bots win 75, 50 or 25 % of their games. */
        private val THREATS = listOf(
            listOf(-3.5, 3.5, 5.5, 6.8, 6.7),
            listOf(-2.8, 4.5, 6.0, 7.3, 7.5),
            listOf(-2.0, 5.2, 6.7, 7.7, 7.6),
        )
    }
}

/** Plays a hero with what the whole party has seen, and never looks into rooms that are not explored. */
object RuinsBot {
    /** Does one thing. */
    fun act(game: Ruins) {
        val hero = game.hero
        if (game.canDescend) return game.descend()
        if (game.actions == 0 && !(game.canUsePower && hero.role == Ruins.Role.SCOUT && game.monstersIn(hero.room).isNotEmpty())) return game.endTurn()
        if (hero.life <= hero.maximum / 2 - 1 && game.canDrink) return game.drink()
        game.fallen().firstOrNull()?.let { return game.raise(it) }
        val targets = game.targets()
        if (game.canUsePower) when (hero.role) {
            Ruins.Role.WARRIOR -> if (game.monstersIn(hero.room).let { it.size > 1 || it[0].life > 2 }) return game.power()
            Ruins.Role.ARCHER -> targets.firstOrNull { room -> game.monstersIn(room).any { it.life > 2 } }?.let { return game.power(it) }
            Ruins.Role.HEALER -> if (game.party.filter { it.room == hero.room && it.standing }.sumOf { minOf(3, it.maximum - it.life) } >= 4) return game.power()
            Ruins.Role.SCOUT -> if (game.actions == 0) return game.power()
            Ruins.Role.SHAMAN -> if (game.sight(hero.room, 2).flatMap(game::monstersIn).let { it.size > 1 || it[0].life > 2 }) return game.power()
        }
        targets.maxByOrNull { if (it == hero.room) 1 else 0 }?.let { return game.attack(it) }
        val rooms = game.rooms
        if (game.canOpen && (rooms[hero.room].content != Ruins.Content.SHRINE || game.party.sumOf { if (it.room == hero.room) it.maximum - it.life else 0 } >= 4)) return game.open()

        // Only known rooms are walked through, up to the doors that nobody has opened.
        val links = { room: Int -> if (rooms[room].explored) rooms[room].doors else emptySet() }
        val far = Steps.distances(hero.room, links)
        fun nearest(wanted: (Int) -> Boolean) = far.keys.filter { it != hero.room && wanted(it) }.minByOrNull { far.getValue(it) }
        val stairs = rooms.indices.firstOrNull { rooms[it].explored && rooms[it].content == Ruins.Content.STAIRS }
        val leaving = game.floor < Ruins.FLOORS && game.hasKey && stairs != null
        if (leaving && hero.room == stairs) return game.endTurn()
        val goal = nearest { room -> game.party.any { !it.standing && it.room == room } }
            ?: nearest { game.monstersIn(it).isNotEmpty() && far.getValue(it) <= 3 }
            ?: nearest { rooms[it].explored && rooms[it].content == Ruins.Content.CHEST && far.getValue(it) <= 4 }
            ?: (if (leaving) stairs else null)
            ?: nearest { rooms[it].explored && rooms[it].content == Ruins.Content.KEY }
            ?: nearest { game.monstersIn(it).any { monster -> monster.beast == Ruins.Beast.SERPENT } }
            ?: nearest { !rooms[it].explored }
        val step = goal?.let { Steps.toward(hero.room, it) { room -> if (room == it) rooms[room].doors else links(room) } }
        if (step == null) game.endTurn() else game.move(step)
    }
}
