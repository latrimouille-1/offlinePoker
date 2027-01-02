package offlinepoker.engine

import offlinepoker.engine.Settlers.Card
import offlinepoker.engine.Settlers.Move
import offlinepoker.engine.Settlers.Phase
import java.util.Random

/** Only looks at the board, at its own hand, and at how many cards the others hold. */
object SettlersBot {
    private fun pips(number: Int) = if (number == 0) 0 else 6 - kotlin.math.abs(7 - number)

    fun choose(game: Settlers, seat: Int, level: BotLevel, random: Random): Move {
        val noise = when (level) { BotLevel.EASY -> 5.0; BotLevel.NORMAL -> 1.5; BotLevel.HARD -> 0.3 }
        fun <T> List<T>.best(value: (T) -> Double): T = map { it to value(it) + noise * random.nextDouble() }.maxByOrNull { it.second }!!.first
        val offer = game.offer
        return when {
            game.phase == Phase.DISCARD -> discard(game, seat)
            offer != null && seat != game.actor -> Move("ANSWER", if (accepts(game, seat, offer, random)) 1 else 0)
            offer != null -> offer.answers.entries.firstOrNull { it.value }?.let { Move("TRADE", it.key) } ?: Move("CANCEL")
            game.phase == Phase.SETUP_VILLAGE -> Move("VILLAGE", game.villageSpots(seat).best { value(game, seat, it) })
            game.phase == Phase.SETUP_ROAD || game.freeRoads > 0 -> Move("ROAD", game.roadSpots(seat).best { roadValue(game, seat, it) })
            game.phase == Phase.ROLL -> if (game.canPlay(seat, Card.KNIGHT) && isRobbed(game, seat)) Move("KNIGHT") else Move("ROLL")
            game.phase == Phase.ROBBER -> robber(game, seat, noise, random)
            else -> main(game, seat, level, random)
        }
    }

    private fun isRobbed(game: Settlers, seat: Int) = Island.hexCorners[game.robber].any { game.villages[it] == seat }

    /** What a corner brings: its numbers, resources that are still missing, and its port. */
    private fun value(game: Settlers, seat: Int, corner: Int): Double {
        val mine = game.villages.indices.filter { game.villages[it] == seat }.flatMap { Island.cornerHexes[it] }.mapNotNull { game.lands[it] }.toSet()
        val lands = Island.cornerHexes[corner]
        val kinds = lands.mapNotNull { game.lands[it] }.toSet()
        val port = game.ports.any { (edge, _) -> Island.edges[edge].let { it.first == corner || it.second == corner } }
        return lands.sumOf { pips(game.numbers[it]) } + 1.3 * (kinds - mine).size + 0.4 * kinds.size + if (port) 0.8 else 0.0
    }

    /** What a road leads to, less and less for what is far away. */
    private fun roadValue(game: Settlers, seat: Int, edge: Int): Double {
        var best = 0.0
        val seen = mutableSetOf<Int>()
        var reached = Island.edges[edge].toList()
        for (distance in 0..2) {
            for (corner in reached) {
                val free = game.villages[corner] < 0 && Island.neighbors(corner).all { game.villages[it] < 0 }
                // What is already within reach needs no road.
                if (free && Island.cornerEdges[corner].none { game.roads[it] == seat }) best = maxOf(best, value(game, seat, corner) / (1.0 + 0.5 * distance))
            }
            seen += reached
            reached = reached.filter { game.villages[it] < 0 || game.villages[it] == seat }
                .flatMap { corner -> Island.cornerEdges[corner].filter { game.roads[it] < 0 }.map { Island.otherEnd(it, corner) } }.filter { it !in seen }.distinct()
        }
        return best
    }

    private fun missing(hand: IntArray, cost: IntArray) = cost.indices.sumOf { maxOf(0, cost[it] - hand[it]) }

    /** What the bot is saving for. */
    private fun target(game: Settlers, seat: Int): IntArray {
        val hand = game.hands[seat]
        val goals = buildList {
            if (game.villageSpots(seat).isNotEmpty()) add(Settlers.VILLAGE to -1.2)
            else if (game.villagesLeft(seat) > 0 && game.roadSpots(seat).any { roadValue(game, seat, it) > 0 }) add(Settlers.ROAD to 0.6)
            if (game.townSpots(seat).isNotEmpty()) add(Settlers.TOWN to -1.0)
            if (game.deckSize > 0) add(Settlers.CARD to 0.8)
        }
        return goals.minByOrNull { (cost, patience) -> missing(hand, cost) + patience }?.first ?: Settlers.ROAD
    }

