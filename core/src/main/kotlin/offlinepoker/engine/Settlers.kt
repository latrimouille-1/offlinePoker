package offlinepoker.engine

import java.util.Random
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** An island of hexagons. Hexes, corners and edges are known by their numbers. Distances are in hundredths of a side. */
object Island {
    class Place(val x: Int, val y: Int)

    val hexes: List<Place>
    val corners: List<Place>
    val hexCorners: List<List<Int>>
    val edges: List<Pair<Int, Int>>

    /** The edges that leave from each corner. */
    val cornerEdges: List<List<Int>>
    val cornerHexes: List<List<Int>>

    /** The edges along the sea, all around the island. */
    val coast: List<Int>

    init {
        val centers = (-2..2).flatMap { r -> (-2..2).filter { q -> q + r in -2..2 }.map { q -> q to r } }
        hexes = centers.map { (q, r) -> Place((100 * sqrt(3.0) * (q + r / 2.0)).roundToInt(), 150 * r) }
        val found = mutableListOf<Place>()
        hexCorners = hexes.map { center ->
            (0..5).map { i ->
                val angle = PI / 6 + i * PI / 3
                val (x, y) = center.x + 100 * cos(angle) to center.y + 100 * sin(angle)
                val known = found.indexOfFirst { kotlin.math.abs(it.x - x) < 5 && kotlin.math.abs(it.y - y) < 5 }
                if (known >= 0) known else found.size.also { found += Place(x.roundToInt(), y.roundToInt()) }
            }
        }
        corners = found
        val sides = hexCorners.flatMap { around -> around.indices.map { i -> minOf(around[i], around[(i + 1) % 6]) to maxOf(around[i], around[(i + 1) % 6]) } }
        edges = sides.distinct()
        cornerEdges = corners.indices.map { corner -> edges.indices.filter { edges[it].first == corner || edges[it].second == corner } }
        cornerHexes = corners.indices.map { corner -> hexes.indices.filter { corner in hexCorners[it] } }
        coast = edges.indices.filter { edge -> sides.count { it == edges[edge] } == 1 }.sortedBy { edge ->
            val (a, b) = edges[edge]
            atan2((corners[a].y + corners[b].y).toDouble(), (corners[a].x + corners[b].x).toDouble())
        }
    }

    fun otherEnd(edge: Int, corner: Int) = edges[edge].let { if (it.first == corner) it.second else it.first }
    fun neighbors(corner: Int) = cornerEdges[corner].map { otherEnd(it, corner) }
}

class Settlers(val players: Int, private val random: Random) {
    enum class Resource { WOOD, CLAY, WOOL, CORN, STONE }
    enum class Card { KNIGHT, POINT, ROADS, PLENTY, MONOPOLY }
    enum class Phase { SETUP_VILLAGE, SETUP_ROAD, ROLL, DISCARD, ROBBER, MAIN, OVER }

    /** Something to do. What the numbers mean depends on the type. */
    class Move(val type: String, val a: Int = -1, val b: Int = -1, val give: IntArray? = null, val get: IntArray? = null)
    class Offer(val give: IntArray, val get: IntArray) {
        /** Who has said yes or no. */
        val answers = mutableMapOf<Int, Boolean>()
    }

    /** What has just happened, in public. */
    class News(val kind: String, val seat: Int, val other: Int = -1, val value: Int = -1, val cards: IntArray? = null)

    /** The resource of each hex, or null for the desert. */
    val lands: List<Resource?>
    val numbers: IntArray

    /** The edge of each port, and its resource, or null for those that take anything. */
    val ports: List<Pair<Int, Resource?>>
    val villages = IntArray(Island.corners.size) { -1 }
    val towns = BooleanArray(Island.corners.size)
    val roads = IntArray(Island.edges.size) { -1 }
    val hands = List(players) { IntArray(5) }
    val cards = List(players) { mutableListOf<Card>() }

