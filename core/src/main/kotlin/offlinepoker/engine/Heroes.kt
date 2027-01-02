package offlinepoker.engine

import java.util.Random

/**
 * Everyone gathers a company of heroes to slay monsters. Cards that are played can be challenged by the others, and any
 * roll can be modified by anyone, so that the game often waits for several [answers].
 */
class Heroes(val players: Int, private val random: Random) {
    enum class Guild {
        /** One more on attacks. */
        FIGHTER,

        /** One more action on turns that begin with at most three cards. */
        RANGER,

        /** Two more when one of their cards is challenged, or when they challenge. */
        GUARDIAN,

        /** Draws a card after playing a spell. */
        WIZARD,

        /** Steals a card at the start of a turn, half of the time. */
        THIEF,

        /** One more on the rolls of the heroes. */
        BARD,
    }

    enum class Gift(val aimed: Boolean = false, val atHero: Boolean = false) {
        DRAW, HAUL, PILFER(true), PILLAGE(true), SLAY(true, true), LURE(true, true), HEX, INSPIRE, SALVAGE, RALLY
    }

    /** A hero uses their gift with a roll of at least [roll]. */
    enum class Hero(val guild: Guild, val roll: Int, val gift: Gift) {
        BRUTUS(Guild.FIGHTER, 9, Gift.SLAY), OLGA(Guild.FIGHTER, 6, Gift.DRAW), TANCREDE(Guild.FIGHTER, 6, Gift.INSPIRE), MONA(Guild.FIGHTER, 8, Gift.RALLY),
        ARTEMIS(Guild.RANGER, 9, Gift.SLAY), ROBIN(Guild.RANGER, 9, Gift.HAUL), SYLVA(Guild.RANGER, 5, Gift.DRAW), HAWK(Guild.RANGER, 5, Gift.INSPIRE),
        ROLAND(Guild.GUARDIAN, 7, Gift.HEX), ALMA(Guild.GUARDIAN, 6, Gift.SALVAGE), BASTIEN(Guild.GUARDIAN, 7, Gift.INSPIRE), IRMA(Guild.GUARDIAN, 6, Gift.DRAW),
        MERLINA(Guild.WIZARD, 10, Gift.LURE), IGNIS(Guild.WIZARD, 9, Gift.SLAY), NOX(Guild.WIZARD, 8, Gift.HEX), ZEPHYR(Guild.WIZARD, 8, Gift.HAUL),
        FILOU(Guild.THIEF, 5, Gift.PILFER), LUPIN(Guild.THIEF, 8, Gift.PILLAGE), CARMEN(Guild.THIEF, 10, Gift.LURE), VESPER(Guild.THIEF, 6, Gift.PILFER),
        LYRA(Guild.BARD, 7, Gift.RALLY), OSCAR(Guild.BARD, 7, Gift.PILFER), MELODIE(Guild.BARD, 5, Gift.SALVAGE), FIFRE(Guild.BARD, 6, Gift.DRAW),
    }

    enum class Kind { HERO, RING, CHAIN, MASK, FIREBALL, FEAST, BLESSING, AWAKENING, MODIFIER, CHALLENGE }

    /** [value] is that of a modifier, which can be added or taken away. */
    data class Card(val kind: Kind, val hero: Hero? = null, val guild: Guild? = null, val value: Int = 0) {
        val isSpell get() = kind == Kind.FIREBALL || kind == Kind.FEAST || kind == Kind.BLESSING || kind == Kind.AWAKENING
        val code get() = kind.name + (hero?.let { ":$it" } ?: guild?.let { ":$it" } ?: if (value > 0) ":$value" else "")
    }

    enum class Penalty { LOSE_HERO, LOSE_CARDS, NONE }
    enum class Reward { ATTACK, GIFTS, CARD, ACTION, CHALLENGE }

