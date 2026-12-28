package offlinepoker

import offlinepoker.engine.BotLevel
import offlinepoker.engine.Tarot
import offlinepoker.engine.TarotBid
import offlinepoker.engine.TarotBot
import offlinepoker.engine.TarotDeal
import offlinepoker.engine.TarotDeal.Phase
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertTrue

class TarotBotTest {
    /** The same deals are played by both levels against the same opponents, to compare only the skill. */
    @Test
    fun betterBotsPlayTheirCardsBetter() {
        val random = Random(4)
        var slowest = 0L
        fun score(deck: List<Int>, level: BotLevel, asTaker: Boolean): Int {
            val deal = TarotDeal(4, 0, deck)
            deal.bid(0, TarotBid.PETITE)
            for (seat in 1..3) deal.bid(seat, TarotBid.PASS)
            deal.discard(0, TarotBot.discard(deal, 0, BotLevel.EASY, random))
            while (deal.phase == Phase.PLAYING) {
                if (deal.trickDone) {
                    deal.collect()
                    continue
                }
                val seat = deal.actor
                val start = System.nanoTime()
                val card = TarotBot.play(deal, seat, if ((seat == 0) == asTaker) level else BotLevel.EASY, random)
                slowest = maxOf(slowest, System.nanoTime() - start)
                deal.play(seat, card)
            }
            return deal.result!!.score * if (asTaker) 1 else -1
        }
        val decks = generateSequence { Tarot.deck.shuffled(random) }.filter { TarotDeal(4, 0, it).phase != Phase.CANCELLED }.take(60).toList()
        val average = BotLevel.entries.associateWith { level -> decks.sumOf { score(it, level, true) + score(it, level, false) } / 120.0 }
        println("Tarot, average points against easy bots: $average, slowest decision ${slowest / 1_000_000} ms")
        assertTrue(average.getValue(BotLevel.NORMAL) > average.getValue(BotLevel.EASY) + 2, "$average")
        assertTrue(average.getValue(BotLevel.HARD) > average.getValue(BotLevel.EASY) + 4, "$average")
    }
}