    /** Cards bought during this turn, which cannot be played yet. */
    private val fresh = mutableListOf<Card>()
    val knights = IntArray(players)
    private val deck = (List(14) { Card.KNIGHT } + List(5) { Card.POINT } + List(2) { Card.ROADS } + List(2) { Card.PLENTY } + List(2) { Card.MONOPOLY }).shuffled(random).toMutableList()
    val deckSize get() = deck.size
    var robber: Int
        private set
    var phase = Phase.SETUP_VILLAGE
        private set
    var actor = 0
        private set
    private var placed = 0
    private var lastVillage = -1
    var dice = emptyList<Int>()
        private set
    private var rolled = false
    private var cardPlayed = false
    var freeRoads = 0
        private set

    /** How many cards some still have to give up. */
    val discards = mutableMapOf<Int, Int>()
    var offer: Offer? = null
        private set
    var offersMade = 0
        private set
    var longestRoad = -1
        private set
    var largestArmy = -1
        private set
    var turns = 0
        private set
    var winner = -1
        private set
    val news = mutableListOf<News>()

    init {
        val kinds = listOf(4, 3, 4, 4, 3).flatMapIndexed { i, count -> List(count) { Resource.entries[i] } } + listOf(null)
        var layout: List<Resource?>
        var tokens: IntArray
        do {
            layout = kinds.shuffled(random)
            val numbers = listOf(2, 3, 3, 4, 4, 5, 5, 6, 6, 8, 8, 9, 9, 10, 10, 11, 11, 12).shuffled(random).iterator()
            tokens = IntArray(19) { if (layout[it] == null) 0 else numbers.next() }
            val red = (0 until 19).filter { tokens[it] == 6 || tokens[it] == 8 }
            // Two of the best numbers are never next to each other.
        } while (red.any { a -> red.any { b -> a < b && Island.hexCorners[a].intersect(Island.hexCorners[b].toSet()).isNotEmpty() } })
        lands = layout
        numbers = tokens
        robber = layout.indexOf(null)
        val kindsOfPorts = (List(4) { null } + Resource.entries).shuffled(random)
        ports = listOf(0, 3, 7, 10, 13, 17, 20, 23, 27).mapIndexed { i, place -> Island.coast[place] to kindsOfPorts[i] }
    }

    // ---- What everybody can see ----

    fun handSize(player: Int) = hands[player].sum()
    private fun count(player: Int, town: Boolean) = villages.indices.count { villages[it] == player && towns[it] == town }
    fun roadsLeft(player: Int) = 15 - roads.count { it == player }
    fun villagesLeft(player: Int) = 5 - count(player, false)
    fun townsLeft(player: Int) = 4 - count(player, true)
    fun publicPoints(player: Int) = count(player, false) + 2 * count(player, true) + (if (longestRoad == player) 2 else 0) + if (largestArmy == player) 2 else 0
    fun points(player: Int) = publicPoints(player) + cards[player].count { it == Card.POINT }

    /** How many cards of a resource the bank asks for one. */
    fun rate(player: Int, resource: Resource): Int {
        val mine = ports.filter { (edge, _) -> Island.edges[edge].let { villages[it.first] == player || villages[it.second] == player } }
        return if (mine.any { it.second == resource }) 2 else if (mine.any { it.second == null }) 3 else 4
    }

    fun inBank(resource: Int) = 19 - hands.sumOf { it[resource] }

    private fun isFarEnough(corner: Int) = villages[corner] < 0 && Island.neighbors(corner).all { villages[it] < 0 }

    fun villageSpots(player: Int): List<Int> = when {
        phase == Phase.SETUP_VILLAGE -> villages.indices.filter(::isFarEnough)
        villagesLeft(player) == 0 -> emptyList()
        else -> villages.indices.filter { corner -> isFarEnough(corner) && Island.cornerEdges[corner].any { roads[it] == player } }
    }

