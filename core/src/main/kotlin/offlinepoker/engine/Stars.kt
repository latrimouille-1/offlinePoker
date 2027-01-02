package offlinepoker.engine

import java.util.Random

/** What a card of the star war gives. [trash] lets one remove cards from one's deck, and [hinder] takes a card from the next hand of a rival. */
data class StarGift(val gold: Int = 0, val force: Int = 0, val life: Int = 0, val draw: Int = 0, val trash: Int = 0, val hinder: Int = 0) {
    val isEmpty get() = this == StarGift()
    operator fun plus(other: StarGift) =
        StarGift(gold + other.gold, force + other.force, life + other.life, draw + other.draw, trash + other.trash, hinder + other.hinder)
}

enum class StarClan { NONE, CONDOR, PUMA, SERPENT, LLAMA }

/** [ally] comes with another card of the same clan, and [offering] by giving the card up for good. Bases have some [defense]. */
enum class StarCard(
    val clan: StarClan, val cost: Int, val copies: Int, val gift: StarGift,
    val ally: StarGift = StarGift(), val offering: StarGift = StarGift(), val defense: Int = 0,
    /** Whether the base must fall before the others can be attacked. */
    val guard: Boolean = false,
) {
    PORTER(StarClan.NONE, 0, 0, StarGift(gold = 1)),
    SLINGER(StarClan.NONE, 0, 0, StarGift(force = 1)),
    MESSENGER(StarClan.NONE, 2, 0, StarGift(gold = 2), offering = StarGift(force = 2)),

    HEALER(StarClan.CONDOR, 1, 3, StarGift(gold = 1, life = 2), StarGift(life = 3)),
    WEAVER(StarClan.CONDOR, 2, 3, StarGift(gold = 2, life = 1), StarGift(force = 2)),
    FEATHER(StarClan.CONDOR, 3, 2, StarGift(force = 3, life = 3), StarGift(draw = 1)),
    GUARDIAN(StarClan.CONDOR, 5, 1, StarGift(force = 5, life = 4), StarGift(draw = 1)),
    EMPEROR(StarClan.CONDOR, 7, 1, StarGift(gold = 3, force = 5, life = 6), StarGift(draw = 1)),
    NEST(StarClan.CONDOR, 3, 2, StarGift(life = 2), StarGift(gold = 1), defense = 4, guard = true),
    SUN_TEMPLE(StarClan.CONDOR, 6, 1, StarGift(gold = 1, life = 3), StarGift(force = 4), defense = 6),

    CUB(StarClan.PUMA, 1, 3, StarGift(gold = 1), StarGift(force = 2), StarGift(gold = 2)),
    PROWLER(StarClan.PUMA, 2, 3, StarGift(force = 3, trash = 1), StarGift(force = 1)),
    SMITH(StarClan.PUMA, 3, 2, StarGift(gold = 2, trash = 1), StarGift(force = 2)),
    HUNTRESS(StarClan.PUMA, 5, 1, StarGift(force = 5, trash = 1), StarGift(force = 2), StarGift(force = 4)),
    THUNDER(StarClan.PUMA, 7, 1, StarGift(force = 7, draw = 1, trash = 1), StarGift(force = 3)),
    FORGE(StarClan.PUMA, 3, 2, StarGift(trash = 1), StarGift(force = 1), StarGift(gold = 3), defense = 4),
    ARENA(StarClan.PUMA, 6, 1, StarGift(force = 3), StarGift(force = 2), defense = 5, guard = true),

    VIPER(StarClan.SERPENT, 1, 3, StarGift(force = 3), StarGift(force = 2)),
    POISONER(StarClan.SERPENT, 2, 3, StarGift(force = 4), StarGift(force = 2), StarGift(draw = 1)),
    WHISPERER(StarClan.SERPENT, 3, 2, StarGift(force = 4, hinder = 1), StarGift(force = 2)),
    ORACLE(StarClan.SERPENT, 4, 2, StarGift(force = 5, draw = 1), StarGift(force = 2)),
    AMARU(StarClan.SERPENT, 8, 1, StarGift(force = 9, draw = 1), StarGift(hinder = 1)),
    MARSH(StarClan.SERPENT, 4, 2, StarGift(force = 2), StarGift(force = 2), defense = 4, guard = true),
    PYRAMID(StarClan.SERPENT, 7, 1, StarGift(force = 4), StarGift(draw = 1), defense = 6, guard = true),

    TRADER(StarClan.LLAMA, 1, 3, StarGift(gold = 2), StarGift(gold = 1)),
    SPY(StarClan.LLAMA, 2, 3, StarGift(force = 2, hinder = 1), StarGift(force = 2)),
    CARAVAN(StarClan.LLAMA, 4, 2, StarGift(gold = 2, draw = 1), StarGift(hinder = 1)),
    QUEEN(StarClan.LLAMA, 6, 1, StarGift(gold = 3, force = 3, draw = 2), StarGift(force = 3)),
    MARKET(StarClan.LLAMA, 4, 2, StarGift(gold = 2), StarGift(hinder = 1), defense = 5),
    OBSERVATORY(StarClan.LLAMA, 5, 1, StarGift(draw = 1), StarGift(gold = 2), defense = 5, guard = true);

    val isBase get() = defense > 0
}

