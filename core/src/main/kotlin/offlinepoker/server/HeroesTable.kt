package offlinepoker.server

import offlinepoker.engine.HeroBot
import offlinepoker.engine.Heroes

class HeroesTable(casino: TableContext) : SeatedTable(casino, 2, 6) {
    private lateinit var game: Heroes

    /** When a card or a roll stops waiting for answers. */
    private var deadline = 0L

    init {
        start()
    }

    override val over get() = game.over
    override val outcome get() = if (over) Outcome(seated, setOf(game.winner)) else null

    override fun begin() {
        game = Heroes(seats.size, casino.random)
        moved()
    }

    private val waiting get() = game.phase == Heroes.Phase.CHALLENGE || game.phase == Heroes.Phase.MODIFY

    /** Leaves the same time to everyone at least, so that a quick end tells nothing about the hands. */
    private fun publish() {
        moved()
        if (waiting) {
            if (watched) continuesAt = casino.now() + 1_500
            deadline = casino.now() + ANSWER_TIME
        }
    }

    override fun act(member: Member, params: Params) {
        val seat = seatOf(member)
        if (over || seat < 0) throw GameException("WRONG_PHASE")
        fun number(name: String) = params(name)?.toIntOrNull() ?: -1
        val type = params("type")
        when {
            type == "PASS" -> {
                legally { game.pass(seat) }
                // The others can still answer with what they see.
                return casino.changed()
            }
            type == "CHALLENGE" -> legally { game.challenge(seat) }
            type == "MODIFY" -> legally { game.modify(seat, number("value"), params("plus") == "true") }
            seat != game.current -> throw GameException("NOT_YOUR_TURN")
            else -> legally {
                when (type) {
                    "DRAW" -> game.drawCard()
                    "RENEW" -> game.renew()
                    "PLAY" -> game.play(number("card"), number("target"), number("fellow"))
                    "USE" -> game.use(number("hero"), number("target"), number("fellow"))
                    "ATTACK" -> game.attack(number("monster"))
                    "END" -> game.endTurn()
                    else -> illegal()
                }
            }
        }
        publish()
    }

    override fun skipTurn() {
        if (over) throw GameException("WRONG_PHASE")
        if (waiting) closeAnswers() else game.endTurn()
        publish()
    }

    private fun closeAnswers() {
        game.answers.toList().forEach(game::pass)
        game.proceed()
    }

    override fun tick(): Thought? {
        if (over || casino.now() < continuesAt) return null
        val level = casino.settings.botLevel
        if (waiting) {
            val before = game.events.size
            while (waiting && game.events.size == before) {
                val bot = game.answers.firstOrNull(::playsAlone) ?: break
                HeroBot.answer(game, bot, level, casino.random)
            }
            if (waiting && game.events.size == before) {
                if (game.answers.isNotEmpty() && casino.now() < deadline) return null
                closeAnswers()
            }
        } else if (playsAlone(game.current)) HeroBot.act(game, level, casino.random)
        else return null
        publish()
        return null
    }

    override fun describe(viewer: Member?): Map<String, Any?> {
        val seat = seatOf(viewer)
        val active = !over && seat == game.current && game.phase == Heroes.Phase.PLAY
        return mapOf(
            "phase" to if (over) "RESULT" else game.phase.name,
            "seats" to seats,
            "actor" to if (over || waiting) null else seats[game.current],
            "current" to game.current,
            "actionsLeft" to game.actions,
            "trophiesToWin" to Heroes.TROPHIES,
            "inspiration" to game.inspiration,
            "companies" to game.seats.map { one ->
                mapOf(
                    "leader" to one.leader,
                    "cards" to one.hand.size,
                    "trophies" to one.trophies,
                    "guilds" to one.guilds,
                    "complete" to one.complete,
                    "heroes" to one.company.map { mapOf("hero" to it.hero, "item" to it.item?.code, "used" to it.used, "fresh" to it.fresh, "guild" to it.guild) },
                )
            },
            "monsters" to game.monsters.map { listOf(it, it.heroes, it.slay, it.fail, it.penalty, it.reward) },
            "played" to game.played?.let { mapOf("seat" to it.seat, "card" to it.card.code, "target" to it.target, "index" to it.index) },
            "rolled" to game.rolled?.let {
                mapOf(
                    "seat" to it.seat, "hero" to it.fellow, "monster" to it.monster, "target" to it.target, "index" to it.index,
                    "dice" to it.dice, "bonus" to it.bonus, "modifiers" to it.modifiers, "total" to it.total, "need" to it.need,
                )
            },
            "news" to game.events.takeLast(4).map {
                mapOf(
                    "kind" to it.kind, "seat" to it.seat, "card" to it.card, "other" to it.other, "dice" to it.dice, "otherDice" to it.otherDice,
                    "total" to it.total, "need" to it.need, "success" to it.success, "value" to it.value,
                )
            },
            "winner" to if (over) seats[game.winner] else null,
            "salvage" to game.discard.any { it.kind == Heroes.Kind.HERO },
            "hand" to if (seat >= 0) game.seats[seat].hand.map { it.code } else emptyList(),
            // Nobody else learns that this player could answer.
            "answer" to (seat in game.answers),
            "actions" to if (active) emptyMap<String, Any>() else null,
            "catalog" to CATALOG,
        )
    }

    private companion object {
        const val ANSWER_TIME = 15_000L
        val CATALOG = Heroes.Hero.entries.associate { it.name to mapOf("guild" to it.guild, "roll" to it.roll, "gift" to it.gift, "aimed" to it.gift.aimed, "atHero" to it.gift.atHero) }
    }
}