    fun townSpots(player: Int) = if (townsLeft(player) == 0) emptyList() else villages.indices.filter { villages[it] == player && !towns[it] }

    fun roadSpots(player: Int): List<Int> = when {
        phase == Phase.SETUP_ROAD -> Island.cornerEdges[lastVillage].filter { roads[it] < 0 }
        roadsLeft(player) == 0 -> emptyList()
        else -> roads.indices.filter { edge -> roads[edge] < 0 && Island.edges[edge].toList().any { continues(player, it, edge) } }
    }

    /** Whether a road of [player] that arrives at [corner] may go on. */
    private fun continues(player: Int, corner: Int, except: Int) =
        villages[corner] == player || (villages[corner] < 0 && Island.cornerEdges[corner].any { it != except && roads[it] == player })

    /** Those who can be robbed on a hex. */
    fun victims(player: Int, hex: Int) = Island.hexCorners[hex].map { villages[it] }.filter { it >= 0 && it != player && handSize(it) > 0 }.distinct()

    fun canPlay(player: Int, card: Card): Boolean {
        val mine = cards[player].count { it == card } - if (player == actor) fresh.count { it == card } else 0
        return player == actor && !cardPlayed && mine > 0 && freeRoads == 0 && offer == null && card != Card.POINT &&
            (phase == Phase.MAIN || (phase == Phase.ROLL && card == Card.KNIGHT))
    }

    fun affords(player: Int, cost: IntArray) = cost.indices.all { hands[player][it] >= cost[it] }

    /** Those who have something to do now. */
    val waited: List<Int>
        get() = when {
            phase == Phase.OVER -> emptyList()
            phase == Phase.DISCARD -> discards.keys.toList()
            offer != null -> (0 until players).filter { it != actor && it !in offer!!.answers }.ifEmpty { listOf(actor) }
            else -> listOf(actor)
        }

    // ---- Moves ----

    fun play(player: Int, move: Move) {
        if (phase == Phase.DISCARD) return discard(player, move)
        val offer = offer
        if (offer != null) return answer(player, move, offer)
        if (player != actor) illegal()
        when (move.type) {
            "VILLAGE" -> village(move.a)
            "ROAD" -> road(move.a)
            "TOWN" -> {
                if (phase != Phase.MAIN || freeRoads > 0 || move.a !in townSpots(player)) illegal()
                pay(TOWN)
                towns[move.a] = true
                news += News("TOWN", player)
            }
            "ROLL" -> roll()
            "ROBBER" -> moveRobber(move.a, move.b)
            "BUY" -> {
                if (phase != Phase.MAIN || freeRoads > 0 || deck.isEmpty()) illegal()
                pay(CARD)
                val card = deck.removeAt(0)
                cards[player] += card
                fresh += card
                news += News("BUY", player)
            }
            "KNIGHT", "ROADS", "PLENTY", "MONOPOLY" -> playCard(Card.valueOf(move.type), move)
            "BANK" -> bank(move.a, move.b)
            "OFFER" -> offer(move.give ?: illegal(), move.get ?: illegal())
            "END" -> end()
            else -> illegal()
        }
        checkWinner()
    }

    private fun illegal(): Nothing = throw IllegalMoveException("ILLEGAL_MOVE")

    private fun pay(cost: IntArray) {
        if (!affords(actor, cost)) illegal()
        for (i in cost.indices) hands[actor][i] -= cost[i]
    }

    private fun village(corner: Int) {
        if ((phase != Phase.MAIN && phase != Phase.SETUP_VILLAGE) || freeRoads > 0 || corner !in villageSpots(actor)) illegal()
        if (phase == Phase.MAIN) pay(VILLAGE)
        villages[corner] = actor
        news += News("VILLAGE", actor)
        if (phase == Phase.SETUP_VILLAGE) {
            lastVillage = corner
            // The second village brings its first cards.
            if (placed >= players) for (hex in Island.cornerHexes[corner]) lands[hex]?.let { hands[actor][it.ordinal]++ }
            phase = Phase.SETUP_ROAD
        } else updateLongestRoad()
    }