/** A war where everyone starts with the same weak cards, and buys better ones. Cards are known by their numbers. */
class Stars(val players: Int, private val random: Random) {
    /** A card in play. */
    class Played(val card: StarCard, val base: Boolean) {
        var allied = false
    }

    inner class Side {
        var life = LIFE
        val deck = ArrayDeque<StarCard>()
        val hand = mutableListOf<StarCard>()
        val discard = mutableListOf<StarCard>()
        val inPlay = mutableListOf<Played>()
        var hindered = 0
        val alive get() = life > 0
        val guarded get() = inPlay.any { it.card.guard }

        fun draw(count: Int) = repeat(count) {
            if (deck.isEmpty()) {
                deck += discard.shuffled(random)
                discard.clear()
            }
            deck.removeFirstOrNull()?.let { hand += it }
        }
    }

    val sides = List(players) { Side() }
    private val supply = ArrayDeque(StarCard.entries.flatMap { card -> List(card.copies) { card } }.shuffled(random))
    val market = MutableList(MARKET_SIZE) { supply.removeFirstOrNull() }
    var current = random.nextInt(players)
        private set
    var gold = 0
        private set
    var force = 0
        private set

    /** Cards that the player may still remove from their deck. */
    var trash = 0
        private set
    var turns = 0
        private set
    val deaths = mutableListOf<Int>()

    init {
        for (side in sides) {
            side.deck += (List(8) { StarCard.PORTER } + List(2) { StarCard.SLINGER }).shuffled(random)
            side.draw(5)
        }
        // The first one starts with fewer cards.
        val first = sides[current]
        repeat(2) { first.deck.addLast(first.hand.removeLast()) }
        startTurn()
    }

    val side get() = sides[current]
    val living get() = (0 until players).filter { sides[it].alive }
    val over get() = living.size <= 1

    private fun startTurn() {
        turns++
        gold = 0
        force = 0
        trash = 0
        side.inPlay.forEach { it.allied = false }
        for (played in side.inPlay.toList()) receive(played.card.gift)
        findAllies()
    }

    private fun receive(gift: StarGift) {
        gold += gift.gold
        force += gift.force
        side.life += gift.life
        trash += gift.trash
        // Against several rivals, the healthiest one is hindered.
        if (gift.hinder > 0) (living - current).maxByOrNull { sides[it].life }?.let { sides[it].hindered += gift.hinder }
        side.draw(gift.draw)
    }

    private fun findAllies() {
        for (played in side.inPlay.toList()) {
            val card = played.card
            if (played.allied || card.ally.isEmpty || side.inPlay.none { it !== played && it.card.clan == card.clan }) continue
            played.allied = true
            receive(card.ally)
        }
    }

    fun play(index: Int) {
        val card = side.hand.getOrNull(index) ?: illegal()
        side.hand.removeAt(index)
        side.inPlay += Played(card, card.isBase)
        receive(card.gift)
        findAllies()
    }

    fun playAll() {
        while (side.hand.isNotEmpty()) play(0)
    }

    /** Gives up a card in play for its last gift. */
    fun offer(index: Int) {
        val played = side.inPlay.getOrNull(index)?.takeIf { !it.card.offering.isEmpty } ?: illegal()
        side.inPlay.remove(played)
        receive(played.card.offering)
    }

    /** Removes a card of the hand, or of the discard pile, for good. */
    fun trash(fromHand: Boolean, index: Int) {
        val pile = if (fromHand) side.hand else side.discard
        if (trash == 0 || index !in pile.indices) illegal()
        trash--
        pile.removeAt(index)
    }

    /** Buys from the market, or a messenger if [index] is [MARKET_SIZE]. */
    fun buy(index: Int) {
        val card = if (index == MARKET_SIZE) StarCard.MESSENGER else market.getOrNull(index) ?: illegal()
        if (card.cost > gold) illegal()
        gold -= card.cost
        side.discard += card
        if (index < MARKET_SIZE) market[index] = supply.removeFirstOrNull()
    }

    fun canAttack(target: Int) = target != current && target in living && force > 0