    /** Slain with at least [slay]. Nothing good happens with [fail] or less. */
    enum class Monster(val heroes: Int, val slay: Int, val fail: Int, val penalty: Penalty, val reward: Reward) {
        TROLL(2, 10, 5, Penalty.LOSE_HERO, Reward.ATTACK), GHOST(2, 10, 6, Penalty.LOSE_CARDS, Reward.GIFTS), SPIDER(3, 9, 5, Penalty.LOSE_CARDS, Reward.CARD),
        YETI(3, 9, 6, Penalty.LOSE_HERO, Reward.CHALLENGE), OGRE(3, 10, 4, Penalty.LOSE_CARDS, Reward.ACTION), HYDRA(3, 9, 6, Penalty.LOSE_HERO, Reward.GIFTS),
        KRAKEN(3, 9, 5, Penalty.LOSE_CARDS, Reward.ACTION), DRAGON(3, 10, 6, Penalty.LOSE_HERO, Reward.ATTACK), VAMPIRE(3, 10, 5, Penalty.LOSE_CARDS, Reward.CARD),
        GOLEM(2, 11, 3, Penalty.NONE, Reward.CHALLENGE), MINOTAUR(3, 9, 5, Penalty.LOSE_HERO, Reward.ATTACK), SCORPION(2, 10, 5, Penalty.LOSE_CARDS, Reward.GIFTS),
    }

    class Fellow(val hero: Hero) {
        var item: Card? = null
        var used = false

        /** A newcomer can use their gift without spending an action. */
        var fresh = true
        val guild get() = item?.guild ?: hero.guild
    }

    inner class Seat(val leader: Guild) {
        val hand = mutableListOf<Card>()
        val company = mutableListOf<Fellow>()
        val trophies = mutableListOf<Monster>()

        /** Whether the others already know that the six guilds are gathered. */
        internal var announced = false
        val guilds get() = (company.map { it.guild } + leader).toSet()

        /** The six guilds win at the next turn, for a company that has slain enough monsters. */
        val complete get() = guilds.size == Guild.entries.size && trophies.size >= GUILD_TROPHIES
        fun rewards(reward: Reward) = trophies.count { it.reward == reward }
    }

    enum class Phase { PLAY, CHALLENGE, MODIFY, OVER }

    /** A card that waits for a challenge, with what it aims at. */
    class Played(val seat: Int, val card: Card, val target: Int, val index: Int)

    /** Two dice, and what they are for: a hero of the company, or else a monster. */
    class Roll(val seat: Int, val fellow: Int, val monster: Int, val target: Int, val index: Int, val dice: List<Int>, val bonus: Int, val need: Int) {
        var modifiers = 0
        val total get() = dice.sum() + bonus + modifiers
    }

    data class Event(
        val kind: String, val seat: Int, val card: String? = null, val other: Int = -1, val dice: List<Int> = emptyList(),
        val otherDice: List<Int> = emptyList(), val total: Int = 0, val need: Int = 0, val success: Boolean = false, val value: Int = 0,
    )

    private val deck = ArrayDeque<Card>()
    val discard = mutableListOf<Card>()
    private val lairs = ArrayDeque(Monster.entries.shuffled(random))
    val monsters = MutableList(3) { lairs.removeFirst() }
    val seats: List<Seat>
    var current = random.nextInt(players)
        private set
    var actions = 0
        private set

    /** Added to all the rolls of this turn. */
    var inspiration = 0
        private set
    var phase = Phase.PLAY
        private set
    var played: Played? = null
        private set
    var rolled: Roll? = null
        private set

    /** Those who still can challenge or modify, which is secret. */
    val answers = mutableSetOf<Int>()
    var winner = -1
        private set
    var turns = 0
        private set
    val events = mutableListOf<Event>()

