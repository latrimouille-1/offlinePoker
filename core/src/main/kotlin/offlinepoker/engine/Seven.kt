package offlinepoker.engine

import java.util.Random

/** A card of the game where one turns cards over without ever getting the same number twice. */
data class SevenCard(val kind: Kind, val value: Int = 0) {
    enum class Kind {
        NUMBER,

        /** A 13 that allows another one. */
        LUCKY,

        /** A 7 that sweeps the other cards away. */
        UNLUCKY,
        PLUS, TIMES, MINUS, HALF,
        FREEZE, THREE, SECOND,
        FOUR, MORE, SWAP, STEAL, DISCARD,
    }

    val isNumber get() = kind == Kind.NUMBER || kind == Kind.LUCKY || kind == Kind.UNLUCKY
    val isModifier get() = kind == Kind.PLUS || kind == Kind.TIMES || kind == Kind.MINUS || kind == Kind.HALF

    /** Used at once instead of being kept. */
    val isAction get() = !isNumber && !isModifier
    val code
        get() = when (kind) {
            Kind.NUMBER -> "$value"
            Kind.LUCKY -> "13*"
            Kind.UNLUCKY -> "7*"
            Kind.PLUS -> "+$value"
            Kind.TIMES -> "×2"
            Kind.MINUS -> "−$value"
            Kind.HALF -> "÷2"
            else -> kind.name
        }
}

/** The classic game, or its nastier sequel if [revenge] is set. */
class Seven(val players: Int, val revenge: Boolean, val target: Int, private val random: Random) {
    enum class Status { ACTIVE, STAYED, BUSTED }

    /** Who or what an action is for: one player, one card, or two cards to swap. */
    data class Option(val seat: Int, val card: Int = -1, val otherSeat: Int = -1, val otherCard: Int = -1)

    /** The last thing that happened, for everyone to see. */
    data class Event(val seat: Int, val card: SevenCard, val effect: Effect, val option: Option? = null)
    enum class Effect { DRAWN, BUST, SAVED, SEVEN, ASIDE, USED, LOST }

    private sealed interface Task

    /** [seat] turns [left] cards over. The actions met on the way wait until the end, [aside]. */
    private class Take(val seat: Int, var left: Int, val thenStays: Boolean = false) : Task {
        val forced = left > 1
        val aside = mutableListOf<SevenCard>()
    }

    private class Stay(val seat: Int) : Task

    /** [seat] has to use [card]. */
    private class Use(val seat: Int, val card: SevenCard) : Task

    private val tasks = ArrayDeque<Task>()
    private val deck = ArrayDeque(deck(revenge).shuffled(random))
    private val discard = mutableListOf<SevenCard>()
    val hands = List(players) { mutableListOf<SevenCard>() }
    val status = Array(players) { Status.ACTIVE }
    val totals = IntArray(players)
    var starter = random.nextInt(players)
        private set
    var current = starter
        private set
    var round = 0
        private set
    var roundOver = false
        private set

    /** Who has ended the round with seven numbers, or -1. */
    var champion = -1
        private set
    var last: Event? = null
        private set

    init {
        deal()
    }

    val over get() = roundOver && totals.max() >= target && totals.count { it == totals.max() } == 1
    val cardsLeft get() = deck.size

    /** The cards still hidden, in an order that says nothing. */
    val unseen get() = deck.sortedWith(compareBy({ it.kind }, { it.value }))

    /** The card that someone has to use, once there is a choice to make. */
    val toUse get() = (tasks.firstOrNull() as? Use)?.takeIf { !roundOver }?.let { it.seat to it.card }

    /** Whether cards are being turned over, without anyone having to decide. */
    val busy get() = !roundOver && tasks.isNotEmpty() && toUse == null

    /** Who has to decide something, or -1. */
    val decider get() = if (roundOver || busy) -1 else toUse?.first ?: current

    fun points(seat: Int) = if (status[seat] == Status.BUSTED) 0 else score(hands[seat])

    fun nextRound() {
        if (!roundOver || over) illegal()
        starter = (starter + 1) % players
        deal()
    }

    private fun deal() {
        hands.forEach { discard += it; it.clear() }
        status.fill(Status.ACTIVE)
        round++
        roundOver = false
        champion = -1
        last = null
        tasks.clear()
        for (i in 0 until players) tasks += Take((starter + i) % players, 1)
        current = starter
    }

    fun hit(seat: Int) {
        if (decider != seat || toUse != null) illegal()
        tasks += Take(seat, 1)
        step()
    }

    fun stay(seat: Int) {
        if (decider != seat || toUse != null) illegal()
        status[seat] = Status.STAYED
        last = null
        pass()
    }

