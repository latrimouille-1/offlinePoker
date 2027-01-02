package offlinepoker

import offlinepoker.engine.Role
import offlinepoker.engine.Werewolf
import offlinepoker.engine.Werewolf.Phase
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
        assertTrue(Words.toDraw.size >= 500)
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
        assertEquals(8, (state()["seats"] as List<*>).size)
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
                    val lovers = mine["lovers"] as List<Int>
                    if (mine["phase"] != "RESULT" && !dead[seat] && !(mine["dead"] as List<Boolean>)[seat]) assertTrue(lovers.isEmpty() || seat in lovers || roles[seat] == Role.CUPID.name)
                    val phase = (mine["actions"] as List<String>?)?.first() ?: continue
                    val others = (mine["seats"] as List<*>).indices.filter { it != seat && !(mine["dead"] as List<Boolean>)[it] && !(wolf && roles[it] == Role.WOLF.name) }
                    when (phase) {
                        "CUPID" -> act(token, "type" to "JOIN", "one" to seat.toString(), "two" to others.random().toString())
                        "ROLES", "DAY" -> act(token, "type" to "READY")
                        "WITCH" -> act(token, "type" to "BREW", "heal" to (mine["healed"] == false && mine["victim"] != null).toString(), "target" to "-1")
                        else -> act(token, "type" to "CHOOSE", "target" to ((mine["targets"] as List<Int>).randomOrNull() ?: -1).toString())
                    }
                }
                pause(2500)
            }
            assertEquals("RESULT", state()["phase"])
            winners += state()["won"].toString()
            casino.next(tokens[0])
        }
        println("Werewolf, winners: ${winners.groupingBy { it }.eachCount()}")
        assertTrue(winners.toSet().size > 1)
    }

    private fun village(vararg roles: Role) = Werewolf(roles.size, roles.toList()).also { game -> roles.indices.forEach(game::ready) }

    /** Everyone alive chooses, as given by [targets], or the first one they may choose. */
    private fun Werewolf.all(vararg targets: Pair<Int, Int>) {
        val before = phase
        val given = targets.toMap()
        for (seat in alive) if (phase == before) choose(seat, given[seat] ?: targets(seat).firstOrNull() ?: -1)
    }

    @Test
    fun wolvesMustAgreeAndTheSheriffSettlesTies() {
        val game = village(Role.WOLF, Role.WOLF, Role.SEER, Role.VILLAGER, Role.VILLAGER, Role.VILLAGER, Role.VILLAGER, Role.VILLAGER)
        game.all(0 to 2, 1 to 3, 2 to 0)
        assertEquals(emptyList(), game.deaths)
        assertEquals(Role.WOLF, game.seen[0])
        assertEquals(Phase.ELECTION, game.phase)
        game.all(*(0..7).map { it to if (it == 2) 3 else 2 }.toTypedArray())
        assertEquals(2, game.sheriff)
        game.startVote()
        // Four against four, and the sheriff votes against 0.
        game.all(0 to 3, 1 to 3, 2 to 0, 3 to 0, 4 to 0, 5 to 0, 6 to 3, 7 to 3)
        assertEquals(listOf(0), game.deaths)
        // The sheriff is eaten, and chooses who comes next.
        game.all(1 to 2)
        assertEquals(Phase.SUCCESSOR to listOf(2), game.phase to game.waited)
        game.choose(2, 5)
        assertEquals(5 to Phase.DAY, game.sheriff to game.phase)
        game.startVote()
        // Tied without the vote of the sheriff: nobody dies.
        game.all(1 to 3, 3 to 1, 4 to 1, 5 to 4, 6 to 3, 7 to 5)
        assertEquals(emptyList(), game.deaths)
    }

    @Test
    fun loversDieAndWinTogether() {
        val roles = arrayOf(Role.WOLF, Role.CUPID, Role.HUNTER, Role.VILLAGER, Role.VILLAGER)
        val game = village(*roles)
        assertEquals(listOf(1), game.waited)
        game.join(1, 0, 3)
        assertTrue(3 !in game.targets(0))
        game.all(0 to 2)
        // The hunter shoots a lover, and the other one dies of grief: nobody is left to be a wolf.
        assertEquals(Phase.HUNTER, game.phase)
        game.choose(2, 3)
        assertEquals(listOf(2, 3, 0), game.deaths)
        assertEquals(Werewolf.Winner.VILLAGE, game.winner)

        val other = village(Role.WOLF, Role.CUPID, Role.VILLAGER, Role.VILLAGER)
        other.join(1, 0, 3)
        other.all(0 to 1)
        other.all(0 to 3, 2 to 3, 3 to 0)
        other.startVote()
        other.all(0 to 2, 3 to 2, 2 to 0)
        assertEquals(Werewolf.Winner.LOVERS, other.winner)
    }

    @Test
    fun theWitchMayUseBothPotionsAndSaveHerself() {
        val game = village(Role.WOLF, Role.WITCH, Role.VILLAGER, Role.VILLAGER, Role.VILLAGER)
        game.all(0 to 1)
        assertEquals(1, game.victim)
        game.brew(1, true, 2)
        assertEquals(listOf(2), game.deaths)
        game.all()
        game.startVote()
        // The wolves only win once everybody else is dead.
        game.all(0 to 3, 1 to 3, 3 to 0, 4 to 3)
        assertEquals(null, game.winner)
        game.all(0 to 4)
        game.choices.clear()
        assertEquals(listOf(0, 1), game.alive)
        assertEquals(null, game.winner)
    }
}