    init {
        val heroes = Hero.entries + Hero.entries.filter { it.roll in 5..7 }
        deck += (
            heroes.map { Card(Kind.HERO, it) } + List(4) { Card(Kind.RING) } + List(3) { Card(Kind.CHAIN) } + Guild.entries.map { Card(Kind.MASK, guild = it) } +
                List(3) { Card(Kind.FIREBALL) } + List(3) { Card(Kind.FEAST) } + List(3) { Card(Kind.BLESSING) } + List(3) { Card(Kind.AWAKENING) } +
                listOf(1, 1, 1, 1, 2, 2, 2, 2, 2, 2, 3, 3, 3, 3, 4, 4).map { Card(Kind.MODIFIER, value = it) } + List(10) { Card(Kind.CHALLENGE) }
            ).shuffled(random)
        val leaders = Guild.entries.shuffled(random)
        seats = List(players) { Seat(leaders[it]) }
        for (seat in 0 until players) draw(seat, 5)
        beginTurn()
    }

    val seat get() = seats[current]
    val over get() = phase == Phase.OVER

    private fun draw(seat: Int, count: Int) = repeat(count) {
        if (deck.isEmpty()) {
            deck += discard.shuffled(random)
            discard.clear()
        }
        deck.removeFirstOrNull()?.let { seats[seat].hand += it }
    }

    private fun beginTurn() {
        // The others had a whole round to break the six guilds up.
        if (seat.complete) return win()
        turns++
        inspiration = 0
        actions = 3 + seat.rewards(Reward.ACTION) + if (seat.leader == Guild.RANGER && seat.hand.size <= 3) 1 else 0
        seat.company.forEach { it.used = false }
        draw(current, seat.rewards(Reward.CARD))
        if (seat.leader == Guild.THIEF && random.nextBoolean()) (seats.indices - current).filter { seats[it].hand.isNotEmpty() }.randomOrNull(random)?.let {
            steal(it)
            events += Event("LEADER_STEALS", current, other = it)
        }
    }

    private fun steal(from: Int) {
        val hand = seats[from].hand
        if (hand.isNotEmpty()) seat.hand += hand.removeAt(random.nextInt(hand.size))
    }

    private fun check(allowed: Boolean) {
        if (!allowed) throw IllegalMoveException("ILLEGAL_MOVE")
    }

    fun drawCard() {
        check(phase == Phase.PLAY && actions > 0)
        actions--
        draw(current, 1)
        settle()
    }

    /** Swaps the whole hand for five cards. */
    fun renew() {
        check(phase == Phase.PLAY && actions >= 3)
        actions -= 3
        discard += seat.hand
        seat.hand.clear()
        draw(current, 5)
        events += Event("RENEWED", current)
        settle()
    }

    /** Whether the card can be played now on the hero [index] of [target], when it needs one. */
    fun playable(card: Card, target: Int = -1, index: Int = -1): Boolean {
        fun fellow() = seats.getOrNull(target)?.company?.getOrNull(index)
        return phase == Phase.PLAY && actions > 0 && when (card.kind) {
            Kind.HERO, Kind.FEAST, Kind.BLESSING -> true
            Kind.AWAKENING -> discard.any { it.kind == Kind.HERO }
            Kind.RING, Kind.MASK -> target == current && fellow()?.item == null && fellow() != null
            Kind.CHAIN -> target != current && fellow()?.item == null && fellow() != null
            Kind.FIREBALL -> target != current && fellow() != null
            Kind.MODIFIER, Kind.CHALLENGE -> false
        }
    }

    fun play(index: Int, target: Int = -1, fellow: Int = -1) {
        val card = seat.hand.getOrNull(index) ?: throw IllegalMoveException("ILLEGAL_MOVE")
        check(playable(card, target, fellow))
        actions--
        seat.hand.removeAt(index)
        played = Played(current, card, target, fellow)
        phase = Phase.CHALLENGE
        answers += seats.indices.filter { i -> i != current && seats[i].hand.any { it.kind == Kind.CHALLENGE } }
    }

