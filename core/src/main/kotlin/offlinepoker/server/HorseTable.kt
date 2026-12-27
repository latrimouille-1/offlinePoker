package offlinepoker.server

import offlinepoker.engine.HorseRace

class HorseTable(casino: TableContext) : SpotTable(casino) {
    override val spots = HorseRace.spots
    override val simpleSpots = spots
    override val durationMs = 10_000L
    private var race = HorseRace.random(casino.random)
    private var order = emptyList<Int>()

    init {
        openBetting()
    }

    override fun next() {
        super.next()
        race = HorseRace.random(casino.random)
    }

    override fun draw() {
        order = race.run(casino.random)
    }

    override fun net(bets: Map<String, Int>) = race.net(bets, order)

    override fun summary() = order[0] + 1

    override fun describeDraw() = mapOf(
        "winOdds" to race.winOdds,
        "placeOdds" to race.placeOdds,
        // Known from the start, so that every phone shows the same race. Nobody can bet any more.
        "order" to if (drawing || drawn) order else null,
        "elapsed" to if (drawing) elapsedMs else durationMs,
        "duration" to durationMs,
    )
}
