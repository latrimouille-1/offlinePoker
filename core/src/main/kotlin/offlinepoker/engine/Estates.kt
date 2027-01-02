package offlinepoker.engine

/** A place on the board of the property game. The browsers know its name, from its position. */
class Site(
    val kind: Kind,
    val price: Int = 0,
    /** 0 to 7 for the districts, 8 for stations and 9 for services. */
    val group: Int = -1,
    /** Rent of a bare district site, then with one to four houses, then with a hotel. */
    val rents: List<Int> = emptyList(),
) {
    enum class Kind { START, STREET, STATION, SERVICE, TAX, SURPRISE, GIFT, JAIL, REST, GO_TO_JAIL }

    val isProperty get() = price > 0 && kind != Kind.TAX
    val houseCost get() = (group / 2 + 1) * 50
    val mortgage get() = price / 2
    val redemption get() = mortgage + (mortgage + 9) / 10
}

/** One property held by nobody is offered to everybody. */
class Auction(val site: Int, val bidders: MutableSet<Int>) {
    var price = 0
        internal set
    var leader = -1
        internal set
}

class Debt(val debtor: Int, /** -1 for the bank. */ val creditor: Int, val amount: Int)

/** An exchange that [from] proposes to [to]. */
data class Offer(
    val from: Int,
    val to: Int,
    val give: Set<Int>,
    val take: Set<Int>,
    val giveCash: Int = 0,
    val takeCash: Int = 0,
    val giveCards: Int = 0,
    val takeCards: Int = 0,
)

/** Something that happened, for the browsers to tell. Players are seat numbers. */
data class Event(
    val type: String,
    val player: Int = -1,
    val site: Int? = null,
    val amount: Int? = null,
    val other: Int? = null,
    val card: String? = null,
    val dice: List<Int>? = null,
)

/**
 * The classic game of buying, building and ruining one another, for two to eight players, who are known
 * by their seat. With [maxRounds], the richest player wins after that many rounds.
 */
class Estates(val players: Int, private val maxRounds: Int, private val random: java.util.Random) {
    enum class Phase { ROLL, BUY, AUCTION, DEBT, OFFER, END, OVER }

    val cash = IntArray(players) { 1500 }
    val position = IntArray(players)

    /** 0 for someone free, or else the number of the next attempt to leave. */
    val jail = IntArray(players)
    val bankrupt = BooleanArray(players)

    /** Cards to leave the jail. */
    val passes = IntArray(players)
    val owner = IntArray(40) { -1 }

    /** One to four houses, or five for a hotel. */
    val houses = IntArray(40)
    val mortgaged = BooleanArray(40)

    var phase = Phase.ROLL
        private set
    var current = 0
        private set
    var round = 1
        private set
    var dice = emptyList<Int>()
        private set
    var auction: Auction? = null
        private set
    var offer: Offer? = null
        private set
    val events = mutableListOf<Event>()

    /** The round when each exchange was last refused, by who proposed it, to whom, and the site they wanted. */
    internal val refused = mutableMapOf<Triple<Int, Int, Int>, Int>()
    internal var offersThisTurn = 0

    private val debts = mutableListOf<Debt>()
    private val auctions = mutableListOf<Int>()
    private var forSale = -1
    private var rollsAgain = false
    private var doubles = 0
    private var resumesAt = Phase.ROLL
    private val surprises = (0..15).shuffled(random).toMutableList()
    private val gifts = (0..15).shuffled(random).toMutableList()

    val debt get() = debts.firstOrNull()

    /** The property that the current player may buy, in [Phase.BUY]. */
    val offeredSite get() = forSale

    /** Who has to do something, or null when everybody may. */
    val actor: Int?
        get() = when (phase) {
            Phase.AUCTION, Phase.OVER -> null
            Phase.DEBT -> debts[0].debtor
            Phase.OFFER -> offer!!.to
            else -> current
        }
    val alive get() = (0 until players).filter { !bankrupt[it] }

    /**
     * Houses that the bank can still sell. Hotels can always be turned back into houses, even when the
     * bank has none: it then only sells houses again once enough of them have come back.
     */
    val housesLeft get() = (32 - houses.filter { it < 5 }.sum()).coerceAtLeast(0)
    val hotelsLeft get() = 12 - houses.count { it == 5 }

    // ---- Knowing the board ----

    fun group(site: Int) = GROUPS[BOARD[site].group]
    fun hasGroup(player: Int, site: Int) = group(site).all { owner[it] == player }
    fun isBuilt(site: Int) = group(site).any { houses[it] > 0 }