    fun use(index: Int, target: Int = -1, fellow: Int = -1) {
        val user = seat.company.getOrNull(index) ?: throw IllegalMoveException("ILLEGAL_MOVE")
        check(phase == Phase.PLAY && !user.used && user.item?.kind != Kind.CHAIN && (user.fresh || actions > 0))
        val gift = user.hero.gift
        check(!gift.aimed || (target in seats.indices && target != current && (!gift.atHero || fellow in seats[target].company.indices)))
        if (!user.fresh) actions--
        user.used = true
        user.fresh = false
        roll(index, -1, target, fellow, giftBonus(current, user), user.hero.roll)
    }

    internal fun giftBonus(seat: Int, fellow: Fellow) = seats[seat].let {
        inspiration + it.rewards(Reward.GIFTS) + (if (it.leader == Guild.BARD) 1 else 0) + if (fellow.item?.kind == Kind.RING) 2 else 0
    }

    internal fun attackBonus(seat: Int) = inspiration + seats[seat].rewards(Reward.ATTACK) + if (seats[seat].leader == Guild.FIGHTER) 1 else 0

    fun canAttack(index: Int) = phase == Phase.PLAY && actions >= 2 && index in monsters.indices && seat.company.size >= monsters[index].heroes

    fun attack(index: Int) {
        check(canAttack(index))
        actions -= 2
        roll(-1, index, -1, -1, attackBonus(current), monsters[index].slay)
    }

    private fun roll(fellow: Int, monster: Int, target: Int, index: Int, bonus: Int, need: Int) {
        rolled = Roll(current, fellow, monster, target, index, List(2) { random.nextInt(6) + 1 }, bonus, need)
        phase = Phase.MODIFY
        askAll()
    }

    private fun askAll() {
        answers.clear()
        answers += seats.indices.filter { i -> seats[i].hand.any { it.kind == Kind.MODIFIER } }
    }

    fun pass(player: Int) {
        check(player in answers)
        answers -= player
    }

    /** Goes on once nobody can answer any more. */
    fun proceed() {
        check(answers.isEmpty())
        if (phase == Phase.CHALLENGE) resolve() else if (phase == Phase.MODIFY) finishRoll()
    }

    fun challenge(player: Int) {
        check(phase == Phase.CHALLENGE && player in answers)
        answers.clear()
        val card = seats[player].hand.first { it.kind == Kind.CHALLENGE }
        seats[player].hand -= card
        discard += card
        val dice = List(2) { List(2) { random.nextInt(6) + 1 } }
        fun bonus(seat: Int) = (if (seats[seat].leader == Guild.GUARDIAN) 2 else 0) + seats[seat].rewards(Reward.CHALLENGE)
        // The challenger wins ties.
        val stopped = dice[0].sum() + bonus(player) >= dice[1].sum() + bonus(current)
        events += Event("CHALLENGE", player, played!!.card.code, current, dice[0], dice[1], success = stopped)
        if (!stopped) return resolve()
        discard += played!!.card
        played = null
        phase = Phase.PLAY
        settle()
    }

    fun modify(player: Int, value: Int, plus: Boolean) {
        check(phase == Phase.MODIFY && player in answers)
        val card = seats[player].hand.firstOrNull { it.kind == Kind.MODIFIER && it.value == value }
        check(card != null)
        seats[player].hand -= card!!
        discard += card
        rolled!!.modifiers += if (plus) value else -value
        events += Event("MODIFY", player, value = if (plus) value else -value, total = rolled!!.total)
        // Everyone may answer again.
        askAll()
    }

    private fun resolve() {
        val (card, target, index) = played!!.let { Triple(it.card, it.target, it.index) }
        played = null
        phase = Phase.PLAY
        events += Event("PLAY", current, card.code, target)
        val fellow = seats.getOrNull(target)?.company?.getOrNull(index)
        when (card.kind) {
            Kind.HERO -> seat.company += Fellow(card.hero!!)
            Kind.RING, Kind.MASK, Kind.CHAIN -> fellow!!.item = card
            Kind.FIREBALL -> destroy(target, index)
            Kind.FEAST -> draw(current, 3)
            Kind.BLESSING -> inspiration += 2
            Kind.AWAKENING -> salvage()
            else -> Unit
        }
        if (card.isSpell) {
            discard += card
            if (seat.leader == Guild.WIZARD) draw(current, 1)
        }
        settle()
    }