    /** Turns the next card over, or does the next thing that does not depend on anyone. */
    fun step() {
        val task = tasks.firstOrNull() ?: return
        when (task) {
            is Use -> illegal()
            is Stay -> {
                tasks.removeFirst()
                if (status[task.seat] == Status.ACTIVE) status[task.seat] = Status.STAYED
            }
            is Take -> take(task)
        }
        settle()
    }

    private fun take(task: Take) {
        val seat = task.seat
        val card = if (status[seat] == Status.ACTIVE) draw() else null
        if (card == null) {
            tasks.removeFirst()
            return
        }
        task.left--
        var effect = Effect.DRAWN
        if (card.isNumber) {
            hands[seat] += card
            if (card.kind == SevenCard.Kind.UNLUCKY && !hasDouble(hands[seat])) {
                discard += hands[seat] - card
                hands[seat].retainAll { it === card }
            }
            effect = check(seat, card) ?: effect
        } else if (card.kind == SevenCard.Kind.SECOND && hands[seat].none { it.kind == SevenCard.Kind.SECOND }) hands[seat] += card
        else if (card.kind == SevenCard.Kind.PLUS || card.kind == SevenCard.Kind.TIMES) hands[seat] += card
        else {
            task.aside += card
            if (task.forced && task.left > 0) effect = Effect.ASIDE
        }
        last = Event(seat, card, effect)
        if (task.left > 0 && status[seat] == Status.ACTIVE) return
        tasks.removeFirst()
        if (status[seat] != Status.ACTIVE) {
            discard += task.aside
            return
        }
        if (task.thenStays) tasks.addFirst(Stay(seat))
        for (waiting in task.aside.asReversed()) tasks.addFirst(Use(seat, waiting))
    }

    /** Looks for a double or seven numbers in a hand that has just changed with [card]. */
    private fun check(seat: Int, card: SevenCard): Effect? {
        val hand = hands[seat]
        if (hasDouble(hand)) {
            val second = hand.firstOrNull { it.kind == SevenCard.Kind.SECOND }
            if (second != null) {
                hand.remove(second)
                hand.removeAt(hand.indexOfLast { it == card })
                discard += listOf(second, card)
                return Effect.SAVED
            }
            status[seat] = Status.BUSTED
            return Effect.BUST
        }
        if (hand.count { it.isNumber } < 7) return null
        champion = seat
        return Effect.SEVEN
    }

    /** Goes on until there is something to show or to decide. */
    private fun settle() {
        if (champion >= 0) return endRound()
        while (true) {
            val (seat, card) = toUse ?: break
            if (status[seat] == Status.BUSTED || options(card, seat).isEmpty()) {
                tasks.removeFirst()
                discard += card
                last = Event(seat, card, Effect.LOST)
            } else break
        }
        if (tasks.isEmpty()) pass()
    }

    /** The turn goes to the next one who is still in the round. */
    private fun pass() {
        // After the deal, the one who starts has not played yet.
        val dealt = started != round
        started = round
        val order = (if (dealt) 0 else 1).let { first -> (first until first + players).map { ((if (dealt) starter else current) + it) % players } }
        current = order.firstOrNull { status[it] == Status.ACTIVE } ?: return endRound()
    }

    private var started = 0

    private fun endRound() {
        tasks.forEach { task ->
            if (task is Use) discard += task.card
            if (task is Take) discard += task.aside
        }
        tasks.clear()
        roundOver = true
        for (seat in 0 until players) totals[seat] += points(seat)
    }

    private fun draw(): SevenCard? {
        if (deck.isEmpty()) {
            deck += discard.shuffled(random)
            discard.clear()
        }
        return deck.removeFirstOrNull()
    }

    // ---- Actions ----

    private fun options(card: SevenCard, seat: Int): List<Option> {
        val present = (0 until players).filter { status[it] != Status.BUSTED }
        fun cards(seats: List<Int>) = seats.flatMap { other -> hands[other].indices.map { Option(other, it) } }
        return when (card.kind) {
            SevenCard.Kind.FREEZE, SevenCard.Kind.THREE, SevenCard.Kind.FOUR, SevenCard.Kind.MORE ->
                present.filter { status[it] == Status.ACTIVE }.map { Option(it) }
            SevenCard.Kind.SECOND -> present.filter { other ->
                status[other] == Status.ACTIVE && hands[other].none { it.kind == SevenCard.Kind.SECOND }
            }.map { Option(it) }
            SevenCard.Kind.MINUS, SevenCard.Kind.HALF -> present.map { Option(it) }
            SevenCard.Kind.STEAL -> cards(present - seat)
            SevenCard.Kind.DISCARD -> cards(present)
            SevenCard.Kind.SWAP -> cards(present).let { all ->
                all.flatMap { one -> all.filter { it.seat > one.seat }.map { Option(one.seat, one.card, it.seat, it.card) } }
            }
            else -> emptyList()
        }
    }

