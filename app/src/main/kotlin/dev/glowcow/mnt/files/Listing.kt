package dev.glowcow.mnt.files

enum class SortBy { NAME, DATE, SIZE, TYPE }

/** The order of a folder's rows: folders first, then by the chosen column, names breaking a tie. The bin is never among them. */
object Listing {
    fun arrange(nodes: List<Node>, by: SortBy, descending: Boolean, hidden: Boolean): List<Node> {
        val column: Comparator<Node> = when (by) {
            SortBy.NAME -> NAMES
            SortBy.DATE -> compareBy { it.modified }
            SortBy.SIZE -> compareBy { it.size }
            SortBy.TYPE -> compareBy { Paths.extension(it.name) }
        }
        val ordered = if (descending) column.reversed() else column
        return nodes.filter { (hidden || !it.hidden) && it.name != Trash.FOLDER }.sortedWith(compareByDescending<Node> { it.directory }.then(ordered).then(NAMES))
    }

    /** Names as a person reads them: case aside, and `file2` before `file10`. */
    val NAMES: Comparator<Node> = Comparator { left, right -> natural(left.name, right.name) }

    internal fun natural(left: String, right: String): Int {
        var i = 0
        var j = 0
        while (i < left.length && j < right.length) {
            if (left[i].isDigit() && right[j].isDigit()) {
                val leftDigits = left.digits(i)
                val rightDigits = right.digits(j)
                val byValue = leftDigits.trimStart('0').let { leftValue -> rightDigits.trimStart('0').let { rightValue -> compareValuesBy(leftValue, rightValue, { it.length }, { it }) } }
                if (byValue != 0) return byValue
                i += leftDigits.length
                j += rightDigits.length
            } else {
                val byLetter = left[i].lowercaseChar().compareTo(right[j].lowercaseChar())
                if (byLetter != 0) return byLetter
                i++
                j++
            }
        }
        return (left.length - i).compareTo(right.length - j).takeIf { it != 0 } ?: left.compareTo(right)
    }

    private fun String.digits(from: Int): String = substring(from).takeWhile { it.isDigit() }
}