    private fun salvage() {
        val card = discard.lastOrNull { it.kind == Kind.HERO } ?: return
        discard -= card
        seat.hand += card
    }

    private fun destroy(seat: Int, index: Int) {
        val fellow = seats[seat].company.removeAt(index)
        discard += Card(Kind.HERO, fellow.hero)
        fellow.item?.let { discard += it }
        events += Event("DESTROYED", seat, "HERO:${fellow.hero}")
    }

    private fun finishRoll() {
        val roll = rolled!!
        rolled = null
        phase = Phase.PLAY
        val success = roll.total >= roll.need
        if (roll.monster >= 0) {
            val monster = monsters[roll.monster]
            events += Event("ATTACK", current, monster.name, dice = roll.dice, total = roll.total, need = roll.need, success = success)
            if (success) {
                seat.trophies += monster
                // There is always something to hunt, even if it has been seen before.
                if (lairs.isEmpty()) lairs += (Monster.entries - monsters.toSet()).shuffled(random)
                monsters[roll.monster] = lairs.removeFirst()
            } else if (roll.total <= monster.fail) when (monster.penalty) {
                Penalty.LOSE_HERO -> seat.company.indices.toList().randomOrNull(random)?.let { destroy(current, it) }
                Penalty.LOSE_CARDS -> lose(current, 2)
                Penalty.NONE -> Unit
            }
            return settle()
        }
        val fellow = seat.company[roll.fellow]
        events += Event("GIFT", current, "HERO:${fellow.hero}", roll.target, roll.dice, total = roll.total, need = roll.need, success = success)
        if (success) when (fellow.hero.gift) {
            Gift.DRAW -> draw(current, 1 + if (fellow.hero.roll > 5) 1 else 0)
            Gift.HAUL -> draw(current, 3)
            Gift.PILFER -> steal(roll.target)
            Gift.PILLAGE -> repeat(2) { steal(roll.target) }
            Gift.SLAY -> destroy(roll.target, roll.index)
            Gift.LURE -> seat.company += seats[roll.target].company.removeAt(roll.index).also {
                it.used = true
                it.fresh = false
            }
            Gift.HEX -> (seats.indices - current).forEach { lose(it, 1) }
            Gift.INSPIRE -> inspiration += 2
            Gift.SALVAGE -> salvage()
            Gift.RALLY -> {
                draw(current, 1)
                actions++
            }
        }
        settle()
    }

    private fun lose(seat: Int, count: Int) = repeat(count) {
        val hand = seats[seat].hand
        if (hand.isNotEmpty()) discard += hand.removeAt(random.nextInt(hand.size))
    }

    /** Looks for a winner, and ends the turn of someone who has nothing left to do. */
    private fun settle() {
        if (seat.complete && !seat.announced) events += Event("GUILDS", current)
        seat.announced = seat.complete
        if (seat.trophies.size >= TROPHIES) win()
        else if (actions == 0 && seat.company.none { it.fresh && it.item?.kind != Kind.CHAIN }) endTurn()
    }

    private fun win() {
        winner = current
        phase = Phase.OVER
    }

    fun endTurn() {
        check(phase == Phase.PLAY)
        seat.company.forEach { it.fresh = false }
        current = (current + 1) % players
        beginTurn()
    }

    companion object {
        /** Monsters to slay. */
        const val TROPHIES = 4

        /** Monsters to slay with the six guilds. */
        const val GUILD_TROPHIES = 2
    }
}

/** Knows its own hand, and how many cards the others have. */
object HeroBot {
    private fun chance(need: Int) = (1..6).sumOf { a -> (1..6).count { a + it >= need } } / 36.0

    /** The rival who is the closest to win, or anyone for a weak bot. */
    private fun danger(seat: Heroes.Seat) = maxOf(seat.trophies.size * 1.5, if (seat.complete) 9.0 else seat.guilds.size.toDouble()) + seat.hand.size * 0.05