    fun rent(site: Int, total: Int = dice.sum()): Int {
        val place = BOARD[site]
        val landlord = owner[site]
        if (landlord < 0 || mortgaged[site]) return 0
        val owned = group(site).count { owner[it] == landlord }
        return when (place.kind) {
            Site.Kind.STATION -> 25 shl (owned - 1)
            Site.Kind.SERVICE -> total * (if (owned == 2) 10 else 4)
            else -> if (houses[site] == 0 && hasGroup(landlord, site)) place.rents[0] * 2 else place.rents[houses[site]]
        }
    }

    /** What a player could collect by selling every house and mortgaging everything. */
    fun raisable(player: Int) = BOARD.indices.filter { owner[it] == player }.sumOf {
        houses[it] * BOARD[it].houseCost / 2 + if (mortgaged[it]) 0 else BOARD[it].mortgage
    }

    fun worth(player: Int) = cash[player] + BOARD.indices.filter { owner[it] == player }.sumOf {
        houses[it] * BOARD[it].houseCost + if (mortgaged[it]) BOARD[it].mortgage else BOARD[it].price
    }

    // ---- Moving ----

    fun roll(player: Int, dice: List<Int> = List(2) { random.nextInt(6) + 1 }) {
        check(player, Phase.ROLL)
        this.dice = dice
        offersThisTurn = 0
        val double = dice[0] == dice[1]
        tell("ROLL", player, dice = dice)
        rollsAgain = false
        if (jail[player] > 0) {
            if (!double && jail[player] < 3) {
                jail[player]++
                tell("STAYS", player)
                proceed()
                return
            }
            // After three attempts, one pays and leaves.
            if (!double) owe(player, -1, BAIL)
            jail[player] = 0
            tell("FREE", player)
        } else if (double && ++doubles == 3) {
            goToJail(player)
            proceed()
            return
        } else rollsAgain = double
        advance(player, dice.sum())
        proceed()
    }

    fun payBail(player: Int) {
        check(player, Phase.ROLL)
        if (jail[player] == 0 || cash[player] < BAIL) illegal()
        cash[player] -= BAIL
        jail[player] = 0
        tell("BAIL", player, amount = BAIL)
    }

    fun usePass(player: Int) {
        check(player, Phase.ROLL)
        if (jail[player] == 0 || passes[player] == 0) illegal()
        returnPass(player)
        jail[player] = 0
        tell("PASS", player)
    }

    private fun returnPass(player: Int) {
        passes[player]--
        // Under whichever pile misses it.
        if (SURPRISE_PASS !in surprises) surprises += SURPRISE_PASS else gifts += GIFT_PASS
    }

    private fun advance(player: Int, steps: Int) {
        val to = position[player] + steps
        if (to >= 40) collectSalary(player)
        position[player] = to % 40
        land(player)
    }

    private fun advanceTo(player: Int, site: Int, factor: Int = 1, tenfold: Boolean = false) {
        if (site <= position[player]) collectSalary(player)
        position[player] = site
        land(player, factor, tenfold)
    }

    private fun collectSalary(player: Int) {
        cash[player] += SALARY
        tell("SALARY", player, amount = SALARY)
    }

    private fun goToJail(player: Int) {
        position[player] = JAIL
        jail[player] = 1
        rollsAgain = false
        tell("JAIL", player)
    }

    private fun land(player: Int, factor: Int = 1, tenfold: Boolean = false) {
        val site = position[player]
        val place = BOARD[site]
        when (place.kind) {
            Site.Kind.GO_TO_JAIL -> goToJail(player)
            Site.Kind.TAX -> {
                tell("TAX", player, site, place.price)
                owe(player, -1, place.price)
            }
            Site.Kind.SURPRISE -> surprise(player)
            Site.Kind.GIFT -> gift(player)
            else -> if (place.isProperty) {
                val landlord = owner[site]
                if (landlord < 0) forSale = site
                else if (landlord != player && !mortgaged[site]) {
                    val rent = if (tenfold) dice.sum() * 10 else rent(site) * factor
                    tell("RENT", player, site, rent, landlord)
                    owe(player, landlord, rent)
                } else tell("LAND", player, site)
            } else tell("LAND", player, site)
        }
    }

