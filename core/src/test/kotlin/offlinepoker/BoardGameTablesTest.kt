package offlinepoker

import offlinepoker.engine.BotLevel
import offlinepoker.server.Casino
import offlinepoker.server.EstatesTable
import offlinepoker.server.GameException
import offlinepoker.server.GameType
import offlinepoker.server.Settings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Chess and the property game, as the phones see them. */
@Suppress("UNCHECKED_CAST")
class BoardGameTablesTest {
    private var time = 1_000_000L
    private val casino = Casino("key", { time })
    private val settings = Settings(botLevel = BotLevel.EASY)

    private fun state(token: String? = null) = casino.awaitState(token, null, 0, 0)
    private fun id(token: String) = state(token)["you"].toString()
    private fun act(token: String, vararg params: Pair<String, String>) =
        casino.act(token, (mapOf(*params) + ("turn" to state()["turn"].toString()))::get)

    private fun chess(white: String, black: String) =
        casino.openTable(GameType.CHESS, mapOf("chessWhite" to white, "chessBlack" to black)::get)

    private fun refusal(move: () -> Unit) = assertFailsWith<GameException> { move() }.code

    @Test
    fun chessBetweenTwoPeopleWhileAnotherWatches() {
        val (ana, bob, cleo) = listOf("Ana", "Bob", "Cleo").map(casino::join)
        casino.openCasino(settings)
        assertEquals("SAME_PLAYER", refusal { chess(id(ana), id(ana)) })
        chess(id(bob), id(ana))
        assertEquals(20, (state(bob)["actions"] as List<*>).size)
        assertNull(state(ana)["actions"])
        assertNull(state(cleo)["actions"])
        assertEquals("WRONG_PHASE", refusal { act(cleo, "type" to "MOVE", "move" to "e2e4") })
        assertEquals("NOT_YOUR_TURN", refusal { act(ana, "type" to "MOVE", "move" to "e7e5") })

        act(bob, "type" to "OFFER_DRAW")
        assertEquals("WRONG_PHASE", refusal { act(bob, "type" to "ACCEPT_DRAW") })
        act(ana, "type" to "REFUSE_DRAW")
        assertEquals("ILLEGAL_MOVE", refusal { act(bob, "type" to "OFFER_DRAW") })
        for ((token, move) in listOf(bob to "f2f3", ana to "e7e5", bob to "g2g4", ana to "d8h4")) act(token, "type" to "MOVE", "move" to move)
        assertEquals(listOf("RESULT", "CHECKMATE", id(ana)), listOf("phase", "end", "winner").map { state()[it].toString() })

        casino.next(cleo)
        assertEquals(id(ana), state()["white"], "the colors are swapped")
        casino.kick(id(ana))
        assertEquals(listOf("RESIGNATION", id(bob)), listOf("end", "winner").map { state()[it].toString() })
        assertEquals("WRONG_PHASE", refusal { casino.next(bob) })
    }

    @Test
    fun chessAgainstABot() {
        val ana = casino.join("Ana")
        casino.openCasino(settings)
        chess(id(ana), "BOT")
        assertEquals(2, (state()["players"] as List<*>).size)
        repeat(6) {
            if (state()["phase"] == "PLAYING") act(ana, "type" to "MOVE", "move" to (state(ana)["actions"] as List<String>)[0])
            time += 3000
            casino.tick()
        }
        assertTrue(state()["phase"] == "RESULT" || state()["moveCount"] == 12)
        assertEquals(1000, (state()["players"] as List<Map<String, Any?>>)[0]["stack"])
    }

    @Test
    fun aPropertyGameWithPeopleAndBots() {
        val tokens = listOf("Ana", "Bob").map(casino::join)
        casino.addBots(2)
        casino.openCasino(settings)
        casino.openTable(GameType.ESTATES, mapOf("estatesRounds" to "15")::get)
        assertEquals(4, (state()["seats"] as List<*>).size)
        var auctions = 0
        for (step in 0 until 20_000) {
            val s = state()
            if (s["phase"] == "RESULT") break
            for (token in tokens) {
                val mine = state(token)
                val actions = mine["actions"] as Map<String, Any?>? ?: continue
                val type = when (mine["phase"]) {
                    "ROLL" -> "ROLL"
                    "BUY" -> "DECLINE"
                    "END" -> "END"
                    "OFFER" -> "REFUSE"
                    "DEBT" -> when {
                        (mine["debt"] as Map<String, Any?>)["hopeless"] == true -> "GIVE_UP"
                        else -> {
                            val site = (actions["mortgage"] as List<Int>).first()
                            act(token, "type" to "MORTGAGE", "site" to "$site")
                            continue
                        }
                    }
                    // Nobody answers, so the auctions have to end by themselves.
                    else -> { auctions++; continue }
                }
                act(token, "type" to type)
            }
            time += if (step % 3 == 0) EstatesTable.AUCTION_MS / 4 else 2000
            casino.tick()
        }
        assertEquals("RESULT", state()["phase"])
        assertTrue(auctions > 0)
        assertEquals(4, assertNotNull(state()["ranking"] as List<Int>?).size)
        casino.next(tokens[0])
        assertEquals(1, state()["round"])
    }

    @Test
    fun aBotReplacesThoseWhoLeaveThePropertyGame() {
        val (ana, bob) = listOf("Ana", "Bob").map(casino::join)
        casino.openCasino(settings)
        casino.openTable(GameType.ESTATES)
        casino.kick(id(bob))
        repeat(200) {
            if ((state(ana)["actions"]) != null && state(ana)["phase"] != "AUCTION") casino.skipTurn(mapOf("turn" to state()["turn"].toString())::get)
            time += 3000
            casino.tick()
        }
        assertTrue(state()["phase"] == "RESULT" || state()["round"] as Int > 5)
        casino.backToHall()
        assertEquals(1, (state()["players"] as List<*>).size)
    }
}
