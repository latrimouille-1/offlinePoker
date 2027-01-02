package offlinepoker.engine

/** Ways through a map of rooms, where [links] gives the rooms next to another one. */
internal object Steps {
    /** The number of steps from [from] to each room that can be reached. */
    fun distances(from: Int, links: (Int) -> Iterable<Int>): Map<Int, Int> {
        val found = linkedMapOf(from to 0)
        val queue = ArrayDeque(listOf(from))
        while (queue.isNotEmpty()) {
            val room = queue.removeFirst()
            for (next in links(room)) if (next !in found) {
                found[next] = found.getValue(room) + 1
                queue += next
            }
        }
        return found
    }

    /** The first step of a shortest way from [from] to [to], or null without a way or if it is there already. */
    fun toward(from: Int, to: Int, links: (Int) -> Iterable<Int>): Int? {
        if (from == to) return null
        val far = distances(to, links)
        return links(from).filter { it in far }.minByOrNull { far.getValue(it) }
    }
}
