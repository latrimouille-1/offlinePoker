package offlinepoker.server

/** Minimal JSON writer for the maps, lists, strings, numbers and booleans sent to the browsers. */
object Json {
    fun write(value: Any?): String = buildString { appendValue(value) }

    private fun StringBuilder.appendValue(value: Any?) {
        when (value) {
            null -> append("null")
            is Boolean, is Int, is Long -> append(value.toString())
            is Map<*, *> -> appendAll(value.entries, '{', '}') { (key, item) ->
                appendString(key.toString())
                append(':')
                appendValue(item)
            }
            is Collection<*> -> appendAll(value, '[', ']') { appendValue(it) }
            is String, is Enum<*> -> appendString(value.toString())
            else -> throw IllegalArgumentException("Unsupported JSON type: ${value::class}")
        }
    }

    private fun <T> StringBuilder.appendAll(items: Collection<T>, open: Char, close: Char, write: (T) -> Unit) {
        append(open)
        items.forEachIndexed { i, item ->
            if (i > 0) append(',')
            write(item)
        }
        append(close)
    }

    private fun StringBuilder.appendString(text: String) {
        append('"')
        for (c in text) {
            when {
                c == '"' || c == '\\' -> append('\\').append(c)
                c < ' ' -> append("\\u%04x".format(c.code))
                else -> append(c)
            }
        }
        append('"')
    }
}