    private fun surprise(player: Int) {
        val card = surprises.removeAt(0)
        if (card != SURPRISE_PASS) surprises += card
        tell("CARD", player, position[player], card = "s$card")
        when (card) {
            0 -> advanceTo(player, 0)
            1 -> advanceTo(player, 24)
            2 -> advanceTo(player, 11)
            3, 4 -> advanceTo(player, STATIONS.firstOrNull { it > position[player] } ?: STATIONS[0], factor = 2)
            5 -> advanceTo(player, if (position[player] in 12..27) 28 else 12, tenfold = true)
            6 -> cash[player] += 50
            SURPRISE_PASS -> passes[player]++
            8 -> {
                position[player] = (position[player] + 37) % 40
                land(player)
            }
            9 -> goToJail(player)
            10 -> repairs(player, 25, 100)
            11 -> owe(player, -1, 15)
            12 -> advanceTo(player, 5)
            13 -> advanceTo(player, 39)
            14 -> for (other in alive) if (other != player) owe(player, other, 50)
            15 -> cash[player] += 150
        }
    }

    private fun gift(player: Int) {
        val card = gifts.removeAt(0)
        if (card != GIFT_PASS) gifts += card
        tell("CARD", player, position[player], card = "g$card")
        when (card) {
            0 -> advanceTo(player, 0)
            GIFT_PASS -> passes[player]++
            5 -> goToJail(player)
            8 -> for (other in alive) if (other != player) owe(other, player, 10)
            13 -> repairs(player, 40, 115)
            else -> {
                val amount = GIFT_AMOUNTS.getValue(card)
                if (amount > 0) cash[player] += amount else owe(player, -1, -amount)
            }
        }
    }

    private fun repairs(player: Int, perHouse: Int, perHotel: Int) {
        val mine = houses.indices.filter { owner[it] == player }
        val cost = mine.sumOf { if (houses[it] == 5) perHotel else houses[it] * perHouse }
        tell("REPAIRS", player, amount = cost)
        owe(player, -1, cost)
    }

    // ---- What is left to settle, in order ----

    private fun owe(debtor: Int, creditor: Int, amount: Int) {
        if (amount > 0) debts += Debt(debtor, creditor, amount)
    }

    private fun proceed() {
        while (true) {
            val debt = debts.firstOrNull() ?: break
            if (cash[debt.debtor] < debt.amount) {
                phase = Phase.DEBT
                return
            }
            debts.removeAt(0)
            cash[debt.debtor] -= debt.amount
            if (debt.creditor >= 0) cash[debt.creditor] += debt.amount
        }
        if (alive.size == 1) {
            finish()
            return
        }
        if (auction != null) {
            phase = Phase.AUCTION
            return
        }
        if (auctions.isNotEmpty()) {
            startAuction(auctions.removeAt(0))
            return
        }
        phase = when {
            bankrupt[current] -> {
                nextPlayer()
                return
            }
            forSale >= 0 -> Phase.BUY
            rollsAgain -> Phase.ROLL
            else -> Phase.END
        }
    }

    fun endTurn(player: Int) {
        check(player, Phase.END)
        nextPlayer()
    }

    private fun nextPlayer() {
        val before = current
        do current = (current + 1) % players while (bankrupt[current])
        if (current <= before && ++round > maxRounds && maxRounds > 0) {
            finish()
            return
        }
        doubles = 0
        rollsAgain = false
        forSale = -1
        offersThisTurn = 0
        phase = Phase.ROLL
    }

    private fun finish() {
        phase = Phase.OVER
        tell("WINS", ranking()[0])
    }

    /** The richest first, and the ruined last. */
    fun ranking() = (0 until players).sortedByDescending { if (bankrupt[it]) -1 else worth(it) }

    // ---- Buying ----

    fun buy(player: Int) {
        check(player, Phase.BUY)
        val site = forSale
        val price = BOARD[site].price
        if (cash[player] < price) throw IllegalMoveException("NOT_ENOUGH_MONEY")
        cash[player] -= price
        owner[site] = player
        forSale = -1
        tell("BUY", player, site, price)
        proceed()
    }

    fun decline(player: Int) {
        check(player, Phase.BUY)
        val site = forSale
        forSale = -1
        startAuction(site)
    }

    private fun startAuction(site: Int) {
        tell("AUCTION", current, site)
        auction = Auction(site, alive.filter { cash[it] > 0 }.toMutableSet())
        phase = Phase.AUCTION
        checkAuction()
    }

    fun bid(player: Int, amount: Int) {
        val auction = auction ?: illegal()
        if (phase != Phase.AUCTION || player !in auction.bidders || amount <= auction.price) illegal()
        if (amount > cash[player]) throw IllegalMoveException("NOT_ENOUGH_MONEY")
        auction.price = amount
        auction.leader = player
        checkAuction()
    }

    fun pass(player: Int) {
        val auction = auction ?: illegal()
        if (phase != Phase.AUCTION || player == auction.leader || !auction.bidders.remove(player)) illegal()
        checkAuction()
    }

