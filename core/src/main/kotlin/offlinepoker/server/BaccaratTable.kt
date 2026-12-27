package offlinepoker.server

import offlinepoker.engine.BaccaratRound
import offlinepoker.engine.Card

class BaccaratTable(casino: TableContext, private val newShoe: () -> List<Card>) : SpotTable(casino) {
    override val spots = BaccaratRound.spots
    override val simpleSpots = listOf("player", "banker")
    override val stepMs = 900L
    private var cards: BaccaratRound? = null

    /** One step per card, and one more to look at the last. */
    override val durationMs get() = stepMs * (cards!!.player.size + cards!!.banker.size + 1)

    init {
        openBetting()
    }

    override fun draw() {
        cards = BaccaratRound(newShoe())
    }

    override fun net(bets: Map<String, Int>) = cards!!.net(bets)

    override fun summary() = cards!!.winner

    override fun describeDraw(): Map<String, Any?> {
        val round = cards?.takeIf { drawing || drawn }
        val shown = if (drawn) 6 else (elapsedMs / stepMs).toInt() + 1
        // In dealing order: two cards each in turn, then the third cards.
        val playerCards = round?.player.orEmpty()
        val player = playerCards.filterIndexed { i, _ -> shown > i * 2 }
        val banker = round?.banker.orEmpty().filterIndexed { i, _ -> shown > if (i < 2) i * 2 + 1 else playerCards.size + 2 }
        return mapOf(
            "playerCards" to player.map { it.toString() },
            "bankerCards" to banker.map { it.toString() },
            "playerTotal" to BaccaratRound.total(player),
            "bankerTotal" to BaccaratRound.total(banker),
            "winner" to if (drawn) round?.winner else null,
        )
    }
}