    private fun road(edge: Int) {
        if ((phase != Phase.MAIN && phase != Phase.SETUP_ROAD) || edge !in roadSpots(actor)) illegal()
        if (phase == Phase.MAIN) if (freeRoads > 0) freeRoads-- else pay(ROAD)
        roads[edge] = actor
        if (phase == Phase.SETUP_ROAD) {
            placed++
            if (placed == 2 * players) {
                phase = Phase.ROLL
                turns = 1
            } else {
                // In order, then the other way round.
                actor = if (placed < players) placed else 2 * players - 1 - placed
                phase = Phase.SETUP_VILLAGE
            }
        } else {
            news += News("ROAD", actor)
            if (roadSpots(actor).isEmpty()) freeRoads = 0
            updateLongestRoad()
        }
    }

    private fun roll() {
        if (phase != Phase.ROLL) illegal()
        news.clear()
        dice = List(2) { random.nextInt(6) + 1 }
        rolled = true
        val sum = dice.sum()
        if (sum == 7) {
            for (player in 0 until players) if (handSize(player) > 7) discards[player] = handSize(player) / 2
            phase = if (discards.isEmpty()) Phase.ROBBER else Phase.DISCARD
            return
        }
        val gains = List(players) { IntArray(5) }
        for (hex in numbers.indices) {
            if (numbers[hex] != sum || hex == robber) continue
            for (corner in Island.hexCorners[hex]) if (villages[corner] >= 0) gains[villages[corner]][lands[hex]!!.ordinal] += if (towns[corner]) 2 else 1
        }
        for (resource in 0..4) {
            val left = inBank(resource)
            val takers = gains.count { it[resource] > 0 }
            if (gains.sumOf { it[resource] } > left) for (gain in gains) gain[resource] = if (takers == 1) minOf(gain[resource], left) else 0
        }
        for (player in 0 until players) {
            for (resource in 0..4) hands[player][resource] += gains[player][resource]
            if (gains[player].sum() > 0) news += News("GAIN", player, cards = gains[player])
        }
        phase = Phase.MAIN
    }

    private fun discard(player: Int, move: Move) {
        val cards = move.give
        if (move.type != "DISCARD" || cards == null || cards.size != 5 || cards.any { it < 0 } || cards.sum() != discards[player] || !affords(player, cards)) illegal()
        for (i in 0..4) hands[player][i] -= cards[i]
        discards -= player
        news += News("DISCARD", player, value = cards.sum())
        if (discards.isEmpty()) phase = Phase.ROBBER
    }

    private fun moveRobber(hex: Int, victim: Int) {
        if (phase != Phase.ROBBER || hex !in lands.indices || hex == robber) illegal()
        val victims = victims(actor, hex)
        if (if (victims.isEmpty()) victim != -1 else victim !in victims) illegal()
        robber = hex
        if (victim >= 0) {
            val cards = hands[victim].flatMapIndexed { resource, count -> List(count) { resource } }
            val stolen = cards.random(random)
            hands[victim][stolen]--
            hands[actor][stolen]++
        }
        news += News("ROBBER", actor, victim)
        phase = if (rolled) Phase.MAIN else Phase.ROLL
    }