    /** What may be done with the card to use. Swaps are given with the first seat before the other one. */
    val options get() = toUse?.let { (seat, card) -> options(card, seat) }.orEmpty()

    fun use(seat: Int, option: Option) {
        val (user, card) = toUse ?: illegal()
        val sorted = if (option.otherSeat in 0 until option.seat) Option(option.otherSeat, option.otherCard, option.seat, option.card) else option
        if (user != seat || sorted !in options) illegal()
        tasks.removeFirst()
        last = Event(seat, card, Effect.USED, sorted)
        val goal = sorted.seat
        when (card.kind) {
            SevenCard.Kind.FREEZE -> status[goal] = Status.STAYED
            SevenCard.Kind.THREE -> tasks.addFirst(Take(goal, 3))
            SevenCard.Kind.FOUR -> tasks.addFirst(Take(goal, 4))
            SevenCard.Kind.MORE -> tasks.addFirst(Take(goal, 1, thenStays = true))
            SevenCard.Kind.DISCARD -> discard += hands[goal].removeAt(sorted.card)
            SevenCard.Kind.STEAL -> move(goal, sorted.card, seat)
            SevenCard.Kind.SWAP -> {
                val one = hands[goal].removeAt(sorted.card)
                val two = hands[sorted.otherSeat].removeAt(sorted.otherCard)
                hands[goal] += two
                hands[sorted.otherSeat] += one
                check(goal, two)
                check(sorted.otherSeat, one)
            }
            else -> hands[goal] += card
        }
        if (card.kind in listOf(SevenCard.Kind.FREEZE, SevenCard.Kind.THREE, SevenCard.Kind.FOUR, SevenCard.Kind.MORE, SevenCard.Kind.STEAL, SevenCard.Kind.DISCARD, SevenCard.Kind.SWAP)) discard += card
        settle()
    }

    private fun move(from: Int, index: Int, to: Int) {
        val card = hands[from].removeAt(index)
        hands[to] += card
        check(to, card)
    }

    private fun score(hand: List<SevenCard>) = score(hand, revenge)

    private fun illegal(): Nothing = throw IllegalMoveException("ILLEGAL_MOVE")

    companion object {
        /** Whether a number comes too often. */
        fun hasDouble(hand: List<SevenCard>): Boolean {
            val lucky = hand.any { it.kind == SevenCard.Kind.LUCKY }
            return hand.filter { it.isNumber }.groupingBy { it.value }.eachCount().any { (value, count) -> count > if (lucky && value == 13) 2 else 1 }
        }

        fun score(hand: List<SevenCard>, revenge: Boolean): Int {
            val numbers = hand.filter { it.isNumber }
            val seven = numbers.size >= 7
            if (revenge && !seven && numbers.any { it.value == 0 }) return 0
            var sum = numbers.sumOf { it.value }
            if (hand.any { it.kind == SevenCard.Kind.TIMES }) sum *= 2
            if (hand.any { it.kind == SevenCard.Kind.HALF }) sum /= 2
            sum += hand.filter { it.kind == SevenCard.Kind.PLUS }.sumOf { it.value } - hand.filter { it.kind == SevenCard.Kind.MINUS }.sumOf { it.value }
            return sum.coerceAtLeast(0) + if (seven) 15 else 0
        }

        fun deck(revenge: Boolean): List<SevenCard> {
            fun numbers(highest: Int) = listOf(SevenCard(SevenCard.Kind.NUMBER, 0)) +
                (1..highest).flatMap { value -> List(value) { SevenCard(SevenCard.Kind.NUMBER, value) } }
            if (!revenge) {
                return numbers(12) + (2..10 step 2).map { SevenCard(SevenCard.Kind.PLUS, it) } + SevenCard(SevenCard.Kind.TIMES) +
                    listOf(SevenCard.Kind.FREEZE, SevenCard.Kind.THREE, SevenCard.Kind.SECOND).flatMap { kind -> List(3) { SevenCard(kind) } }
            }
            // One of the 7s and one of the 13s are special.
            return numbers(13) - SevenCard(SevenCard.Kind.NUMBER, 7) - SevenCard(SevenCard.Kind.NUMBER, 13) +
                SevenCard(SevenCard.Kind.UNLUCKY, 7) + SevenCard(SevenCard.Kind.LUCKY, 13) +
                (2..10 step 2).map { SevenCard(SevenCard.Kind.MINUS, it) } + SevenCard(SevenCard.Kind.HALF) +
                listOf(SevenCard.Kind.FOUR, SevenCard.Kind.MORE, SevenCard.Kind.SWAP, SevenCard.Kind.STEAL, SevenCard.Kind.DISCARD)
                    .flatMap { kind -> List(2) { SevenCard(kind) } }
        }
    }
}

