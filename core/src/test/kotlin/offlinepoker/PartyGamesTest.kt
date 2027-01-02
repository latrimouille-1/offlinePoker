package offlinepoker

import offlinepoker.engine.Role
import offlinepoker.engine.Word
import offlinepoker.engine.Words
import offlinepoker.server.Casino
import offlinepoker.server.DrawingTable
import offlinepoker.server.GameException
import offlinepoker.server.GameType
import offlinepoker.server.Settings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@Suppress("UNCHECKED_CAST")
class PartyGamesTest {
    private var time = 1_000_000L
    private val casino = Casino("key", { time })

    private fun state(token: String? = null) = casino.awaitState(token, null, 0, 0)
    private fun act(token: String, vararg params: Pair<String, String>) =
        casino.act(token, (mapOf(*params) + ("turn" to state()["turn"].toString()))::get)
    private fun input(token: String, vararg params: Pair<String, String>) =
        casino.input(token, (mapOf(*params) + ("table" to state()["table"].toString()))::get)
    private fun refusal(move: () -> Unit) = assertFailsWith<GameException> { move() }.code
    private fun pause(ms: Long) {
        time += ms
        casino.tick()
    }

    /** People who keep their phone on. */
    private fun seats(tokens: List<String>) = (state()["seats"] as List<String>).map { id -> tokens.first { state(it)["you"] == id } }

    @Test
    fun wordsAreRecognized() {
        assertTrue(Words.toDraw.size > 180)
        assertEquals(Words.toDraw.size, Words.toDraw.map { it.fr }.toSet().size)
        val squirrel = Words.toDraw.first { it.en == "squirrel" }
        assertEquals(listOf(Word.Guess.RIGHT, Word.Guess.RIGHT, Word.Guess.CLOSE, Word.Guess.WRONG),
            listOf("un Ecureuil ", "Squirrel", "écureuille".dropLast(1), "chat").map(squirrel::check))
    }

    @Test
    fun oneDrawsAndTheOthersGuess() {
        val tokens = listOf("Ana", "Bob", "Cleo").map(casino::join)
        casino.openCasino(Settings())
        casino.openTable(GameType.DRAWING, mapOf("turnsEach" to "1")::get)
        val order = seats(tokens)
        val (drawer, second, third) = order
        assertNull(state(second)["choices"])
        act(drawer, "type" to "CHOOSE", "word" to "1")
        val word = (state(drawer)["word"] as Map<String, String>).getValue("fr")
        assertNull(state(second)["word"])
        assertTrue((state(second)["hint"] as Map<String, String>).getValue("fr").none { it.isLetterOrDigit() })
        assertEquals("WRONG_PHASE", refusal { act(drawer, "type" to "GUESS", "text" to word) })

        val before = casino.awaitFrame(second, 0, 0)["frame"] as Long
        input(drawer, "type" to "STROKE", "points" to "1,0,2,10,10,20,20")
        input(drawer, "type" to "STROKE", "points" to "2,0,2,30,30,40,40")
        assertEquals("WRONG_PHASE", refusal { input(second, "type" to "STROKE", "points" to "1,0,2,10,10") })
        assertEquals("ILLEGAL_MOVE", refusal { input(drawer, "type" to "STROKE", "points" to "1,<b>") })
        assertEquals(2, (casino.awaitFrame(second, before, 0)["strokes"] as List<*>).size)
        assertEquals(1, (casino.awaitFrame(second, before + 1, 0)["strokes"] as List<*>).size)
        input(drawer, "type" to "UNDO")
        assertEquals(true to 1, casino.awaitFrame(second, before + 2, 0).let { it["fresh"] to (it["strokes"] as List<*>).size })

        act(second, "type" to "GUESS", "text" to "zzz")
        act(second, "type" to "GUESS", "text" to word)
        assertEquals("DRAWING", state()["phase"].toString())
        act(third, "type" to "GUESS", "text" to word.uppercase())
        assertEquals("REVEAL", state()["phase"].toString())
        assertEquals(listOf(100, 100, 100), state()["scores"])
        pause(DrawingTable.REVEAL_MS)
        assertEquals(1, state()["drawer"])
        repeat(3) {
            pause(DrawingTable.CHOICE_MS)
            pause(DrawingTable.DRAWING_MS)
            pause(DrawingTable.REVEAL_MS)
        }
        assertEquals("RESULT", state()["phase"].toString())
    }