    private fun main(game: Settlers, seat: Int, level: BotLevel, random: Random): Move {
        val hand = game.hands[seat]
        game.townSpots(seat).takeIf { it.isNotEmpty() && game.affords(seat, Settlers.TOWN) }?.let { spots ->
            return Move("TOWN", spots.maxByOrNull { corner -> Island.cornerHexes[corner].sumOf { pips(game.numbers[it]) } }!!)
        }
        game.villageSpots(seat).takeIf { it.isNotEmpty() && game.affords(seat, Settlers.VILLAGE) }?.let { spots ->
            return Move("VILLAGE", spots.maxByOrNull { value(game, seat, it) }!!)
        }
        val target = target(game, seat)
        val lacks = (0..4).filter { hand[it] < target[it] }
        val absent = missing(hand, target)
        if (game.canPlay(seat, Card.KNIGHT) && (isRobbed(game, seat) || (game.largestArmy != seat && game.knights[seat] >= 2))) return Move("KNIGHT")
        if (game.canPlay(seat, Card.PLENTY) && absent in 1..2) {
            val wanted = lacks.flatMap { resource -> List(target[resource] - hand[resource]) { resource } }
            val (a, b) = wanted[0] to wanted.getOrElse(1) { wanted[0] }
            if (game.inBank(a) >= 2 && game.inBank(b) >= 2) return Move("PLENTY", a, b)
        }
        if (game.canPlay(seat, Card.MONOPOLY) && lacks.isNotEmpty() && (0 until game.players).filter { it != seat }.sumOf(game::handSize) > 8) return Move("MONOPOLY", lacks[0])
        val edges = game.roadSpots(seat)
        if (game.canPlay(seat, Card.ROADS) && edges.any { roadValue(game, seat, it) > 0 }) return Move("ROADS")

        if (target === Settlers.ROAD && absent == 0 && edges.isNotEmpty()) return Move("ROAD", edges.maxByOrNull { roadValue(game, seat, it) }!!)
        if (target === Settlers.CARD && absent == 0) return Move("BUY")
        for (get in lacks) {
            if (game.inBank(get) < 1) continue
            val give = (0..4).filter { it != get && hand[it] - target[it] >= game.rate(seat, Settlers.Resource.entries[it]) }.maxByOrNull { hand[it] }
            if (give != null) return Move("BANK", give, get)
        }
        // Weaker bots do not think of trading every time.
        val tries = when (level) { BotLevel.EASY -> 4; BotLevel.NORMAL -> 2; BotLevel.HARD -> 1 }
        if (absent in 1..2 && game.offersMade == 0 && random.nextInt(tries) == 0) {
            val give = (0..4).filter { it !in lacks && hand[it] > target[it] }.maxByOrNull { hand[it] - target[it] }
            if (give != null) return Move("OFFER", give = IntArray(5) { if (it == give) 1 else 0 }, get = IntArray(5) { if (it == lacks[0]) 1 else 0 })
        }
        // Too many cards would be lost with the next seven.
        if (hand.sum() > 7 && game.affords(seat, Settlers.CARD) && game.deckSize > 0) return Move("BUY")
        if (hand.sum() > 7 && edges.isNotEmpty() && game.affords(seat, Settlers.ROAD)) return Move("ROAD", edges.maxByOrNull { roadValue(game, seat, it) }!!)
        return Move("END")
    }

    private fun accepts(game: Settlers, seat: Int, offer: Settlers.Offer, random: Random): Boolean {
        val hand = game.hands[seat]
        if (!game.affords(seat, offer.get) || game.publicPoints(game.actor) >= 8) return false
        val target = target(game, seat)
        val after = IntArray(5) { hand[it] + offer.give[it] - offer.get[it] }
        val better = missing(hand, target) - missing(after, target)
        return better > 0 || (better == 0 && offer.give.sum() > offer.get.sum()) || (better == 0 && offer.give.sum() == offer.get.sum() && random.nextInt(4) == 0)
    }

    private fun discard(game: Settlers, seat: Int): Move {
        val hand = game.hands[seat].copyOf()
        val target = target(game, seat)
        val given = IntArray(5)
        repeat(game.discards.getValue(seat)) {
            val resource = (0..4).filter { hand[it] > 0 }.maxByOrNull { (hand[it] - target[it]) * 10 + hand[it] }!!
            hand[resource]--
            given[resource]++
        }
        return Move("DISCARD", give = given)
    }

    private fun robber(game: Settlers, seat: Int, noise: Double, random: Random): Move {
        val hex = Island.hexes.indices.filter { it != game.robber }.map { hex ->
            val owners = Island.hexCorners[hex].map { game.villages[it] to if (game.towns[it]) 2 else 1 }.filter { it.first >= 0 }
            val harm = owners.filter { it.first != seat }.sumOf { (owner, size) -> size * (1 + game.publicPoints(owner) / 3.0) }
            val own = owners.filter { it.first == seat }.sumOf { it.second }
            hex to pips(game.numbers[hex]) * (harm - 4 * own) + (if (game.victims(seat, hex).isNotEmpty()) 3 else 0) + noise * random.nextDouble()
        }.maxByOrNull { it.second }!!.first
        return Move("ROBBER", hex, game.victims(seat, hex).maxByOrNull { game.publicPoints(it) * 2 + game.handSize(it) } ?: -1)
    }
}
