package offlinepoker.engine

/** A round of baccarat (punto banco), dealt entirely by the rules: nobody has a decision to make. */
class BaccaratRound(deck: List<Card>) {
    enum class Winner { PLAYER, BANKER, TIE }

    val player: List<Card>
    val banker: List<Card>

    init {
        val cards = ArrayDeque(deck)
        val first = List(4) { cards.removeFirst() }
        var playerCards = listOf(first[0], first[2])
        var bankerCards = listOf(first[1], first[3])
        // Eight or nine with two cards ends the round at once.
        if (total(playerCards) < 8 && total(bankerCards) < 8) {
            val third = if (total(playerCards) <= 5) cards.removeFirst() else null
            if (third != null) playerCards = playerCards + third
            if (bankerDraws(total(bankerCards), third?.let(::value))) bankerCards = bankerCards + cards.removeFirst()
        }
        player = playerCards
        banker = bankerCards
    }

    val winner = total(player).compareTo(total(banker)).let {
        if (it > 0) Winner.PLAYER else if (it < 0) Winner.BANKER else Winner.TIE
    }

    /** Chips won or lost overall. */
    fun net(bets: Map<String, Int>): Long = bets.entries.sumOf { (spot, amount) ->
        val bet = amount.toLong()
        fun pays(wins: Boolean, odds: Int) = if (wins) bet * odds else -bet
        when (spot) {
            // A tie returns the bets on both sides.
            "player" -> if (winner == Winner.TIE) 0 else pays(winner == Winner.PLAYER, 1)
            // The bank wins a little more often, so 5 % is kept from its winnings.
            "banker" -> if (winner == Winner.BANKER) bet * 95 / 100 else if (winner == Winner.TIE) 0 else -bet
            "tie" -> pays(winner == Winner.TIE, 8)
            "pp" -> pays(player[0].rank == player[1].rank, 11)
            else -> pays(banker[0].rank == banker[1].rank, 11)
        }
    }

    companion object {
        /** "pp" and "bp" are pairs in the first two cards of the player and of the banker. */
        val spots = listOf("player", "tie", "banker", "pp", "bp")

        fun value(card: Card) = if (card.rank == 14) 1 else if (card.rank >= 10) 0 else card.rank

        fun total(cards: List<Card>) = cards.sumOf(::value) % 10

        private fun bankerDraws(total: Int, playerThird: Int?) = when {
            playerThird == null -> total <= 5
            total <= 2 -> true
            total == 3 -> playerThird != 8
            total == 4 -> playerThird in 2..7
            total == 5 -> playerThird in 4..7
            total == 6 -> playerThird in 6..7
            else -> false
        }
    }
}