    @Test
    fun petitBacIsJudgedByEveryone() {
        val tokens = listOf("Ana", "Bob", "Cleo").map(casino::join)
        casino.openCasino(Settings())
        casino.openTable(GameType.CATEGORIES, mapOf("letters" to "1")::get)
        val (one, two, three) = seats(tokens)
        val letter = state()["letter"].toString()
        input(two, "a0" to "${letter.lowercase()}ro", "a1" to "${letter}bb", "a2" to "9")
        input(three, "a0" to "${letter}RO")
        assertNull(state(one)["answers"])
        assertEquals("ILLEGAL_MOVE", refusal { act(one, "type" to "STOP", "a0" to "x") })
        act(one, *(listOf("type" to "STOP") + (0..5).map { "a$it" to "$letter$it" }).toTypedArray())
        pause(9_500)
        assertEquals("REVIEW", state()["phase"].toString())
        assertEquals(listOf(12, 3, 1), state()["scores"])
        // One refusal among two judges is not enough.
        act(two, "type" to "REFUSE", "author" to "0", "category" to "5")
        assertEquals(12, (state()["scores"] as List<Int>)[0])
        act(three, "type" to "REFUSE", "author" to "0", "category" to "5")
        assertEquals(10, (state()["scores"] as List<Int>)[0])
        assertEquals("ILLEGAL_MOVE", refusal { act(one, "type" to "REFUSE", "author" to "0", "category" to "1") })
        tokens.forEach { act(it, "type" to "READY") }
        assertEquals("RESULT", state()["phase"].toString())
        assertEquals(listOf(10, 3, 1), state()["scores"])
    }

    @Test
    fun peopleAreNeededForPartyGames() {
        casino.join("Ana")
        casino.addBots(3)
        casino.openCasino(Settings())
        assertEquals("NOT_ENOUGH_PEOPLE", refusal { casino.openTable(GameType.DRAWING) })
        assertEquals("HALL", state()["phase"].toString())
    }

    @Test
    fun werewolfGamesEndAndKeepTheirSecrets() {
        val tokens = listOf("Ana", "Bob", "Cleo").map(casino::join)
        casino.addBots(4)
        casino.openCasino(Settings())
        casino.openTable(GameType.WEREWOLF)
        val winners = mutableListOf<Any?>()
        repeat(40) {
            for (step in 0 until 3000) {
                val current = state()
                if (current["phase"] == "RESULT") break
                // Outsiders only know the roles of the dead.
                val dead = current["dead"] as List<Boolean>
                (current["roles"] as List<String?>).forEachIndexed { i, role -> assertEquals(dead[i], role != null) }
                for (token in tokens) {
                    val mine = state(token)
                    val seat = mine["seat"] as Int
                    val roles = mine["roles"] as List<String?>
                    val wolf = roles[seat] == Role.WOLF.name
                    if (mine["phase"] != "RESULT" && !dead[seat] && !(mine["dead"] as List<Boolean>)[seat]) roles.forEachIndexed { i, role ->
                        if (role != null) assertTrue(i == seat || (mine["dead"] as List<Boolean>)[i] || (wolf && role == Role.WOLF.name))
                    }
                    if (roles[seat] != Role.WITCH.name) assertNull(mine["victim"])
                    val phase = (mine["actions"] as List<String>?)?.first() ?: continue
                    val others = (mine["seats"] as List<*>).indices.filter { it != seat && !(mine["dead"] as List<Boolean>)[it] && !(wolf && roles[it] == Role.WOLF.name) }
                    when (phase) {
                        "ROLES", "DAY" -> act(token, "type" to "READY")
                        "WITCH" -> act(token, "type" to "BREW", "heal" to (mine["healed"] == false).toString(), "target" to "-1")
                        else -> act(token, "type" to "CHOOSE", "target" to others.random().toString())
                    }
                }
                pause(2500)
            }
            assertEquals("RESULT", state()["phase"])
            winners += state()["wolvesWin"]
            casino.next(tokens[0])
        }
        println("Werewolf, the wolves win ${winners.count { it == true }} of 40 random games")
        assertNotEquals(1, winners.toSet().size)
    }
}