    /** Attacks [target], or its base [index]. Bases on guard come first. */
    fun attack(target: Int, index: Int) {
        if (!canAttack(target)) illegal()
        val rival = sides[target]
        if (index < 0) {
            if (rival.guarded) illegal()
            rival.life = (rival.life - force).coerceAtLeast(0)
            force = 0
            if (!rival.alive) deaths += target
            return
        }
        val base = rival.inPlay.getOrNull(index) ?: illegal()
        if (base.card.defense > force || (rival.guarded && !base.card.guard)) illegal()
        force -= base.card.defense
        rival.inPlay.remove(base)
        rival.discard += base.card
    }

    fun endTurn() {
        side.discard += side.inPlay.filter { !it.base }.map { it.card } + side.hand
        side.inPlay.removeAll { !it.base }
        side.hand.clear()
        side.draw((5 - side.hindered).coerceAtLeast(2))
        side.hindered = 0
        if (over) return
        do current = (current + 1) % players while (!sides[current].alive)
        startTurn()
    }

    fun giveUp(player: Int) {
        if (!sides[player].alive || over) return
        sides[player].life = 0
        deaths += player
        if (player == current && !over) endTurn()
    }

    private fun illegal(): Nothing = throw IllegalMoveException("ILLEGAL_MOVE")

    companion object {
        const val LIFE = 50
        const val MARKET_SIZE = 5
    }
}

/** Sees its own hand, the market and what is in play. */
object StarBot {
    private fun worth(gift: StarGift) = gift.gold * 1.0 + gift.force * 1.1 + gift.life * 0.6 + gift.draw * 2.4 + gift.trash * 1.6 + gift.hinder * 2.0

    fun worth(card: StarCard, owned: Collection<StarCard>): Double {
        val friends = owned.count { it.clan == card.clan && card.clan != StarClan.NONE }
        return worth(card.gift) + worth(card.ally) * minOf(0.9, 0.15 + friends * 0.15) + worth(card.offering) * 0.3 + if (card.isBase) 1.5 + card.defense * 0.3 else 0.0
    }

    /** Does one thing, and returns false once the turn is over. */
    fun act(game: Stars, level: BotLevel, random: Random): Boolean {
        val side = game.side
        if (side.hand.isNotEmpty() && game.trash == 0) {
            game.play(0)
            return true
        }
        if (game.trash > 0) {
            val weak = listOf(StarCard.PORTER, StarCard.SLINGER)
            for (fromHand in listOf(false, true)) {
                val index = (if (fromHand) side.hand else side.discard).indexOfFirst { it in weak }
                if (index >= 0 && level != BotLevel.EASY) {
                    game.trash(fromHand, index)
                    return true
                }
            }
            if (side.hand.isNotEmpty()) {
                game.play(0)
                return true
            }
        }
        val owned = side.deck + side.discard + side.inPlay.map { it.card }
        val noise = when (level) { BotLevel.EASY -> 6.0; BotLevel.NORMAL -> 2.0; BotLevel.HARD -> 0.3 }
        val best = (0..Stars.MARKET_SIZE).mapNotNull { i -> (if (i == Stars.MARKET_SIZE) StarCard.MESSENGER else game.market[i])?.let { i to it } }
            .filter { it.second.cost <= game.gold }
            .maxByOrNull { (i, card) -> worth(card, owned) * if (i == Stars.MARKET_SIZE) 0.8 else 1.0 + random.nextDouble() * noise * 0.1 }
        if (best != null && (best.first < Stars.MARKET_SIZE || owned.count { it == StarCard.MESSENGER } < 3)) {
            game.buy(best.first)
            return true
        }
        // A last gift is worth it to finish someone.
        val rivals = game.living - game.current
        val prey = rivals.minByOrNull { game.sides[it].life + game.sides[it].inPlay.filter { base -> base.card.guard }.sumOf { base -> base.card.defense } * 2 } ?: return false
        val rival = game.sides[prey]
        val offers = side.inPlay.indices.filter { side.inPlay[it].card.offering.force > 0 }
        if (!rival.guarded && game.force < rival.life && game.force + offers.sumOf { side.inPlay[it].card.offering.force } >= rival.life) {
            game.offer(offers[0])
            return true
        }
        if (game.force == 0) return false
        for (target in listOf(prey) + (rivals - prey)) {
            val bases = game.sides[target].inPlay.withIndex().filter { it.value.card.defense <= game.force }
            val guard = bases.filter { it.value.card.guard }.maxByOrNull { it.value.card.defense }
            if (guard != null) {
                game.attack(target, guard.index)
                return true
            }
            if (game.sides[target].guarded) continue
            val base = bases.maxByOrNull { it.value.card.cost }?.takeIf { game.force < game.sides[target].life && level != BotLevel.EASY }
            game.attack(target, base?.index ?: -1)
            return true
        }
        return false
    }
}