    private fun playCard(card: Card, move: Move) {
        if (!canPlay(actor, card)) illegal()
        val hand = hands[actor]
        when (card) {
            Card.KNIGHT -> {
                knights[actor]++
                if (knights[actor] >= 3 && (largestArmy < 0 || knights[actor] > knights[largestArmy])) largestArmy = actor
                phase = Phase.ROBBER
            }
            Card.ROADS -> {
                if (roadSpots(actor).isEmpty()) illegal()
                freeRoads = minOf(2, roadsLeft(actor))
            }
            Card.PLENTY -> {
                if (move.a !in 0..4 || move.b !in 0..4 || inBank(move.a) < 1 || inBank(move.b) < if (move.a == move.b) 2 else 1) illegal()
                hand[move.a]++
                hand[move.b]++
            }
            Card.MONOPOLY -> {
                if (move.a !in 0..4) illegal()
                for (other in hands) if (other !== hand) {
                    hand[move.a] += other[move.a]
                    other[move.a] = 0
                }
            }
            Card.POINT -> illegal()
        }
        cards[actor] -= card
        cardPlayed = true
        news += News(card.name, actor, value = move.a)
    }

    private fun bank(give: Int, get: Int) {
        if (phase != Phase.MAIN || freeRoads > 0 || give !in 0..4 || get !in 0..4 || give == get || inBank(get) < 1) illegal()
        val rate = rate(actor, Resource.entries[give])
        if (hands[actor][give] < rate) illegal()
        hands[actor][give] -= rate
        hands[actor][get]++
    }

    private fun offer(give: IntArray, get: IntArray) {
        val valid = phase == Phase.MAIN && freeRoads == 0 && give.size == 5 && get.size == 5 && (give + get).all { it in 0..19 } &&
            give.sum() > 0 && get.sum() > 0 && (0..4).none { give[it] > 0 && get[it] > 0 }
        if (!valid || !affords(actor, give)) illegal()
        offer = Offer(give, get)
        offersMade++
    }

    private fun answer(player: Int, move: Move, offer: Offer) {
        if (player != actor) {
            if (move.type != "ANSWER" || player in offer.answers || (move.a == 1 && !affords(player, offer.get))) illegal()
            offer.answers[player] = move.a == 1
            return
        }
        // The one who made the offer chooses a partner, or gives up.
        if (move.type == "CANCEL") {
            this.offer = null
            return
        }
        if (move.type != "TRADE" || offer.answers[move.a] != true) illegal()
        for (i in 0..4) {
            hands[actor][i] += offer.get[i] - offer.give[i]
            hands[move.a][i] += offer.give[i] - offer.get[i]
        }
        news += News("TRADE", actor, move.a)
        this.offer = null
    }

    private fun end() {
        if (phase != Phase.MAIN) illegal()
        actor = (actor + 1) % players
        turns++
        rolled = false
        cardPlayed = false
        freeRoads = 0
        offersMade = 0
        fresh.clear()
        dice = emptyList()
        phase = Phase.ROLL
    }

    private fun checkWinner() {
        if (points(actor) < GOAL || phase == Phase.OVER) return
        winner = actor
        phase = Phase.OVER
    }

    // ---- The longest road ----

    fun roadLength(player: Int): Int {
        val used = BooleanArray(roads.size)
        fun from(corner: Int): Int = Island.cornerEdges[corner].filter { roads[it] == player && !used[it] }.maxOfOrNull { edge ->
            used[edge] = true
            val next = Island.otherEnd(edge, corner)
            // A village of someone else cuts the road.
            val length = 1 + if (villages[next] >= 0 && villages[next] != player) 0 else from(next)
            used[edge] = false
            length
        } ?: 0
        return villages.indices.maxOf(::from)
    }

    private fun updateLongestRoad() {
        val lengths = (0 until players).map(::roadLength)
        val best = lengths.max()
        if (longestRoad >= 0 && lengths[longestRoad] == best && best >= 5) return
        longestRoad = if (best < 5) -1 else lengths.indices.filter { lengths[it] == best }.singleOrNull() ?: -1
    }

    companion object {
        const val GOAL = 10
        val ROAD = intArrayOf(1, 1, 0, 0, 0)
        val VILLAGE = intArrayOf(1, 1, 1, 1, 0)
        val TOWN = intArrayOf(0, 0, 0, 2, 3)
        val CARD = intArrayOf(0, 0, 1, 1, 1)
    }
}
