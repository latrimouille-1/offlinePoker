package offlinepoker

import offlinepoker.engine.Roulette
import kotlin.test.Test
import kotlin.test.assertEquals

class RouletteTest {
    @Test
    fun everyBetHasTheHouseEdgeOfASingleZero() {
        assertEquals(49, Roulette.spots.toSet().size)
        for (spot in Roulette.spots) {
            // Over the 37 numbers, each bet loses exactly one chip.
            assertEquals(-1L, (0..36).sumOf { Roulette.net(mapOf(spot to 1), it) }, spot)
        }
    }

    @Test
    fun spotsCoverTheRightNumbers() {
        fun covered(spot: String) = (0..36).filter { Roulette.wins(spot, it) }
        assertEquals((1..36).toList(), (covered("red") + covered("black")).sorted())
        assertEquals((1..18).toList(), covered("low"))
        assertEquals((25..36).toList(), covered("d3"))
        assertEquals(listOf(3, 6, 9, 12, 15, 18, 21, 24, 27, 30, 33, 36), covered("c3"))
        assertEquals(listOf(0), covered("n0"))
        assertEquals(listOf(17), covered("n17"))
        assertEquals(listOf("black", "c2", "d2", "low", "n17", "odd"), Roulette.spots.filter { Roulette.wins(it, 17) }.sorted())
    }

    @Test
    fun betsAreAddedUp() =
        assertEquals(350L + 20 - 5, Roulette.net(mapOf("n17" to 10, "black" to 20, "red" to 5), 17))
}