    private fun checkAuction() {
        val auction = auction!!
        // Those who cannot go higher are out.
        auction.bidders.removeAll { it != auction.leader && cash[it] <= auction.price }
        if (auction.bidders.any { it != auction.leader }) return
        if (auction.leader >= 0) {
            cash[auction.leader] -= auction.price
            owner[auction.site] = auction.leader
            tell("WON", auction.leader, auction.site, auction.price)
        } else tell("UNSOLD", site = auction.site)
        this.auction = null
        proceed()
    }

    // ---- Managing ----

    private fun mayManage(player: Int, selling: Boolean) =
        player == actor && (phase in listOf(Phase.ROLL, Phase.BUY, Phase.END) || (selling && phase == Phase.DEBT))

    fun canBuild(player: Int, site: Int): Boolean {
        val place = BOARD[site]
        return mayManage(player, false) && place.kind == Site.Kind.STREET && hasGroup(player, site) && houses[site] < 5 &&
            group(site).none { mortgaged[it] || houses[it] < houses[site] } && cash[player] >= place.houseCost &&
            (if (houses[site] == 4) hotelsLeft > 0 else housesLeft > 0)
    }

    fun build(player: Int, site: Int) {
        if (!canBuild(player, site)) illegal()
        cash[player] -= BOARD[site].houseCost
        houses[site]++
        tell(if (houses[site] == 5) "HOTEL" else "HOUSE", player, site, BOARD[site].houseCost)
    }

    fun canSell(player: Int, site: Int) = mayManage(player, true) && owner[site] == player && houses[site] > 0 &&
        group(site).none { houses[it] > houses[site] }

    fun sell(player: Int, site: Int) {
        if (!canSell(player, site)) illegal()
        houses[site]--
        cash[player] += BOARD[site].houseCost / 2
        tell("SELL", player, site, BOARD[site].houseCost / 2)
        if (phase == Phase.DEBT) proceed()
    }

    fun canMortgage(player: Int, site: Int) =
        mayManage(player, true) && owner[site] == player && !mortgaged[site] && !isBuilt(site)

    fun mortgage(player: Int, site: Int) {
        if (!canMortgage(player, site)) illegal()
        mortgaged[site] = true
        cash[player] += BOARD[site].mortgage
        tell("MORTGAGE", player, site, BOARD[site].mortgage)
        if (phase == Phase.DEBT) proceed()
    }

    fun canRedeem(player: Int, site: Int) =
        mayManage(player, false) && owner[site] == player && mortgaged[site] && cash[player] >= BOARD[site].redemption

    fun redeem(player: Int, site: Int) {
        if (!canRedeem(player, site)) illegal()
        mortgaged[site] = false
        cash[player] -= BOARD[site].redemption
        tell("REDEEM", player, site, BOARD[site].redemption)
    }

    fun mustGiveUp(player: Int) = phase == Phase.DEBT && player == actor && cash[player] + raisable(player) < debts[0].amount

    fun giveUp(player: Int) {
        if (!mustGiveUp(player)) illegal()
        val creditor = debts[0].creditor
        tell("BANKRUPT", player, other = creditor.takeIf { it >= 0 })
        for (site in BOARD.indices) if (owner[site] == player) {
            cash[player] += houses[site] * BOARD[site].houseCost / 2
            houses[site] = 0
            owner[site] = creditor
            if (creditor < 0) {
                mortgaged[site] = false
                auctions += site
            }
        }
        if (creditor >= 0) {
            cash[creditor] += cash[player]
            passes[creditor] += passes[player]
            passes[player] = 0
        } else while (passes[player] > 0) returnPass(player)
        cash[player] = 0
        bankrupt[player] = true
        // Nobody pays the ruined any more, nor do they.
        val left = debts.filter { it.debtor != player }.map { if (it.creditor == player) Debt(it.debtor, -1, it.amount) else it }
        debts.clear()
        debts += left
        if (player == current) forSale = -1
        proceed()
    }

    // ---- Exchanges ----

    fun mayOffer(player: Int) = player == actor && (phase == Phase.ROLL || phase == Phase.END)

    private fun isFair(offer: Offer): Boolean {
        fun holds(player: Int, sites: Set<Int>, money: Int, cards: Int) =
            sites.all { it in 0..39 && owner[it] == player && !isBuilt(it) } && money in 0..cash[player] && cards in 0..passes[player]
        return offer.to in 0 until players && offer.to != offer.from && !bankrupt[offer.to] &&
            holds(offer.from, offer.give, offer.giveCash, offer.giveCards) &&
            holds(offer.to, offer.take, offer.takeCash, offer.takeCards) &&
            offer.give.size + offer.giveCash + offer.giveCards > 0 && offer.take.size + offer.takeCash + offer.takeCards > 0
    }

