package kiwi.ashley.nicole.beatstudio.core

/** One line of reflowed text: a whole paragraph or list item, to be soft-wrapped by the UI. */
data class ReflowedLine(val text: String, val level: Int, val centred: Boolean)

/** Lines of reflowed text that were not separated by a blank line in the source. */
typealias ReflowedBlock = List<ReflowedLine>

private val listMarker = Regex("""^(?:[-*•]|\(?[0-9]{1,3}[.)]|\(?[a-zA-Z][.)]|\([ivxIVX]+\)|\d+(?:\.\d+)+\.?)\s""")
private val ruleLine = Regex("""^[=\-_*]{3,}$""")
private val spaces = Regex(" {2,}")

/** A single line indented by this many spaces or more was centred by hand. */
private const val CENTRED_INDENT = 10

/** A line shorter than this share of the text's wrap width ends where it is (a heading, an address line). */
private const val SHORT_LINE = 0.6

/**
 * Joins hard-wrapped plain text (licence files and the like) back into paragraphs. Blank lines
 * separate blocks. Within a block, a line ends where the source line is short or the next line
 * starts a more indented list item. Indentation becomes a level (about three spaces each), and
 * hand-centred single lines stay centred. Rule lines (`=====`) are dropped.
 */
fun reflowText(text: String): List<ReflowedBlock> {
    val source = text.replace("\r\n", "\n").replace('\t', ' ').lines().map { it.trimEnd() }
    val lengths = source.filter { it.isNotEmpty() }.map { it.length }.sorted()
    val width = if (lengths.isEmpty()) 0 else lengths[(lengths.size * 9 / 10).coerceAtMost(lengths.size - 1)]

    val blocks = mutableListOf<ReflowedBlock>()
    var block = mutableListOf<ReflowedLine>()
    var current: StringBuilder? = null
    var currentIndent = 0
    var joined = false
    var prev: String? = null

    fun endLine() {
        val c = current ?: return
        val centred = currentIndent >= CENTRED_INDENT && !joined
        block.add(ReflowedLine(c.toString().replace(spaces, " "), if (centred) 0 else currentIndent / 3, centred))
        current = null
    }

    fun endBlock() {
        endLine()
        if (block.isNotEmpty()) blocks += block
        block = mutableListOf()
        prev = null
    }

    for (line in source) {
        val body = line.trimStart()
        if (body.isEmpty()) { endBlock(); continue }
        if (ruleLine.matches(body)) { endLine(); prev = null; continue }
        val indent = line.length - body.length
        val p = prev
        val join = current != null && p != null &&
            p.trim().length >= width * SHORT_LINE &&
            !(indent > p.length - p.trimStart().length && listMarker.containsMatchIn(body))
        if (join) {
            current!!.append(' ').append(body)
            joined = true
        } else {
            endLine()
            current = StringBuilder(body)
            currentIndent = indent
            joined = false
        }
        prev = line
    }
    endBlock()
    return blocks
}
