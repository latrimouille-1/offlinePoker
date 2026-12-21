package offlinepoker

import offlinepoker.engine.ActionType
import offlinepoker.server.GameException
import offlinepoker.server.GameRoom
import offlinepoker.server.Json
import offlinepoker.server.Settings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@Suppress("UNCHECKED_CAST")
class GameRoomTest {
    private var time = 1_000_000L
    private val room = GameRoom("key", now = { time })

    private fun state(token: String?) = room.awaitState(token, null, 0, 0)
    private fun players(token: String?) = state(token)["players"] as List<Map<String, Any?>>
    private fun me(token: String) = players(token).first { it["id"] == state(token)["you"] }
    private fun turn() = state(null)["turn"] as Long
    private fun error(block: () -> Unit) = assertFailsWith<GameException> { block() }.code

    private fun actorToken(tokens: List<String>) = tokens.first { state(it)["actions"] != null }

    @Test
    fun opponentsCardsAreNeverSent() {
        val tokens = listOf("Ana", "Bob", "Chloé").map(room::join)
        room.startGame(Settings())
        for (token in tokens) {
            val (own, others) = players(token).partition { it["id"] == state(token)["you"] }
            assertNotNull(own.single()["cards"])
            others.forEach {
                assertNull(it["cards"])
                assertNull(it["value"])
            }
        }
        players(null).forEach { assertNull(it["cards"]) }
    }

    @Test
    fun repeatedTapIsNotPlayedTwice() {
        val tokens = listOf("Ana", "Bob").map(room::join)
        room.startGame(Settings())
        val turn = turn()
        room.act(actorToken(tokens), ActionType.CALL, 0, turn)
        assertEquals("NOT_YOUR_TURN", error { room.act(actorToken(tokens), ActionType.CHECK, 0, turn) })
    }

    @Test
    fun disconnectedPlayerGetsTheirSeatBackByName() {
        val first = room.join("Ana")
        assertEquals("NAME_TAKEN", error { room.join("ana") })
        time += GameRoom.DISCONNECTED_AFTER_MS
        val second = room.join("ana")
        assertNotEquals(first, second)
        assertNull(state(first)["you"])
        assertEquals(1, players(second).size)
    }

    @Test
    fun kickingThePlayerToActEndsAHeadsUpHand() {
        val tokens = listOf("Ana", "Bob").map(room::join)
        room.startGame(Settings())
        room.kick(state(null)["actor"] as String)
        assertEquals("HAND_OVER", state(null)["phase"].toString())
        assertEquals(1010, players(null).single()["stack"])
        assertEquals("NOT_ENOUGH_PLAYERS", error { room.nextHand(tokens.first { state(it)["you"] != null }) })
    }

    @Test
    fun fullGameWithoutRebuysEndsWithOneWinner() {
        val tokens = listOf("Ana", "Bob", "Chloé").map(room::join)
        room.startGame(Settings(startingStack = 100, rebuysAllowed = false))
        var steps = 0
        while (state(null)["phase"].toString() != "GAME_OVER") {
            check(steps++ < 10_000)
            when {
                state(null)["phase"].toString() == "HAND_OVER" -> room.nextHand(tokens[0])
                state(null)["runout"] == true -> {
                    time += GameRoom.RUNOUT_DELAY_MS
                    room.tick()
                }
                else -> {
                    val token = actorToken(tokens)
                    val legal = state(token)["actions"] as Map<String, Any?>
                    if (legal["canRaise"] == true) {
                        room.act(token, ActionType.RAISE, legal["maxRaiseTo"] as Int, turn())
                    } else {
                        room.act(token, if (legal["canCheck"] == true) ActionType.CHECK else ActionType.CALL, 0, turn())
                    }
                }
            }
        }
        assertEquals(listOf(0, 0, 300), players(null).map { it["stack"] as Int }.sorted())
    }

    @Test
    fun bustedPlayerCanRebuy() {
        val tokens = listOf("Ana", "Bob").map(room::join)
        room.startGame(Settings(startingStack = 100))
        while (tokens.none { me(it)["stack"] == 0 && state(it)["phase"].toString() == "HAND_OVER" }) {
            when {
                state(null)["phase"].toString() == "HAND_OVER" -> room.nextHand(tokens[0])
                state(null)["runout"] == true -> { time += 5000; room.tick() }
                else -> {
                    val token = actorToken(tokens)
                    val legal = state(token)["actions"] as Map<String, Any?>
                    if (legal["canRaise"] == true) room.act(token, ActionType.RAISE, legal["maxRaiseTo"] as Int, turn())
                    else room.act(token, ActionType.CALL, 0, turn())
                }
            }
        }
        val loser = tokens.first { me(it)["stack"] == 0 }
        assertEquals("WRONG_PHASE", error { room.rebuy(tokens.first { it != loser }) })
        room.rebuy(loser)
        assertEquals(100, me(loser)["stack"])
        room.nextHand(loser)
    }

    @Test
    fun jsonIsEscaped() = assertEquals("""{"a":["\"\\\u000a",1,true,null]}""", Json.write(mapOf("a" to listOf("\"\\\n", 1, true, null))))
}