    fun propose(offer: Offer) {
        if (!mayOffer(offer.from) || !isFair(offer)) illegal()
        this.offer = offer
        offersThisTurn++
        resumesAt = phase
        phase = Phase.OFFER
        tell("OFFER", offer.from, other = offer.to)
    }

    fun answer(player: Int, accepted: Boolean) {
        val offer = offer ?: illegal()
        check(player, Phase.OFFER)
        if (accepted) {
            offer.give.forEach { owner[it] = offer.to }
            offer.take.forEach { owner[it] = offer.from }
            cash[offer.from] += offer.takeCash - offer.giveCash
            cash[offer.to] += offer.giveCash - offer.takeCash
            passes[offer.from] += offer.takeCards - offer.giveCards
            passes[offer.to] += offer.giveCards - offer.takeCards
        } else offer.take.forEach { refused[Triple(offer.from, offer.to, it)] = round }
        tell(if (accepted) "DEAL" else "NO_DEAL", player, other = offer.from)
        this.offer = null
        phase = resumesAt
    }

    private fun tell(
        type: String, player: Int = -1, site: Int? = null, amount: Int? = null, other: Int? = null,
        card: String? = null, dice: List<Int>? = null,
    ) {
        events += Event(type, player, site, amount, other, card, dice)
    }

    private fun check(player: Int, expected: Phase) {
        if (phase != expected || player != actor) throw IllegalMoveException("NOT_YOUR_TURN")
    }

    private fun illegal(): Nothing = throw IllegalMoveException("ILLEGAL_MOVE")

    companion object {
        const val SALARY = 200
        const val BAIL = 50
        const val JAIL = 10
        private const val SURPRISE_PASS = 7
        private const val GIFT_PASS = 4
        private val GIFT_AMOUNTS =
            mapOf(1 to 200, 2 to -50, 3 to 50, 6 to 100, 7 to 20, 9 to 100, 10 to -100, 11 to -50, 12 to 25, 14 to 10, 15 to 100)

        private fun street(group: Int, price: Int, vararg rents: Int) = Site(Site.Kind.STREET, price, group, rents.toList())
        private val station = Site(Site.Kind.STATION, 200, 8)
        private val service = Site(Site.Kind.SERVICE, 150, 9)
        private val surprise = Site(Site.Kind.SURPRISE)
        private val gift = Site(Site.Kind.GIFT)

        val BOARD = listOf(
            Site(Site.Kind.START),
            street(0, 60, 2, 10, 30, 90, 160, 250), gift, street(0, 60, 4, 20, 60, 180, 320, 450),
            Site(Site.Kind.TAX, 200), station,
            street(1, 100, 6, 30, 90, 270, 400, 550), surprise, street(1, 100, 6, 30, 90, 270, 400, 550),
            street(1, 120, 8, 40, 100, 300, 450, 600),
            Site(Site.Kind.JAIL),
            street(2, 140, 10, 50, 150, 450, 625, 750), service, street(2, 140, 10, 50, 150, 450, 625, 750),
            street(2, 160, 12, 60, 180, 500, 700, 900), station,
            street(3, 180, 14, 70, 200, 550, 750, 950), gift, street(3, 180, 14, 70, 200, 550, 750, 950),
            street(3, 200, 16, 80, 220, 600, 800, 1000),
            Site(Site.Kind.REST),
            street(4, 220, 18, 90, 250, 700, 875, 1050), surprise, street(4, 220, 18, 90, 250, 700, 875, 1050),
            street(4, 240, 20, 100, 300, 750, 925, 1100), station,
            street(5, 260, 22, 110, 330, 800, 975, 1150), street(5, 260, 22, 110, 330, 800, 975, 1150), service,
            street(5, 280, 24, 120, 360, 850, 1025, 1200),
            Site(Site.Kind.GO_TO_JAIL),
            street(6, 300, 26, 130, 390, 900, 1100, 1275), street(6, 300, 26, 130, 390, 900, 1100, 1275), gift,
            street(6, 320, 28, 150, 450, 1000, 1200, 1400), station, surprise,
            street(7, 350, 35, 175, 500, 1100, 1300, 1500), Site(Site.Kind.TAX, 100),
            street(7, 400, 50, 200, 600, 1400, 1700, 2000),
        )
        val GROUPS = (0..9).map { group -> BOARD.indices.filter { BOARD[it].group == group } }
        private val STATIONS = GROUPS[8]
    }
}
