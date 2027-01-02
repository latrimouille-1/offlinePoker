package offlinepoker.engine

import java.util.Random
import offlinepoker.engine.Estates.Companion.BOARD
import offlinepoker.engine.Estates.Phase

/** Computer players for the property game. Everything is public in it, so there is nothing to hide from them. */
object EstatesBot {
    /** Money that a careful player keeps for the next rents. */
    private fun reserve(game: Estates, player: Int, level: BotLevel): Int {
        val danger = BOARD.indices.filter { BOARD[it].isProperty && game.owner[it] >= 0 && game.owner[it] != player }
            .maxOfOrNull { game.rent(it, 7) } ?: 0
        return when (level) {
            BotLevel.EASY -> 300
            BotLevel.NORMAL -> (danger / 2).coerceIn(50, 400)
            BotLevel.HARD -> (danger / 3).coerceIn(50, 350)
        }
    }

    /** What a property is worth to a player, above all when it completes a group. */
    private fun value(game: Estates, player: Int, site: Int, owned: (Int) -> Boolean): Double {
        val place = BOARD[site]
        val group = game.group(site)
        val mine = group.count { it != site && owned(it) }
        val factor = when {
            place.kind == Site.Kind.STATION -> 1.0 + mine * 0.15
            place.kind == Site.Kind.SERVICE -> 0.8 + mine * 0.2
            mine == group.size - 1 -> 2.2
            mine > 0 -> 1.3
            else -> 1.0
        }
        return place.price * factor - if (game.mortgaged[site]) place.redemption else 0
    }

    private fun worth(game: Estates, player: Int, sites: Set<Int>) = sites.sumOf { value(game, player, it) { other -> other in sites } }

    /** Plays once for [player], who has something to do. */
    fun act(game: Estates, player: Int, level: BotLevel, random: Random) {
        when (game.phase) {
            Phase.AUCTION -> bid(game, player, level, random)
            Phase.DEBT -> raiseMoney(game, player)
            Phase.OFFER -> game.answer(player, accepts(game, game.offer!!, level))
            Phase.BUY -> {
                val site = game.offeredSite
                val price = BOARD[site].price
                val keen = value(game, player, site) { game.owner[it] == player } > price * 1.2
                val limit = if (keen) 0 else if (level == BotLevel.EASY) 250 else 40
                if (game.cash[player] - price >= limit) game.buy(player) else game.decline(player)
            }
            Phase.ROLL -> when {
                game.jail[player] > 0 -> leaveJail(game, player)
                improve(game, player, level) -> Unit
                else -> game.roll(player)
            }
            Phase.END -> if (!improve(game, player, level)) {
                val offer = if (level != BotLevel.EASY && game.offersThisTurn == 0) bestOffer(game, player, level) else null
                if (offer != null) game.propose(offer) else game.endTurn(player)
            }
            Phase.OVER -> Unit
        }
    }

    private fun leaveJail(game: Estates, player: Int) {
        // Late in the game, the jail is the safest place.
        val dangerous = (11..39).count { game.owner[it] >= 0 && game.owner[it] != player && game.houses[it] > 1 } > 2
        when {
            dangerous -> game.roll(player)
            game.passes[player] > 0 -> game.usePass(player)
            game.cash[player] >= 200 -> game.payBail(player)
            else -> game.roll(player)
        }
    }

    /** Builds or pays a mortgage back if that is wise, and returns whether it did. */
    private fun improve(game: Estates, player: Int, level: BotLevel): Boolean {
        val spare = game.cash[player] - reserve(game, player, level)
        // The third house brings the most. Build there first, where one may build.
        val site = BOARD.indices.filter { game.canBuild(player, it) && BOARD[it].houseCost <= spare }
            .filter { level != BotLevel.EASY || game.houses[it] < 3 }
            .maxByOrNull { site ->
                val rents = BOARD[site].rents
                (rents[game.houses[site] + 1] - rents[game.houses[site]]).toDouble() / BOARD[site].houseCost
            }
        if (site != null) {
            game.build(player, site)
            return true
        }
        val redeemable = BOARD.indices.filter { game.canRedeem(player, it) && BOARD[it].redemption <= spare - 100 }
            .maxByOrNull { if (game.hasGroup(player, it)) 10_000 + BOARD[it].price else BOARD[it].price } ?: return false
        game.redeem(player, redeemable)
        return true
    }

