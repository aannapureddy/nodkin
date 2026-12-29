package app.nodkin.core.huckleberry

/** Reads comma-separated text, including quoted commas, quotes and line breaks. */
object Csv {
    fun rows(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = if (text.startsWith(BYTE_ORDER_MARK)) 1 else 0

        fun endCell() {
            row += cell.toString()
            cell.clear()
        }

        fun endRow() {
            endCell()
            // A blank line is not a row.
            if (row.size > 1 || row[0].isNotEmpty()) rows += row
            row = mutableListOf()
        }

        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> {
                    cell.append('"')
                    i++
                }
                c == '"' && (quoted || cell.isEmpty()) -> quoted = !quoted
                quoted -> cell.append(c)
                c == ',' -> endCell()
                c == '\r' && text.getOrNull(i + 1) == '\n' -> Unit
                c == '\n' || c == '\r' -> endRow()
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) endRow()
        return rows
    }

    private const val BYTE_ORDER_MARK = '\uFEFF'
}
