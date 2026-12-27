package offlinepoker.server

import offlinepoker.engine.Roulette

class RouletteTable(casino: TableContext, private val spin: () -> Int) : SpotTable(casino) {
    override val spots = Roulette.spots
    override val simpleSpots = Roulette.simpleSpots
    override val durationMs = 6000L
    private var number = 0

    init {
        openBetting()
    }

    override fun draw() {
        number = spin()
    }

    override fun net(bets: Map<String, Int>) = Roulette.net(bets, number)

    override fun summary() = number

    // Known from the start of the spin, so that the wheel can stop on it. Nobody can bet any more.
    override fun describeDraw() = mapOf("number" to if (drawing || drawn) number else null)
}