    private fun raiseMoney(game: Estates, player: Int) {
        if (game.mustGiveUp(player)) {
            game.giveUp(player)
            return
        }
        val sites = BOARD.indices
        // Lone properties go first, then houses, then the rest.
        val lone = sites.filter { game.canMortgage(player, it) && !game.hasGroup(player, it) }.minByOrNull { BOARD[it].price }
        if (lone != null) return game.mortgage(player, lone)
        val bare = sites.filter { game.canMortgage(player, it) }.minByOrNull { BOARD[it].price }
        if (bare != null) return game.mortgage(player, bare)
        game.sell(player, sites.filter { game.canSell(player, it) }.minBy { BOARD[it].price })
    }

    /** Whether [player] still has something to say in the auction. */
    fun isWaitedFor(game: Estates, player: Int) =
        game.auction?.let { player in it.bidders && player != it.leader } == true

    private fun bid(game: Estates, player: Int, level: BotLevel, random: Random) {
        val auction = game.auction!!
        val site = auction.site
        val own = value(game, player, site) { game.owner[it] == player }
        // Also keep others from completing a group.
        val blocking = if (level == BotLevel.EASY) 0.0
        else game.alive.filter { it != player }.maxOf { other -> value(game, other, site) { game.owner[it] == other } } * 0.6
        val limit = minOf(maxOf(own, blocking), game.cash[player] - reserve(game, player, level) / 2.0)
        val next = auction.price + maxOf(5, auction.price / 20 * 5) + random.nextInt(3) * 5
        if (next <= limit) game.bid(player, next) else game.pass(player)
    }

    /** How much better off [player] is with this offer. */
    private fun benefit(game: Estates, offer: Offer, player: Int): Double {
        val gains = if (player == offer.from) offer.take else offer.give
        val losses = if (player == offer.from) offer.give else offer.take
        val money = (offer.takeCash - offer.giveCash + (offer.takeCards - offer.giveCards) * 40) * (if (player == offer.from) 1 else -1)
        val before = BOARD.indices.filter { game.owner[it] == player }.toSet()
        return worth(game, player, before - losses + gains) - worth(game, player, before) + money
    }

    internal fun accepts(game: Estates, offer: Offer, level: BotLevel): Boolean {
        val mine = benefit(game, offer, offer.to)
        val theirs = benefit(game, offer, offer.from)
        // Giving someone a whole group has to be paid for.
        val share = when (level) { BotLevel.EASY -> 0.0; BotLevel.NORMAL -> 0.4; BotLevel.HARD -> 0.6 }
        return game.cash[offer.to] - offer.takeCash >= 0 && mine > 0 && mine >= theirs * share
    }

    /** An exchange that completes one of our groups, and that the other side should like too. */
    private fun bestOffer(game: Estates, player: Int, level: BotLevel): Offer? {
        val mine = BOARD.indices.filter { game.owner[it] == player && !game.isBuilt(it) }
        val wanted = BOARD.indices.filter { site ->
            val place = BOARD[site]
            val holder = game.owner[site]
            place.kind == Site.Kind.STREET && holder >= 0 && holder != player && !game.isBuilt(site) &&
                game.group(site).all { it == site || game.owner[it] == player } &&
                game.round - (game.refused[Triple(player, holder, site)] ?: -100) >= 6
        }
        val spare = (game.cash[player] - 150).coerceAtLeast(0)
        return wanted.flatMap { site ->
            val group = game.group(site)
            val gifts = listOf(emptySet<Int>()) + mine.filter { it !in group }.map { setOf(it) }
            gifts.flatMap { give ->
                listOf(0, 50, 100, 200, 300, 400, 600, 800, 1000).filter { it <= spare }
                    .map { Offer(player, game.owner[site], give, setOf(site), giveCash = it) }
            }
        }.filter { it.give.isNotEmpty() || it.giveCash > 0 }
            .filter { benefit(game, it, player) > 0 && accepts(game, it, BotLevel.HARD) }
            .maxByOrNull { benefit(game, it, player) - if (level == BotLevel.HARD) benefit(game, it, it.to) * 0.5 else 0.0 }
    }
}