/** Plays with what everyone sees, and the cards that are still to come, but not their order. */
object SevenBot {
    fun hits(game: Seven, seat: Int, level: BotLevel, random: Random): Boolean {
        val hand = game.hands[seat]
        val now = game.points(seat)
        val unseen = game.unseen
        if (now == 0 || unseen.isEmpty()) return true
        if (level == BotLevel.EASY) return risk(hand, unseen) < 0.15 + random.nextDouble() * 0.25
        val rivals = (0 until game.players).filter { it != seat }
        if (level == BotLevel.HARD) {
            // When someone is about to win, staying behind is useless.
            val best = rivals.maxOf { game.totals[it] + if (game.status[it] == Seven.Status.STAYED) game.points(it) else 0 }
            if (best >= game.target && game.totals[seat] + now <= best) return true
        }
        return unseen.sumOf { after(hand, it, game.revenge) } / unseen.size > now
    }

    private fun after(hand: List<SevenCard>, card: SevenCard, revenge: Boolean): Double {
        val now = Seven.score(hand, revenge).toDouble()
        if (card.isAction || card.kind == SevenCard.Kind.MINUS || card.kind == SevenCard.Kind.HALF) return now
        if (Seven.hasDouble(hand + card)) return if (hand.any { it.kind == SevenCard.Kind.SECOND }) now else 0.0
        if (card.kind == SevenCard.Kind.UNLUCKY) return 7.0
        return Seven.score(hand + card, revenge).toDouble()
    }

    /** The chance to lose with the next card. */
    private fun risk(hand: List<SevenCard>, unseen: List<SevenCard>): Double {
        if (unseen.isEmpty() || hand.any { it.kind == SevenCard.Kind.SECOND }) return 0.0
        return unseen.count { it.isNumber && Seven.hasDouble(hand + it) }.toDouble() / unseen.size
    }

    fun choose(game: Seven, level: BotLevel, random: Random): Seven.Option {
        val (seat, card) = game.toUse!!
        val options = game.options
        if (level == BotLevel.EASY) return options.filter { it.seat != seat }.ifEmpty { options }.random(random)
        val rivals = options.filter { it.seat != seat }
        fun worth(other: Int) = game.totals[other] + game.points(other)
        return when (card.kind) {
            SevenCard.Kind.FREEZE, SevenCard.Kind.MINUS, SevenCard.Kind.HALF -> rivals.maxByOrNull { worth(it.seat) } ?: options[0]
            SevenCard.Kind.SECOND -> options.minBy { worth(it.seat) }
            SevenCard.Kind.THREE, SevenCard.Kind.FOUR, SevenCard.Kind.MORE -> {
                val unseen = game.unseen
                val harmed = rivals.maxByOrNull { risk(game.hands[it.seat], unseen) * (10 + worth(it.seat)) }
                when {
                    harmed == null -> options[0]
                    risk(game.hands[harmed.seat], unseen) >= 0.15 -> harmed
                    // A few cards are welcome when nothing can go wrong.
                    card.kind != SevenCard.Kind.MORE && risk(game.hands[seat], unseen) < 0.05 -> options.firstOrNull { it.seat == seat } ?: harmed
                    else -> harmed
                }
            }
            else -> options.maxBy { value(game, seat, after(game, seat, card, it)) }
        }
    }

    /** The hands once a card is stolen, swapped or discarded. */
    private fun after(game: Seven, seat: Int, card: SevenCard, option: Seven.Option): List<List<SevenCard>> {
        val hands = game.hands.map { it.toMutableList() }
        val moved = hands[option.seat].removeAt(option.card)
        if (card.kind == SevenCard.Kind.STEAL) hands[seat] += moved
        if (card.kind == SevenCard.Kind.SWAP) {
            hands[option.seat] += hands[option.otherSeat].removeAt(option.otherCard)
            hands[option.otherSeat] += moved
        }
        return hands
    }

    private fun value(game: Seven, seat: Int, hands: List<List<SevenCard>>): Double {
        fun points(other: Int) = if (game.status[other] == Seven.Status.BUSTED || Seven.hasDouble(hands[other])) 0 else Seven.score(hands[other], game.revenge)
        val rivals = hands.indices.filter { it != seat }
        return points(seat) - rivals.maxOf { game.totals[it] + points(it) } / 2.0 - rivals.sumOf { points(it) } / 4.0
    }
}