    /** Does one thing during a turn. The values of the choices come from games of the bot against itself. */
    fun act(game: Heroes, level: BotLevel, random: Random) {
        val me = game.current
        val seat = game.seat
        val rivals = (game.seats.indices - me).sortedByDescending { if (level == BotLevel.EASY) random.nextDouble() else danger(game.seats[it]) }
        // The best hero to take away: one who is alone in their guild.
        val prey = rivals.firstOrNull { game.seats[it].company.isNotEmpty() }
        val victim = prey?.let { rival -> game.seats[rival].company.let { all -> all.indices.maxBy { i -> (if (all.count { it.guild == all[i].guild } == 1) 5 else 0) + (if (all[i].item?.kind == Heroes.Kind.CHAIN) -3 else 0) } } } ?: -1
        val loot = rivals.maxByOrNull { game.seats[it].hand.size }?.takeIf { game.seats[it].hand.isNotEmpty() }

        fun gift(index: Int): Double {
            val fellow = seat.company[index]
            if (fellow.used || fellow.item?.kind == Heroes.Kind.CHAIN || (!fellow.fresh && game.actions == 0)) return 0.0
            val worth = when (fellow.hero.gift) {
                Heroes.Gift.DRAW -> 1.7
                Heroes.Gift.HAUL -> 3.0
                Heroes.Gift.PILFER -> if (loot == null) 0.0 else 1.5
                Heroes.Gift.PILLAGE -> if (loot == null) 0.0 else 2.7
                Heroes.Gift.SLAY -> if (prey == null) 0.0 else 2.6
                Heroes.Gift.LURE -> if (prey == null) 0.0 else 4.0
                Heroes.Gift.HEX -> 1.5
                Heroes.Gift.INSPIRE -> if (game.actions >= (if (fellow.fresh) 2 else 3) && seat.company.size > 1) 1.6 else 0.3
                Heroes.Gift.SALVAGE -> if (game.discard.any { it.kind == Heroes.Kind.HERO }) 1.3 else 0.0
                Heroes.Gift.RALLY -> 2.0
            }
            return worth * chance(fellow.hero.roll - game.giftBonus(me, fellow))
        }

        fun use(index: Int) = when {
            seat.company[index].hero.gift.atHero -> game.use(index, prey!!, victim)
            seat.company[index].hero.gift.aimed -> game.use(index, loot!!)
            else -> game.use(index)
        }

        val noise = when (level) { BotLevel.EASY -> 4.0; BotLevel.NORMAL -> 1.2; BotLevel.HARD -> 0.05 }
        val urgent = prey != null && game.seats[prey].complete
        val options = mutableListOf<Pair<Double, () -> Unit>>()
        fun option(value: Double, act: () -> Unit) {
            if (value > 0) options += value + random.nextDouble() * noise to act
        }
        for (i in seat.company.indices) gift(i).let { worth -> option(if (worth > 0 && urgent && seat.company[i].hero.gift.atHero) worth + 15 else if (worth > 0 && seat.company[i].fresh) worth + 3 else worth) { use(i) } }
        if (game.actions > 0) option(0.6) { game.drawCard() }
        if (game.actions >= 3 && seat.hand.size <= 1) option(3.5) { game.renew() }
        val helps = seat.hand.filter { it.kind == Heroes.Kind.MODIFIER }.sumOf { it.value }
        for (i in game.monsters.indices) if (game.canAttack(i)) {
            val odds = chance(game.monsters[i].slay - game.attackBonus(me) - minOf(4, helps))
            option((if (seat.trophies.size == Heroes.TROPHIES - 1) 30.0 else if (seat.trophies.size < Heroes.GUILD_TROPHIES && seat.guilds.size > 4) 15.0 else 7.5) * odds - 1.2) { game.attack(i) }
        }
        if (game.actions > 0) for ((i, card) in seat.hand.withIndex()) when (card.kind) {
            Heroes.Kind.HERO -> option(if (card.hero!!.guild !in seat.guilds) (if (seat.guilds.size == 5) 50.0 else 5.1) else if (seat.company.size < 3) 1.6 else 1.3) { game.play(i) }
            Heroes.Kind.RING -> seat.company.indices.filter { seat.company[it].item == null }.maxByOrNull { seat.company[it].hero.roll }?.let { option(0.6) { game.play(i, me, it) } }
            Heroes.Kind.MASK -> if (card.guild!! !in seat.guilds) seat.company.indices.firstOrNull { j -> seat.company[j].item == null && seat.company.count { it.guild == seat.company[j].guild } + (if (seat.leader == seat.company[j].guild) 1 else 0) > 1 }
                ?.let { option(if (seat.guilds.size == 5) 50.0 else 3.2) { game.play(i, me, it) } }
            Heroes.Kind.CHAIN -> if (prey != null && game.seats[prey].company[victim].item == null) option(1.3) { game.play(i, prey, victim) }
            Heroes.Kind.FIREBALL -> if (prey != null) option(if (danger(game.seats[prey]) >= 5) 20.0 else 0.5) { game.play(i, prey, victim) }
            Heroes.Kind.FEAST -> option(6.0) { game.play(i) }
            Heroes.Kind.BLESSING -> if (game.actions >= 3 && game.monsters.any { seat.company.size >= it.heroes }) option(2.4) { game.play(i) }
            Heroes.Kind.AWAKENING -> if (game.playable(card)) option(1.4) { game.play(i) }
            else -> Unit
        }
        options.maxByOrNull { it.first }?.second?.invoke() ?: game.endTurn()
    }

