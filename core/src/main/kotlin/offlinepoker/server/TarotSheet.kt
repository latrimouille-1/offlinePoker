package offlinepoker.server

import offlinepoker.engine.Tarot
import offlinepoker.engine.TarotDeal

/**
 * The points of everyone who has played tarot, and the story of each deal. Points have nothing to do with
 * chips, may be negative, and always add up to zero: those who leave the casino stay on the sheet, and
 * find their points again if they come back under the same name.
 */
class TarotSheet {
    class Line(val name: String, val botNumber: Int?, var points: Int = 0)

    private val lines = linkedMapOf<Pair<String, Int?>, Line>()
    private val deals = mutableListOf<Map<String, Any?>>()
    val isBlank get() = lines.isEmpty()

    fun points(member: Member) = lines[key(member)]?.points ?: 0

    /** Writes down a finished deal, played by [players] in the order of its seats. */
    fun add(deal: TarotDeal, players: List<Member>) {
        val result = deal.result!!
        for (member in players) lines.getOrPut(key(member)) { Line(member.name, member.botNumber) }
        val all = lines.keys.toList()
        // Players are written as their position on the sheet, which never changes.
        val positions = players.map { all.indexOf(key(it)) }
        players.forEachIndexed { seat, member -> lines.getValue(key(member)).points += deal.points(seat) }
        deals += mapOf(
            "players" to positions,
            "points" to players.indices.map(deal::points),
            "taker" to positions[deal.taker],
            "partner" to positions.getOrNull(deal.partner),
            "bid" to deal.bid,
            "made" to result.made,
            "halfPoints" to result.halfPoints,
            "target" to Tarot.target(result.oudlers),
            "score" to result.score,
            "petit" to result.petit,
            "slam" to result.slam,
            "handfuls" to players.indices.filter { deal.handfuls[it] != null }.map { positions[it] },
            "miseres" to players.indices.filter { deal.miseres[it].isNotEmpty() }.map { positions[it] },
        )
    }

    /** The lines of those who are not among [members]. */
    fun others(members: List<Member>): List<Line> {
        val present = members.map(::key).toSet()
        return lines.filterKeys { it !in present }.values.toList()
    }

    /** Everything needed to draw the statistics. */
    fun describe() = mapOf(
        "players" to lines.values.map { mapOf("name" to it.name, "bot" to it.botNumber, "points" to it.points) },
        "deals" to deals.toList(),
    )

    fun clear() {
        lines.clear()
        deals.clear()
    }

    private fun key(member: Member) = member.name.lowercase() to member.botNumber
}
