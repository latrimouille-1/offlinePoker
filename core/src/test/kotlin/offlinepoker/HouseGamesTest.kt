package offlinepoker

import offlinepoker.engine.BaccaratRound
import offlinepoker.engine.BlackjackRound
import offlinepoker.engine.Card
import offlinepoker.engine.HorseRace
import offlinepoker.engine.SicBo
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HouseGamesTest {
    private val random = Random(7)

    // ---- Sic bo ----

    @Test
    fun everySicBoBetFavoursTheHouseSlightly() {
        val rolls = (0 until 216).map { listOf(it / 36 + 1, it / 6 % 6 + 1, it % 6 + 1) }
        assertEquals(37, SicBo.spots.toSet().size)
        for (spot in SicBo.spots) {
            val average = rolls.sumOf { SicBo.result(spot, it) } / 216.0
            assertTrue(average in -0.20..-0.02, "$spot: $average")
        }
        // The published house edge of the simplest bets.
        for (spot in SicBo.simpleSpots) assertEquals(-6, rolls.sumOf { SicBo.result(spot, it) }, spot)
        assertEquals(-17, rolls.sumOf { SicBo.result("s3", it) })
    }

    @Test
    fun sicBoPayouts() {
        fun wins(vararg dice: Int) = SicBo.spots.associateWith { SicBo.result(it, dice.toList()) }.filterValues { it > 0 }
        assertEquals(mapOf("small" to 1, "even" to 1, "t8" to 8, "s2" to 1, "s3" to 2, "w3" to 10), wins(2, 3, 3))
        assertEquals(mapOf("any" to 30, "t15" to 17, "s5" to 3, "w5" to 10, "x5" to 180), wins(5, 5, 5))
        assertEquals(60L - 10 - 10, SicBo.net(mapOf("s3" to 30, "big" to 10, "any" to 10), listOf(2, 3, 3)))
    }

    // ---- Baccarat ----

    /** Cards are dealt in turn: player, banker, player, banker, then the third cards. */
    private fun baccarat(cards: String) = BaccaratRound(Card.parseAll(cards) + Card.fullDeck())

    private fun drawn(cards: String) = baccarat(cards).let { it.player.size to it.banker.size }

    @Test
    fun baccaratThirdCards() {
        assertEquals(2 to 2, drawn("8h 2d Kh 3d"), "a natural 8 ends the round")
        assertEquals(2 to 2, drawn("2h 9d Kh Kd"), "so does the banker's natural")
        assertEquals(2 to 2, drawn("6h 6d Kh Kd"), "both stand")
        assertEquals(2 to 3, drawn("7h 5d Kh Kd"), "the player stands, the banker draws on 5")
        assertEquals(3 to 2, drawn("5h 7d Kh Kd 2c"))
        // The banker's decision depends on the player's third card.
        val drawsOn = mapOf(2 to (0..9).toList(), 3 to (0..9) - 8, 4 to (2..7).toList(), 5 to (4..7).toList(), 6 to listOf(6, 7))
        for ((total, thirds) in drawsOn) for (third in 0..9) {
            val card = "T A 2 3 4 5 6 7 8 9".split(' ')[third]
            assertEquals(if (third in thirds) 3 else 2, drawn("Kh ${total}d Qh Kd ${card}c").second, "$total against $third")
        }
    }

    @Test
    fun baccaratPayouts() {
        fun nets(cards: String) = baccarat(cards).let { round -> BaccaratRound.spots.map { round.net(mapOf(it to 100)) } }
        // In order: player, tie, banker, player pair, banker pair.
        assertEquals(listOf(100L, -100, -100, -100, -100), nets("9h 2d Kh 5d"))
        assertEquals(listOf(-100L, -100, 95, 1100, -100), nets("Kh 9d Kd Qc"))
        assertEquals(listOf(0L, 800, 0, -100, 1100), nets("8h 4d Kh 4c"))
        assertEquals(9L, baccarat("Kh 9d Kd Qc").net(mapOf("banker" to 10)), "the commission is rounded in favour of the house")
    }

    @Test
    fun baccaratHasItsKnownProbabilities() {
        val count = 400_000
        val shoe = BlackjackRound.shoe().toMutableList()
        val winners = (1..count).groupingBy {
            // Only the first cards matter, so only they need to be shuffled.
            for (i in 0 until 6) java.util.Collections.swap(shoe, i, i + random.nextInt(shoe.size - i))
            BaccaratRound(shoe.subList(0, 6)).winner
        }.eachCount()
        assertEquals(0.4586, winners[BaccaratRound.Winner.BANKER]!! / count.toDouble(), 0.004)
        assertEquals(0.4462, winners[BaccaratRound.Winner.PLAYER]!! / count.toDouble(), 0.004)
        assertEquals(0.0952, winners[BaccaratRound.Winner.TIE]!! / count.toDouble(), 0.003)
    }

    // ---- Horse racing ----

    @Test
    fun horseOddsMatchTheirChances() {
        repeat(3) {
            val race = HorseRace.random(random)
            val count = 200_000
            val first = IntArray(6)
            val placed = IntArray(6)
            repeat(count) {
                val order = race.run(random)
                assertEquals(6, order.toSet().size)
                first[order[0]]++
                placed[order[0]]++
                placed[order[1]]++
            }
            for (horse in 0 until 6) {
                assertEquals(0.94, first[horse] * race.winOdds[horse] / 10.0 / count, 0.04)
                assertEquals(0.93, placed[horse] * race.placeOdds[horse] / 10.0 / count, 0.05)
            }
        }
    }

    @Test
    fun noHorseIsEverASureProfit() = repeat(20_000) {
        val race = HorseRace.random(random)
        for (horse in 0 until 6) assertTrue(race.placeChance(horse) * race.placeOdds[horse] <= 9.5 + 1e-9)
    }

    @Test
    fun horsePayouts() {
        val race = HorseRace(List(6) { 1 / 6.0 })
        assertEquals(List(6) { 57 }, race.winOdds)
        assertEquals(List(6) { 28 }, race.placeOdds)
        val order = listOf(2, 4, 0, 1, 3, 5)
        assertEquals(470L, race.net(mapOf("g3" to 100), order))
        assertEquals(180L, race.net(mapOf("p5" to 100), order))
        assertEquals(-200L, race.net(mapOf("g5" to 100, "p1" to 100), order))
    }
}