    /** Answers a card or a roll of someone else, or its own roll. */
    fun answer(game: Heroes, player: Int, level: BotLevel, random: Random) {
        val seat = game.seats[player]
        val rival = game.seat
        val played = game.played
        if (played != null) {
            val guilds = rival.guilds + listOfNotNull(played.card.hero?.guild ?: played.card.guild)
            val wins = (played.card.kind == Heroes.Kind.HERO || played.card.kind == Heroes.Kind.MASK) && guilds.size == 6
            val aimed = played.target == player && played.card.kind != Heroes.Kind.RING
            val care = when {
                wins -> 1.0
                aimed -> 0.7
                guilds.size == 5 && guilds != rival.guilds -> 0.5
                // With many players, somebody else may do it.
                else -> minOf(1.0, 3.0 / game.seats.size - 0.2)
            }
            return if (random.nextDouble() < care * (if (wins) 1.0 else when (level) { BotLevel.EASY -> 0.25; BotLevel.NORMAL -> 0.6; BotLevel.HARD -> 1.0 })) game.challenge(player) else game.pass(player)
        }
        val roll = game.rolled!!
        val mine = roll.seat == player
        val gap = roll.need - roll.total
        val values = seat.hand.filter { it.kind == Heroes.Kind.MODIFIER }.map { it.value }.sorted()
        val monster = game.monsters.getOrNull(roll.monster)
        val serious = monster != null || roll.target == player
        if (mine && gap > 0) {
            values.firstOrNull { it >= gap }?.takeIf { level != BotLevel.EASY || random.nextBoolean() }?.let { return game.modify(player, it, true) }
            if (monster != null && values.sum() >= gap) return game.modify(player, values.last(), true)
            // A little help is enough to escape the worst.
            if (monster != null && roll.total <= monster.fail) values.firstOrNull { roll.total + it > monster.fail }?.let { return game.modify(player, it, true) }
        } else if (!mine && gap <= 0 && serious) {
            val care = if (monster != null && rival.trophies.size == Heroes.TROPHIES - 1) 1.0 else if (level == BotLevel.EASY) 0.2 else if (level == BotLevel.NORMAL) 0.6 else 1.0
            values.firstOrNull { it > -gap }?.takeIf { random.nextDouble() < care }?.let { return game.modify(player, it, false) }
        }
        game.pass(player)
    }
}
