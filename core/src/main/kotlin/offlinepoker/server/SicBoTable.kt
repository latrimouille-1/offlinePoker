package offlinepoker.server

import offlinepoker.engine.SicBo

class SicBoTable(casino: TableContext, private val rollDie: () -> Int) : SpotTable(casino) {
    override val spots = SicBo.spots
    override val simpleSpots = SicBo.simpleSpots
    override val durationMs = 2500L
    private var dice = emptyList<Int>()

    init {
        openBetting()
    }

    override fun draw() {
        dice = List(3) { rollDie() }.sorted()
    }

    override fun net(bets: Map<String, Int>) = SicBo.net(bets, dice)

    override fun summary() = dice.sum()

    override fun describeDraw() = mapOf("dice" to if (drawn) dice else null)
}
