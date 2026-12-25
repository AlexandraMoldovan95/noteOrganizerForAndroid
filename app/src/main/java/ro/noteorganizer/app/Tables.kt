package ro.noteorganizer.app

/*
 * Turning a run of pipe-delimited lines into something a screen can draw,
 * with no Compose, so the rules are tested on the computer -- the
 * separation the desktop keeps between `core/` and its interface.
 *
 * Measured on a real notebook (59 tables in 77 notes): checkbox cells 143
 * times, merge-left 102, `<br>` in a cell 34, separator rows 14, and
 * merge-UP and hidden columns not once. Merge-left is a main case; the
 * two unused features are handled well enough to lose nothing.
 */

/** Column alignment, as the separator's colons spell it. */
enum class CellAlign { LEFT, CENTER, RIGHT }

/**
 * A "|" in a cell would divide it: kept as this bar, which divides nothing
 * and, a symbol, is passed by as "|" is. It was "/" until 2026-12-22 (the
 * owner's choice); the desktop's `PIPE_IN_CELL` is the same.
 */
const val PIPE_IN_CELL = "\u2502"

/** [text] as a cell can hold it, each "|" kept as [PIPE_IN_CELL]: every road a cell's words come by asks it. */
fun cellWords(text: String): String = text.replace("|", PIPE_IN_CELL)

/**
 * A column's mechanics, as its separator cell spells them: the colons'
 * alignment, the hidden marker, and a [width] -- the cell's dashes and
 * colons counted, when there are more than three. Three or fewer is
 * markdown's way of writing any separator at all, not a size anyone set.
 */
data class TableColumn(val align: CellAlign?, val hidden: Boolean, val width: Int? = null)

/**
 * One drawn cell. [lines] is the text split on the `<br>` marker, which is
 * the line break a table cell draws. [checked] is non-null only when the
 * whole cell is a checkbox, which is a control rather than a word.
 * [align] is what the cell's own padding says, as `cell_alignments` reads it.
 */
data class TableCell(
    val lines: List<String>,
    val checked: Boolean? = null,
    val colSpan: Int = 1,
    val align: CellAlign = CellAlign.LEFT,
)

/**
 * A parsed table. A `null` in [rows] is a position swallowed by a merge —
 * nothing is drawn there, because its content belongs to the anchor.
 */
data class TableBlock(
    val rows: List<List<TableCell?>>,
    val columns: List<TableColumn>,
    /** The widest content in each column, counted in characters. */
    val charWidths: List<Int>,
    /**
     * How many rows are drawn as the header: the first, always, as the
     * desktop's `_build_table_grid` draws it and the export writes it. Read
     * as the rows before a separator, a new table -- which has none -- had
     * no header until a column's width was set, and then suddenly one.
     */
    val headerRows: Int,
    /**
     * Which FILE line the separator was, or -1. The drawn grid skips it,
     * so a row number taken off the screen is one short of the file's from
     * that point on -- which silently edits the row above the one tapped.
     */
    val separatorAt: Int = -1,
    /** Every cell a merge swallowed, and the cell it was merged into: drawn rows and columns. */
    val swallowedBy: Map<CellAt, CellAt> = emptyMap(),
) {
    /** Each row's lines as drawn, worked out once ([lineCountsOf]). */
    val lineCounts: List<Int> by lazy { lineCountsOf(this) }

    /** The line in the file that a drawn row came from. */
    fun fileRow(displayedRow: Int): Int =
        if (separatorAt >= 0 && displayedRow >= separatorAt) displayedRow + 1
        else displayedRow

    /**
     * A column's width as drawn, in characters. A width set by hand is the
     * width exactly, as the desktop draws it. Otherwise the column takes
     * what it holds, but never fewer than `MIN_COLUMN` -- the desktop's
     * floor, which the phone once skipped, so a new table's empty cells
     * were slivers a finger could not find -- and never more than
     * [MAX_COLUMN_CHARS], past which its words wrap.
     */
    fun drawnChars(column: Int): Int =
        columns.getOrNull(column)?.width ?: charWidths.getOrElse(column) { 0 }.coerceIn(MIN_COLUMN, MAX_COLUMN_CHARS)

    /**
     * More's "wider": four characters more than drawn, and never fewer than
     * all the column holds. A column past the cap is drawn at the cap and
     * wraps; four more than that wrote a width under its own words, which
     * the desktop, drawing it whole until then, began to cut short.
     */
    fun widerChars(column: Int, now: Int = drawnChars(column)): Int {
        return if (columns.getOrNull(column)?.width != null) now + 4
               else maxOf(now + 4, charWidths.getOrElse(column) { 0 })
    }
}

/**
 * Each cell merged across columns as (first column, last column, the
 * characters its widest line needs), less [gap] for each line between two
 * of its shown columns: room it has already.
 */
fun TableBlock.spanNeeds(gap: Int): List<Triple<Int, Int, Int>> = rows.flatMap { row ->
    row.indices.mapNotNull { c ->
        val cell = row[c]
        if (cell == null || cell.colSpan < 2) return@mapNotNull null
        val last = c + cell.colSpan - 1
        val shown = (c..last).count { columns.getOrNull(it)?.hidden != true }
        val longest = if (cell.checked != null) 1 else cell.lines.maxOfOrNull { displayChars(it) } ?: 0
        Triple(c, last, longest - gap * maxOf(0, shown - 1))
    }
}

/**
 * The grid's monospace characters [text] is drawn over: an emoji, or a
 * letter East Asian scripts draw full width, two; a mark joined to the
 * letter before it, none. Counted as code points, a cell of them drew past
 * the width Fit gave it and was cut with "…" (ISSUES_LOG "What a review of
 * the tables found"). The file's padding still counts code points, as the
 * desktop's len does.
 */
fun displayChars(text: String): Int {
    var n = 0
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        i += Character.charCount(cp)
        val type = Character.getType(cp)
        n += when {
            cp == 0x200D || cp in 0xFE00..0xFE0F || cp in 0x1F3FB..0x1F3FF -> 0
            type == Character.NON_SPACING_MARK.toInt() || type == Character.ENCLOSING_MARK.toInt() -> 0
            cp in 0x1100..0x115F || cp in 0x2E80..0xA4CF || cp in 0xAC00..0xD7A3 || cp in 0xF900..0xFAFF ||
                cp in 0xFE30..0xFE4F || cp in 0xFF00..0xFF60 || cp in 0xFFE0..0xFFE6 ||
                cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF || cp in 0x20000..0x3FFFD -> 2
            else -> 1
        }
    }
    return n
}

/**
 * Each column's width as drawn, in characters ([TableBlock.drawnChars]), a
 * hidden one none: a cell merged across columns is none of them alone, and
 * the room its words need is shared among those it spans with no set width,
 * none past [MAX_COLUMN_CHARS], where its words wrap ([shareSpanRoom]; its
 * words were wrapped in its columns' own widths: ISSUES_LOG "A merged cell
 * with no room"). [gap]: the characters a line between two columns adds.
 */
fun TableBlock.roomyChars(gap: Int = 0): List<Int> {
    val chars = charWidths.indices.map { if (columns.getOrNull(it)?.hidden == true) 0 else drawnChars(it) }.toMutableList()
    shareSpanRoom(chars, spanNeeds(gap), { c -> columns.getOrNull(c).let { it == null || (it.width == null && !it.hidden) } },
                  cap = MAX_COLUMN_CHARS)
    return chars
}

/**
 * Past this many characters a column stops growing and its text wraps.
 * Without a cap, one cell holding a paragraph makes every row that tall
 * and pushes the rest of the table off any reachable scroll position.
 */
private const val MAX_COLUMN_CHARS = 26

// ---- writing a table back out --------------------------------------
// Stored as its drawn text, the padding IS the alignment (`cell_alignments`):
// a table rebuilt is re-padded as the desktop would, or a column turns left.

/** Never narrower than this, matching `MIN_COLUMN`. */
private const val MIN_COLUMN = 8

/**
 * Per-cell alignment, read off the padding itself.
 *
 * Two or more spaces on both sides is centred; two or more on the left
 * alone is right; anything else, including an empty cell, is left. There
 * is no marker and no field — the layout is the store.
 */
fun cellAlignments(line: String): List<CellAlign> {
    if (!isTableRow(line)) return emptyList()
    val pipes = line.indices.filter { line[it] == '|' }
    val out = ArrayList<CellAlign>()
    for (i in 0 until pipes.size - 1) {
        val segment = line.substring(pipes[i] + 1, pipes[i + 1])
        if (PyText.strip(segment).isEmpty()) {
            out.add(CellAlign.LEFT)
            continue
        }
        val lead = segment.length - segment.trimStart(' ').length
        val trail = segment.length - segment.trimEnd(' ').length
        out.add(
            when {
                lead >= 2 && trail >= 2 -> CellAlign.CENTER
                lead >= 2 -> CellAlign.RIGHT
                else -> CellAlign.LEFT
            }
        )
    }
    return out
}

/** Extra width a cell needs before its padding can say what it means. */
internal fun paddingNeed(align: CellAlign) = when (align) {
    CellAlign.CENTER -> 2
    CellAlign.RIGHT -> 1
    CellAlign.LEFT -> 0
}

fun layoutWidths(rows: List<List<String>>, aligns: List<List<CellAlign>>): List<Int> {
    val widths = ArrayList<Int>()
    for ((r, row) in rows.withIndex()) {
        for ((i, cell) in row.withIndex()) {
            while (i >= widths.size) widths.add(0)
            // Characters, as the desktop's len counts them: an emoji is one, not two.
            var need = cell.codePointCount(0, cell.length)
            aligns.getOrNull(r)?.getOrNull(i)?.let { need += paddingNeed(it) }
            widths[i] = maxOf(widths[i], need)
        }
    }
    return widths.map { maxOf(MIN_COLUMN, it) }
}

/** One row, padded so its columns line up -- and so its padding still reads. */
fun formatRow(cells: List<String>, widths: List<Int>, aligns: List<CellAlign>): String {
    val parts = ArrayList<String>(widths.size)
    for ((i, width) in widths.withIndex()) {
        val cell = cells.getOrElse(i) { "" }
        val align = aligns.getOrElse(i) { CellAlign.LEFT }
        // In characters, as Python's len counts them: an emoji is one.
        val extra = maxOf(0, width - cell.codePointCount(0, cell.length))
        val lead: Int
        val trail: Int
        when {
            align == CellAlign.CENTER && cell.isNotEmpty() -> {
                lead = extra / 2
                trail = extra - extra / 2
            }
            align == CellAlign.RIGHT && cell.isNotEmpty() -> {
                lead = extra
                trail = 0
            }
            else -> {
                lead = 0
                trail = extra
            }
        }
        parts.add(" " + " ".repeat(lead) + cell + " ".repeat(trail) + " ")
    }
    return "|" + parts.joinToString("|") + "|"
}

/**
 * The most spaces lining a table up may add, the desktop's
 * MAX_TABLE_PADDING: padding is the widest cell times the rows, and one
 * 60,000-character cell over 2,000 rows made 120 million characters of a
 * 118 KB paste. Past it a table is left ragged, each cell with only the
 * spaces its alignment needs; the grid, sized from the cells, looks the same.
 * 100,000 until 2026-12-25: one long cell still padded every row past it.
 */
const val MAX_TABLE_PADDING = 20_000

/**
 * Whether padding rows whose cells are [lengths] long (in characters) to
 * [widths] adds at most [MAX_TABLE_PADDING] spaces, counted as every row
 * given every column: the desktop's `_padding_fits`, from sums.
 */
internal fun paddingFits(lengths: List<List<Int>>, widths: List<Int>): Boolean {
    var kept = 0L
    for (row in lengths) for (i in 0 until minOf(row.size, widths.size)) kept += minOf(row[i], widths[i])
    return lengths.size.toLong() * widths.sumOf { it.toLong() } - kept <= MAX_TABLE_PADDING
}

/**
 * The widths each row is padded to: the columns' [widths] for every row
 * while that fits [MAX_TABLE_PADDING], else each row its own -- every cell
 * as wide as its text and the spaces its alignment [needs]. The desktop's
 * `row_widths`.
 */
internal fun rowWidths(lengths: List<List<Int>>, widths: List<Int>, needs: (Int, Int) -> Int): List<List<Int>> =
    if (paddingFits(lengths, widths)) List(lengths.size) { widths }
    else lengths.mapIndexed { r, row -> row.mapIndexed { i, length -> length + needs(r, i) } }

fun formatTable(rows: List<List<String>>, aligns: List<List<CellAlign>>): List<String> {
    val widths = rowWidths(rows.map { row -> row.map { it.codePointCount(0, it.length) } }, layoutWidths(rows, aligns)) { r, i ->
        paddingNeed(aligns.getOrNull(r)?.getOrNull(i) ?: CellAlign.LEFT)
    }
    return rows.mapIndexed { r, row ->
        formatRow(row, widths[r], aligns.getOrElse(r) { emptyList() })
    }
}

/**
 * Where a table's separator is, or -1: the desktop's `separator_index`,
 * which looks at the first two lines only. A row of dashes lower down is a
 * row of the table; read as the separator, it was hidden, its dashes taken
 * for widths, and the rows numbered one way while a merge wrote another.
 */
fun separatorIndexOf(lines: List<String>): Int = lines.take(2).indexOfFirst { isSeparatorRow(it) }

/** A cell's whole text that reads as mechanics, not words: a merge's marker, or a box. */
fun isCellToken(text: String): Boolean {
    val t = PyText.strip(text)
    return t == MERGE_LEFT || t == MERGE_UP || checkboxState(t) != null
}

/** One cell in a body, in code points: pipe to pipe, and its words without their padding. */
data class CellPlace(val start: Int, val end: Int, val wordsStart: Int, val wordsEnd: Int)

/**
 * Every cell of the table on body lines [lines], keyed by its row among
 * those lines -- the separator counted, as [TableEdit] counts rows -- and
 * its column.
 */
fun cellPlaces(body: String, lines: IntRange): Map<Pair<Int, Int>, CellPlace> {
    val all = body.split("\n")
    val out = HashMap<Pair<Int, Int>, CellPlace>()
    var offset = 0
    for ((n, line) in all.withIndex()) {
        val points = codePointsOf(line)
        if (n in lines && isTableRow(line)) {
            val pipes = points.indices.filter { points[it] == '|'.code }
            for (k in 0 until pipes.size - 1) {
                val start = pipes[k] + 1
                val end = pipes[k + 1]
                var from = start
                while (from < end && Character.isWhitespace(points[from])) from++
                var to = end
                while (to > from && Character.isWhitespace(points[to - 1])) to--
                out[(n - lines.first) to k] = CellPlace(offset + start, offset + end, offset + from, offset + to)
            }
        }
        offset += points.size + 1
    }
    return out
}

/**
 * A table's lines taken apart, edited, and written back out with the
 * alignment each cell carried in its padding.
 *
 * Every edit goes through here so the rules live in one place: the
 * desktop learned that lesson with its search, where two copies drifted.
 */
class TableEdit(private val original: List<String>) {
    private val lines = original
    private val rows = lines.map { splitRow(it).toMutableList() }.toMutableList()
    private val aligns = lines.map { cellAlignments(it).toMutableList() }.toMutableList()
    private val separatorAt = separatorIndexOf(lines)

    /**
     * Where each cell came from -- its row and column in the lines given --
     * or null for a cell the edit made. Moved with the cells, so a cell's
     * styles can go where its words went ([origins]).
     */
    private val from: MutableList<MutableList<Pair<Int, Int>?>> =
        rows.indices.map { r -> MutableList<Pair<Int, Int>?>(rows[r].size) { c -> r to c } }.toMutableList()

    /** [from] for the lines [lines] returns: each written cell's origin, row by row. */
    fun origins(): List<List<Pair<Int, Int>?>> = from

    /**
     * Set when the only change was one cell's text, which then rewrites JUST
     * that cell's stretch of its own line. Re-padding the whole table changes
     * every line, and the span remap -- finding an edit by what did NOT
     * change -- drops every style in one enormous region: one cell edited
     * lost a colour three rows away. Untouched padding, the alignment, stays.
     */
    private var surgical: Pair<Int, Int>? = null

    /**
     * Whether anything changed at all. Nothing did -- a cell asked for past
     * the table, the last row asked to go -- and the table's lines come
     * back as they were, not re-padded into a change nobody made.
     */
    private var touched = false

    val columnCount: Int get() = rows.maxOfOrNull { it.size } ?: 0

    /**
     * Every row as wide as the widest. The separator grows by "---" cells,
     * as the desktop's `_grid_write_separator` pads it: grown by empty ones,
     * a table with one row typed past the rest wrote a separator with an
     * empty cell, which is no separator, and its dashes became a row.
     */
    private fun pad() {
        val width = columnCount
        for (r in rows.indices) {
            while (rows[r].size < width) rows[r].add(if (r == separatorAt) "---" else "")
            while (aligns[r].size < width) aligns[r].add(CellAlign.LEFT)
            while (from[r].size < width) from[r].add(null)
        }
    }

    fun setCell(row: Int, column: Int, text: String): TableEdit {
        pad()
        if (row in rows.indices && column in 0 until columnCount) {
            // A pipe would split the cell on the next read ([cellWords]).
            rows[row][column] = PyText.strip(cellWords(text))
            surgical = row to column
            touched = true
        }
        return this
    }

    /**
     * A new row under [row]. Under the header, it goes under the separator,
     * as the desktop's `_grid_insert_row` counts data rows: put straight
     * under the header, it pushed the separator to the third line, where
     * the desktop no longer reads one.
     */
    fun insertRowAfter(row: Int): TableEdit {
        surgical = null
        pad()
        var at = (row + 1).coerceIn(0, rows.size)
        if (separatorAt >= 0 && at == separatorAt) at += 1
        val width = columnCount
        // Inside a merged cell, it grows over the new row, as Excel's.
        val data = dataRows()
        rows.add(at, rowInserted(data.map { rows[it] }, data.count { it < at }, width).toMutableList())
        aligns.add(at, MutableList(width) { CellAlign.LEFT })
        from.add(at, MutableList(width) { null })
        touched = true
        return this
    }

    /**
     * A new row above [row]. Above the header, it becomes the header, and the
     * separator keeps its place under the first row: pushed down a line, it
     * stopped being read as one -- only the first two rows are looked at --
     * and its dashes turned into a row of the table.
     */
    fun insertRowBefore(row: Int): TableEdit {
        insertRowAfter(row - 1)
        val at = row.coerceIn(0, rows.size - 1)
        if (separatorAt >= 0 && at <= separatorAt) {
            val separator = rows.removeAt(separatorAt + 1)
            val separatorAligns = aligns.removeAt(separatorAt + 1)
            rows.add(separatorAt, separator)
            aligns.add(separatorAt, separatorAligns)
            from.add(separatorAt, from.removeAt(separatorAt + 1))
        }
        return this
    }

    /**
     * A row taken away -- the desktop's `_grid_delete_row`, counting data
     * rows only: never the separator, never the last data row (an empty table
     * is no table). The separator stays under whichever row is first now --
     * left on top, the table stopped being one -- and a merge marker with
     * nothing to join is emptied (`_dissolve_orphan_markers`).
     */
    fun removeRow(row: Int): TableEdit {
        surgical = null
        if (row !in rows.indices || row == separatorAt) return this
        if (rows.indices.count { it != separatorAt } <= 1) return this
        // A merged cell the row cuts through shrinks and keeps its words, as
        // Excel's shrinks; the row under its first, moved up, merged with the
        // cell above instead (ISSUES_LOG "A merged cell with no room").
        val data = dataRows()
        val cut = cutMerges(data.map { rows[it] }, setOf(data.indexOf(row)), across = false)
        carryOrigins(data, cut)
        rows.removeAt(row)
        aligns.removeAt(row)
        from.removeAt(row)
        var separator = when {
            separatorAt < 0 -> -1
            row < separatorAt -> separatorAt - 1
            else -> separatorAt
        }
        if (separator == 0 && rows.size > 1) {
            rows.add(1, rows.removeAt(0))
            aligns.add(1, aligns.removeAt(0))
            from.add(1, from.removeAt(0))
            separator = 1
        }
        writeMerges(rows.indices.filter { it != separator }.map { rows[it] }, cut)
        dissolveOrphans(separator)
        touched = true
        return this
    }

    /** A cut merge's words moved to its first cell left: their origin goes with them, and their styles ([origins]). */
    private fun carryOrigins(data: List<Int>, cut: List<CutMerge>) {
        for (m in cut) {
            if (m.wordsFrom == m.wordsTo) continue
            val fromRow = from[data[m.wordsFrom.first]]
            val toRow = from[data[m.wordsTo.first]]
            if (m.wordsFrom.second < fromRow.size && m.wordsTo.second < toRow.size) {
                toRow[m.wordsTo.second] = fromRow[m.wordsFrom.second]
            }
        }
    }

    /** `_dissolve_orphan_markers`: a "<" or "^" that joins nothing becomes an empty cell. */
    private fun dissolveOrphans(separator: Int) {
        val data = rows.indices.filter { it != separator }
        val covered = mergeAnchors(data.map { rows[it] }).keys
        for ((i, r) in data.withIndex()) {
            for (c in rows[r].indices) {
                val value = rows[r][c]
                if ((value == MERGE_LEFT || value == MERGE_UP) && (i to c) !in covered) rows[r][c] = ""
            }
        }
    }

    fun insertColumnAfter(column: Int): TableEdit {
        surgical = null
        pad()
        val at = (column + 1).coerceIn(0, columnCount)
        // Inside a merged cell, it widens over the new column, as Excel's.
        val data = dataRows()
        val inside = columnInserted(data.map { rows[it] }, at)
        for (r in rows.indices) {
            // A new column in the separator row is mechanics, not content.
            rows[r].add(at, if (r == separatorAt) "---" else inside.getOrElse(data.indexOf(r)) { "" })
            aligns[r].add(at, CellAlign.LEFT)
            from[r].add(at, null)
        }
        touched = true
        return this
    }

    /** The data rows -- the separator is mechanics, not a row -- as file rows. */
    private fun dataRows(): List<Int> = rows.indices.filter { it != separatorAt }

    /**
     * `_grid_split`: the merge that covers this cell undone -- every cell it
     * swallowed emptied of its marker, the anchor keeping its text.
     */
    fun split(row: Int, column: Int): TableEdit {
        surgical = null
        pad()
        val data = dataRows()
        val at = data.indexOf(row)
        if (at < 0) return this
        val anchors = mergeAnchors(data.map { rows[it] })
        val anchor = anchors[at to column] ?: (at to column)
        for ((covered, owner) in anchors) {
            if (owner == anchor) {
                rows[data[covered.first]][covered.second] = ""
                touched = true
            }
        }
        return this
    }

    /** Whether this cell is the anchor of a merge -- something to split. */
    fun isMerged(row: Int, column: Int): Boolean {
        val data = dataRows()
        val at = data.indexOf(row)
        if (at < 0) return false
        return mergeAnchors(data.map { rows[it] }).values.any { it == (at to column) }
    }

    /**
     * `_grid_set_alignment` for one cell: its padding says left, centre or
     * right. A merge marker's padding says nothing, and is left alone.
     */
    fun setAlignment(row: Int, column: Int, align: CellAlign): TableEdit {
        surgical = null
        pad()
        if (row in rows.indices && row != separatorAt && column in 0 until columnCount &&
            rows[row][column] != MERGE_LEFT && rows[row][column] != MERGE_UP) {
            aligns[row][column] = align
            touched = true
        }
        return this
    }

    /**
     * A column taken away -- the desktop's `_grid_delete_col`. At two
     * columns it is emptied instead: one column reads as prose rather than
     * a table, so a table of two, a column deleted on the phone, stopped
     * being a table. A merge marker left with nothing to join is emptied.
     */
    fun removeColumn(column: Int): TableEdit {
        surgical = null
        pad()
        if (column !in 0 until columnCount) return this
        // A merged cell the column cuts through shrinks and keeps its words;
        // the "<" after its first column, moved left, merged with the cell
        // before it instead (ISSUES_LOG "A merged cell with no room").
        val data = dataRows()
        val cut = cutMerges(data.map { rows[it] }, setOf(column), across = true)
        carryOrigins(data, cut)
        if (columnCount <= 2) {
            for (r in rows.indices) {
                if (r != separatorAt && column < rows[r].size) rows[r][column] = ""
            }
            // Emptied, not taken out: what is left of each merge is where it was.
            writeMerges(data.map { rows[it] },
                        cut.map { if (it.column >= column) it.copy(column = it.column + 1) else it })
        } else {
            for (r in rows.indices) {
                if (column < rows[r].size) rows[r].removeAt(column)
                if (column < aligns[r].size) aligns[r].removeAt(column)
                if (column < from[r].size) from[r].removeAt(column)
            }
            writeMerges(data.map { rows[it] }, cut)
        }
        dissolveOrphans(separatorAt)
        touched = true
        return this
    }

    fun lines(): List<String> {
        if (!touched) return original
        surgical?.let { (row, column) ->
            val rewritten = rewriteOneCell(row, column)
            if (rewritten != null) return rewritten
        }
        pad()
        return formatTable(rows, aligns)
    }

    /**
     * The cheap path: one cell's stretch of its own line replaced, every
     * other character of the table as it was. The cell keeps at least its
     * width, so the columns below do not jump, and grows only for longer
     * text. Null when the line cannot be read as a row: the caller rebuilds.
     */
    private fun rewriteOneCell(row: Int, column: Int): List<String>? {
        val line = original.getOrNull(row) ?: return null
        val pipes = line.indices.filter { line[it] == '|' }
        if (column + 1 >= pipes.size) return null

        val start = pipes[column] + 1
        val end = pipes[column + 1]
        val text = rows[row][column]
        val align = aligns.getOrNull(row)?.getOrNull(column) ?: CellAlign.LEFT
        // Room for the padding that says the alignment too, in characters, as the
        // desktop's `layout_widths` counts it: a right-aligned cell typed full had
        // no space left before its words, and read back as aligned left.
        val chars = text.codePointCount(0, text.length)
        val width = maxOf(line.codePointCount(start, end) - 2, chars + paddingNeed(align))
        val extra = maxOf(0, width - chars)
        val lead: Int
        val trail: Int
        when {
            align == CellAlign.CENTER && text.isNotEmpty() -> {
                lead = extra / 2
                trail = extra - extra / 2
            }
            align == CellAlign.RIGHT && text.isNotEmpty() -> {
                lead = extra
                trail = 0
            }
            else -> {
                lead = 0
                trail = extra
            }
        }
        val segment = " " + " ".repeat(lead) + text + " ".repeat(trail) + " "
        val out = original.toMutableList()
        out[row] = line.substring(0, start) + segment + line.substring(end)
        return out
    }
}

/**
 * Replaces one table block inside a body and returns the new body.
 *
 * The caller still has to move the formatting spans afterwards: a table's
 * lines change length, and every span after them slides.
 */
fun replaceTable(body: String, block: IntRange, newLines: List<String>): String {
    val lines = body.split("\n").toMutableList()
    if (block.first !in lines.indices) return body
    val last = minOf(block.last, lines.size - 1)
    val rebuilt = ArrayList<String>(lines.size)
    rebuilt.addAll(lines.subList(0, block.first))
    rebuilt.addAll(newLines)
    rebuilt.addAll(lines.subList(last + 1, lines.size))
    return rebuilt.joinToString("\n")
}

/** Every run of consecutive table rows in the body, as line ranges. */
fun tableBlocks(body: String): List<IntRange> {
    val lines = body.split("\n")
    val blocks = ArrayList<IntRange>()
    var start = -1
    for (i in lines.indices) {
        if (isTableRow(lines[i])) {
            if (start < 0) start = i
        } else if (start >= 0) {
            blocks.add(start..(i - 1))
            start = -1
        }
    }
    if (start >= 0) blocks.add(start..(lines.size - 1))
    return blocks
}

/**
 * Resolves merge markers into spans, the way `merge_map` does, returning
 * the anchor each covered position belongs to. A marker with nothing to
 * attach to -- `<` in the first column, `^` in the first row or under a
 * row too short to have its column -- stays ordinary content, as the
 * desktop shows it, rather than a merge into nothing.
 */
fun mergeAnchors(rows: List<List<String>>): Map<Pair<Int, Int>, Pair<Int, Int>> {
    val anchorOf = LinkedHashMap<Pair<Int, Int>, Pair<Int, Int>>()
    for (r in rows.indices) {
        for (c in rows[r].indices) {
            val value = rows[r][c]
            if (value == MERGE_LEFT && c > 0) {
                val left = anchorOf[r to (c - 1)] ?: (r to (c - 1))
                val at = rows.getOrNull(left.first)?.getOrNull(left.second)
                if (at != MERGE_LEFT && at != MERGE_UP) anchorOf[r to c] = left
            } else if (value == MERGE_UP && r > 0 && c < rows[r - 1].size) {
                val above = anchorOf[(r - 1) to c] ?: ((r - 1) to c)
                val at = rows.getOrNull(above.first)?.getOrNull(above.second)
                if (at != MERGE_LEFT && at != MERGE_UP) anchorOf[r to c] = above
            }
        }
    }
    return anchorOf
}

/** Each merged cell's first cell and its (rows, columns), data rows: the desktop's `merge_map` spans. */
fun mergeSpans(rows: List<List<String>>): Map<Pair<Int, Int>, Pair<Int, Int>> {
    val spans = LinkedHashMap<Pair<Int, Int>, Pair<Int, Int>>()
    for ((cell, anchor) in mergeAnchors(rows)) {
        val (rs, cs) = spans[anchor] ?: (1 to 1)
        spans[anchor] = maxOf(rs, cell.first - anchor.first + 1) to maxOf(cs, cell.second - anchor.second + 1)
    }
    return spans
}

/**
 * Room for each cell merged across columns, in place: where its need is
 * more than its columns' [widths] add up to, the difference shared evenly
 * among those [flexible] allows, the first taking what does not divide,
 * none past [cap]; the narrower first. The desktop's `share_span_room`.
 */
fun shareSpanRoom(widths: MutableList<Int>, needs: List<Triple<Int, Int, Int>>, flexible: (Int) -> Boolean,
                  cap: Int = Int.MAX_VALUE) {
    for ((first, last, need) in needs.sortedBy { it.second - it.first }) {
        val cols = (first..last).filter { it < widths.size }
        var short = need - cols.sumOf { widths[it] }
        var grow = cols.filter { flexible(it) && widths[it] < cap }
        while (short > 0 && grow.isNotEmpty()) {
            val share = short / grow.size
            val rest = short % grow.size
            for ((i, c) in grow.withIndex()) {
                val add = minOf(share + if (i < rest) 1 else 0, cap - widths[c])
                widths[c] += add
                short -= add
            }
            grow = grow.filter { widths[it] < cap }
        }
    }
}

/** What a column put in at [at] holds in each data row: "<" inside a merged cell, which widens over it, as Excel's. */
fun columnInserted(rows: List<List<String>>, at: Int): List<String> {
    val inside = HashSet<Int>()
    for ((anchor, span) in mergeSpans(rows)) {
        if (anchor.second < at && at < anchor.second + span.second) inside.addAll(anchor.first until anchor.first + span.first)
    }
    return rows.indices.map { if (it in inside) MERGE_LEFT else "" }
}

/** A row put in at data row [at]: inside a merged cell "^" under its first column, "<" under the rest, so it grows over it. */
fun rowInserted(rows: List<List<String>>, at: Int, width: Int): List<String> {
    val cells = MutableList(width) { "" }
    for ((anchor, span) in mergeSpans(rows)) {
        if (anchor.first < at && at < anchor.first + span.first) {
            for (c in anchor.second until minOf(anchor.second + span.second, width)) {
                cells[c] = if (c == anchor.second) MERGE_UP else MERGE_LEFT
            }
        }
    }
    return cells
}

/** A merged cell worked out by a cut: its first cell and span after it, and the cell, before it, whose words it holds. */
data class CutMerge(val row: Int, val column: Int, val rows: Int, val columns: Int, val wordsFrom: Pair<Int, Int>,
                    val wordsTo: Pair<Int, Int>)

/**
 * The merges cut by taking [gone] rows (or columns, [across]) out of [rows],
 * data rows: every cell each covered emptied, its words put in its first
 * cell left (still counted before the cut, [CutMerge.wordsTo]), its place
 * and span counted after it. A merge cut whole is dropped, its words with
 * it. The desktop's `_cut_merges`.
 */
fun cutMerges(rows: List<MutableList<String>>, gone: Set<Int>, across: Boolean): List<CutMerge> {
    val out = ArrayList<CutMerge>()
    for ((anchor, span) in mergeSpans(rows).entries.sortedWith(compareBy({ it.key.first }, { it.key.second }))) {
        val (r, c) = anchor
        val (rs, cs) = span
        val start = if (across) c else r
        val left = (start until start + if (across) cs else rs).filter { it !in gone }
        val words = rows[r][c]
        for (rr in r until r + rs) for (cc in c until c + cs) if (cc < rows[rr].size) rows[rr][cc] = ""
        if (left.isEmpty()) continue
        val to = if (across) r to left[0] else left[0] to c
        rows[to.first][to.second] = words
        val first = left[0] - gone.count { it < left[0] }
        out.add(if (across) CutMerge(r, first, rs, left.size, anchor, to) else CutMerge(first, c, left.size, cs, anchor, to))
    }
    return out
}

/** Each merge written over [rows] as a merge writes it: "<" along its first row and right of its first column below, "^" down it. */
fun writeMerges(rows: List<MutableList<String>>, merges: List<CutMerge>) {
    for (m in merges) {
        if (m.rows == 1 && m.columns == 1) continue
        for (rr in m.row until minOf(m.row + m.rows, rows.size)) {
            for (cc in m.column until minOf(m.column + m.columns, rows[rr].size)) {
                if (rr == m.row && cc == m.column) continue
                rows[rr][cc] = if (cc == m.column && rr > m.row) MERGE_UP else MERGE_LEFT
            }
        }
    }
}

/** Where a tapped cell sits, in the table's own row/column numbering: data rows, the separator left out. */
data class CellAt(val row: Int, val column: Int)

/** A cell to write, by its place in the drawn grid -- data rows, the separator left out. */
data class CellWrite(val at: CellAt, val text: String)

/**
 * A merge worked out: [writes] in order, the kept cell and its joined words
 * first; [pieces] the cells whose words were joined, in the order they were.
 */
data class MergePlan(val writes: List<CellWrite>, val pieces: List<CellAt>) {
    val anchor: CellAt get() = writes.first().at
}

/**
 * A cell merged with its neighbour, left or above -- the desktop's
 * `_grid_merge_selection` over the two. Their box, grown until every merge
 * it touches lies inside it, becomes one cell kept at its top left, every
 * cell's words joined into it in reading order by a space; none are thrown
 * away. The rest become markers: "<" in every column but the first, "^"
 * down the first. Null when there is no neighbour there.
 */
fun mergePlan(lines: List<String>, at: CellAt, up: Boolean): MergePlan? {
    val separator = separatorIndexOf(lines)
    val rows = lines.filterIndexed { i, _ -> i != separator }.map { splitRow(it) }
    val other = if (up) CellAt(at.row - 1, at.column) else CellAt(at.row, at.column - 1)
    if (other.row < 0 || other.column < 0 || at.row !in rows.indices) return null
    // Each merge as the box it covers: its kept cell and everything it swallows.
    val merges = HashMap<Pair<Int, Int>, IntArray>()
    for ((cell, anchor) in mergeAnchors(rows)) {
        val box = merges.getOrPut(anchor) { intArrayOf(anchor.first, anchor.second, anchor.first, anchor.second) }
        box[0] = minOf(box[0], cell.first)
        box[1] = minOf(box[1], cell.second)
        box[2] = maxOf(box[2], cell.first)
        box[3] = maxOf(box[3], cell.second)
    }
    var r0 = minOf(at.row, other.row)
    var c0 = minOf(at.column, other.column)
    var r1 = maxOf(at.row, other.row)
    var c1 = maxOf(at.column, other.column)
    var grown = true
    while (grown) {
        grown = false
        for (box in merges.values) {
            val touches = box[0] <= r1 && box[2] >= r0 && box[1] <= c1 && box[3] >= c0
            val inside = box[0] >= r0 && box[2] <= r1 && box[1] >= c0 && box[3] <= c1
            if (touches && !inside) {
                r0 = minOf(r0, box[0]); c0 = minOf(c0, box[1])
                r1 = maxOf(r1, box[2]); c1 = maxOf(c1, box[3])
                grown = true
            }
        }
    }
    // Each piece by its words alone ([wordsOf]; ISSUES_LOG "A merged cell
    // that was still two"); in one row, the cell keeps the row as tall as it was.
    val pieces = ArrayList<CellAt>()
    val words = ArrayList<String>()
    var tallest = 1
    for (r in r0..r1) {
        for (c in c0..c1) {
            val value = rows.getOrNull(r)?.getOrNull(c) ?: continue
            if (value == MERGE_LEFT || value == MERGE_UP) continue
            tallest = maxOf(tallest, value.split(LINE_BREAK).size)
            val own = wordsOf(value)
            if (own.isEmpty()) continue
            pieces.add(CellAt(r, c))
            words.add(own)
        }
    }
    // Boxes alone keep one, the first, as Excel keeps the first cell's: joined,
    // "[ ] [x]" was words, no box (ISSUES_LOG "What a review of the tables found").
    if (words.isNotEmpty() && words.all { checkboxState(it) != null }) {
        words.subList(1, words.size).clear()
        pieces.subList(1, pieces.size).clear()
    }
    var joined = words.joinToString(" ")
    if (r0 == r1) joined += LINE_BREAK.repeat(maxOf(0, tallest - joined.split(LINE_BREAK).size))
    val writes = arrayListOf(CellWrite(CellAt(r0, c0), joined))
    for (r in r0..r1) {
        for (c in c0..c1) {
            if (r == r0 && c == c0) continue
            writes.add(CellWrite(CellAt(r, c), if (r == r0 || c != c0) MERGE_LEFT else MERGE_UP))
        }
    }
    return MergePlan(writes, pieces)
}

/** One way Merge reaches from a cell: [way] the direction, [from] and [up] what [mergePlan] is asked. */
data class MergeChoice(val way: String, val from: CellAt, val up: Boolean)

/**
 * The merges the cell at [at] offers -- a merged cell's too, which offered
 * only Split. Right and down reach the cell past the merge's own edge: the
 * cell just right of a merged cell's first column is inside it.
 */
fun mergeChoices(table: TableBlock, at: CellAt): List<MergeChoice> {
    val cell = table.rows.getOrNull(at.row)?.getOrNull(at.column) ?: return emptyList()
    var down = 1
    while (table.swallowedBy[CellAt(at.row + down, at.column)] == at) down++
    val past = at.column + cell.colSpan
    return listOfNotNull(
        MergeChoice("left", at, up = false).takeIf { at.column > 0 },
        MergeChoice("right", CellAt(at.row, past), up = false).takeIf { past < table.rows[at.row].size },
        MergeChoice("up", at, up = true).takeIf { at.row > 0 },
        MergeChoice("down", CellAt(at.row + down, at.column), up = true).takeIf { at.row + down < table.rows.size },
    )
}

/**
 * A row made [want] lines tall, the desktop's `_grid_set_row_lines`: the
 * row's tallest cell padded with empty `<br>` lines, or every cell's
 * trailing empty lines trimmed -- never below the words a cell holds, so a
 * drag never cuts the table's text. A cell merged down over several rows
 * is left alone, as the desktop leaves it. Only the cells that change, by
 * their place in the drawn grid.
 */
fun rowLinesPlan(lines: List<String>, row: Int, want: Int): List<CellWrite> {
    val separator = separatorIndexOf(lines)
    val rows = lines.filterIndexed { i, _ -> i != separator }.map { splitRow(it) }
    val cells = rows.getOrNull(row) ?: return emptyList()
    val anchors = mergeAnchors(rows)
    val tall = anchors.filter { (cell, anchor) -> cell.first != anchor.first }.values.toSet()
    val mine = cells.indices.filter { c -> (row to c) !in anchors && (row to c) !in tall }
    if (mine.isEmpty()) return emptyList()
    fun core(value: String): List<String> {
        val parts = value.split(LINE_BREAK).toMutableList()
        while (parts.size > 1 && parts.last().isBlank()) parts.removeAt(parts.size - 1)
        return parts
    }
    val target = maxOf(1, want, mine.maxOf { core(cells[it]).size })
    val tallest = mine.maxBy { cells[it].split(LINE_BREAK).size }
    return mine.mapNotNull { c ->
        val kept = core(cells[c])
        val size = if (c == tallest) target else kept.size
        val value = (kept + List(size - kept.size) { "" }).joinToString(LINE_BREAK)
        if (value == cells[c]) null else CellWrite(CellAt(row, c), value)
    }
}

/**
 * The lines a row is drawn on while its edge is dragged, and written with
 * when the finger lifts: its [lines], a line more or less for each line's
 * height the finger has gone, never fewer than [floor] -- the most lines a
 * cell's words take in the file, which a drag never hides ([rowLinesPlan]).
 * Drawn as it goes, up as well as down, nothing moves after the lift (the
 * owner, on 1.3.0).
 */
fun rowLinesDragged(lines: Int, draggedPx: Float, linePx: Float, floor: Int): Int =
    maxOf(1, floor, lines + Math.round(draggedPx / linePx))

/**
 * The lines a row was drawn on when a finger took its edge, from its
 * height: [paddingPx] above, below and the grid's line left out. Never
 * fewer than [lines], the file's. A cell written in wraps its words onto
 * more lines than the file holds; counted from the file, the drag began a
 * row shorter than the one under the finger (the owner, on 1.2.1).
 */
fun rowLinesDrawn(lines: Int, drawnPx: Float, paddingPx: Float, linePx: Float): Int =
    maxOf(lines, Math.round((drawnPx - paddingPx) / linePx))

/**
 * A cell's words as its field shows them, and as the field writes them
 * back. The empty lines a taller row keeps at a cell's end are the row's
 * height, not words: in the field, under its words, they drew the cell
 * taller while it was written in than after. Shown without them, the
 * cell keeps as many lines as it had when written.
 */
class CellField(text: String) {
    private val lines = text.split("\n")
    private val own = ownLines(lines).size

    /** The words, without the empty lines after them. */
    val shown: String = lines.take(own).joinToString("\n")

    /** [words], typed in the field, with the empty lines that keep the cell as many lines as it had. */
    fun written(words: String): String {
        if (lines.size <= own) return words
        return words + "\n".repeat(maxOf(0, lines.size - words.split("\n").size))
    }
}

/**
 * How many lines a cut cell's words may take: its row's, when the row was
 * made taller than the cell's own lines -- they wrap into them, "…" only
 * where they still do not fit; otherwise 0, cut on each line as before. A
 * cell's empty last lines are its row's height, not words.
 */
fun unfoldInto(lines: List<String>, rowLines: Int, cut: Boolean): Int {
    if (!cut) return 0
    val own = ownLines(lines).size
    return if (rowLines > own) rowLines else 0
}

/** A cell's lines without the empty ones a taller row left at its end: at least one. */
fun ownLines(lines: List<String>): List<String> = lines.dropLastWhile { it.isBlank() }.ifEmpty { lines.take(1) }

/**
 * A cell's words as the file holds them, without the empty `<br>` lines a
 * row made taller left at their end ([rowLinesPlan]): the row's height,
 * not words. Empty when the cell holds nothing else.
 */
fun wordsOf(value: String): String =
    value.split(LINE_BREAK).dropLastWhile { it.isBlank() }.joinToString(LINE_BREAK).trimEnd()

/** Whether the cell at [at] is merged down over the row under it. */
fun TableBlock.mergedDown(at: CellAt): Boolean = swallowedBy[CellAt(at.row + 1, at.column)] == at

/** The row a cell's bottom edge is on: the last row it covers when merged down, else its own. */
fun TableBlock.bottomRowOf(at: CellAt): Int {
    var r = at.row
    while (swallowedBy[CellAt(r + 1, at.column)] == at) r++
    return r
}

/**
 * The lines each row is drawn on: its own cells as the file holds them -- a
 * row made taller keeps empty lines in a cell -- and a cell merged down by
 * its words alone ([ownLines]; its empty lines held its first row taller
 * than any handle reaches, the owner on 1.3.1), what its rows lack put on its
 * last, whose edge its handle moves (on its first, it was a line taller than
 * its words: ISSUES_LOG "What a review of the tables found"). The desktop's.
 */
internal fun lineCountsOf(table: TableBlock): List<Int> {
    val counts = table.rows.indices.map { r ->
        table.rows[r].indices.mapNotNull { c ->
            table.rows[r][c]?.takeIf { !table.mergedDown(CellAt(r, c)) }?.lines?.size
        }.maxOrNull() ?: 1
    }.toMutableList()
    for (r in table.rows.indices) for (c in table.rows[r].indices) {
        val cell = table.rows[r][c] ?: continue
        if (!table.mergedDown(CellAt(r, c))) continue
        val bottom = table.bottomRowOf(CellAt(r, c))
        counts[bottom] += maxOf(0, ownLines(cell.lines).size - (r..bottom).sumOf { counts[it] })
    }
    return counts
}

/** The lines row [r] is drawn on ([lineCountsOf]). */
fun TableBlock.rowLines(r: Int): Int = lineCounts.getOrElse(r) { 1 }

/**
 * The cells of row [r] its height is written in ([rowLinesPlan]): its own,
 * not those swallowed from above, nor one merged down over the rows under
 * it. A row with none has no height a drag can change.
 */
fun TableBlock.rowOwnCells(r: Int): List<Int> =
    rows[r].indices.filter { c -> rows[r][c] != null && !mergedDown(CellAt(r, c)) }

/**
 * The fewest lines a drag leaves row [r]: the most lines of words a cell of
 * its own holds, and what a cell merged down to it needs past its rows above.
 */
fun TableBlock.rowFloor(r: Int): Int {
    val own = rowOwnCells(r).maxOfOrNull { ownLines(rows[r][it]!!.lines).size } ?: 1
    var merged = 0
    for (ar in 0 until r) for (c in rows[ar].indices) {
        val cell = rows[ar][c] ?: continue
        if (mergedDown(CellAt(ar, c)) && bottomRowOf(CellAt(ar, c)) == r) {
            merged = maxOf(merged, ownLines(cell.lines).size - (ar until r).sumOf { rowLines(it) })
        }
    }
    return maxOf(own, merged)
}

/** The column mechanics a separator row spells out: the desktop's `parse_separator`. */
fun parseSeparator(line: String): List<TableColumn> = splitRow(line).map { written ->
    val hidden = written.startsWith(SEPARATOR_HIDDEN)
    val cell = written.removePrefix(SEPARATOR_HIDDEN)
    if (cell.isEmpty()) return@map TableColumn(null, hidden = true)
    val left = cell.startsWith(":")
    val right = cell.endsWith(":")
    val align = when {
        left && right -> CellAlign.CENTER
        right -> CellAlign.RIGHT
        left -> CellAlign.LEFT
        else -> null
    }
    TableColumn(align, hidden = hidden, width = cell.length.takeIf { it > 3 })
}

/**
 * Separator cells for [columns]: the desktop's `make_separator`. The width
 * is kept exactly -- the dash count IS the width that was set -- so writing
 * a separator again never forgets one.
 */
fun separatorCells(columns: List<TableColumn>): List<String> = columns.map { column ->
    val width = maxOf(3, column.width ?: 3)
    val cell = when (column.align) {
        CellAlign.CENTER -> ":" + "-".repeat(maxOf(1, width - 2)) + ":"
        CellAlign.RIGHT -> "-".repeat(maxOf(1, width - 1)) + ":"
        CellAlign.LEFT -> ":" + "-".repeat(maxOf(1, width - 1))
        null -> "-".repeat(width)
    }
    // Hidden, its width and side after the marker, for Show; "~" alone when it has neither.
    when {
        !column.hidden -> cell
        column.width != null || column.align != null -> SEPARATOR_HIDDEN + cell
        else -> SEPARATOR_HIDDEN
    }
}

/**
 * A column's width, hidden flag or fit changed by rewriting the separator
 * line alone -- or putting one under the first row when the table has
 * none, no column given a width it was not asked for. No data row is
 * re-padded, so no style in the table moves: the desktop's
 * `_grid_column_mechanics`, which learnt that a column drag through a
 * full re-format took every cell's colour with it.
 */
fun withColumnMechanics(lines: List<String>, change: (MutableList<TableColumn>, List<List<String>>, List<List<CellAlign>>) -> Unit): List<String> {
    if (lines.isEmpty()) return lines
    val at = separatorIndexOf(lines)
    val data = lines.filterIndexed { i, _ -> i != at }
    val rows = data.map { splitRow(it) }
    val aligns = data.map { cellAlignments(it) }
    // A separator put in holds no widths: the other columns go on drawn as they
    // were (ISSUES_LOG "A fit that counted what the file pads").
    val columns = if (at >= 0) parseSeparator(lines[at]).toMutableList()
                  else MutableList(rows.maxOfOrNull { it.size } ?: 0) { TableColumn(null, false) }
    change(columns, rows, aligns)
    val count = rows.maxOfOrNull { it.size } ?: 0
    while (columns.size < count) columns.add(TableColumn(null, false))
    val separator = "|" + separatorCells(columns).joinToString("|") { " $it " } + "|"
    return if (at >= 0) lines.toMutableList().also { it[at] = separator }
           else listOf(lines[0], separator) + lines.drop(1)
}

/** A column set to [width] characters, shown if it was hidden; four at least -- three reads back as no width. */
fun setColumnWidth(lines: List<String>, column: Int, width: Int): List<String> = withColumnMechanics(lines) { cols, _, _ ->
    if (column in cols.indices) cols[column] = cols[column].copy(width = maxOf(4, width), hidden = false)
}

/**
 * The width Fit gives each column: its widest line as the grid draws it
 * ([TableBlock.charWidths]), four at least, the fewest dashes that read
 * back as a width. Not [layoutWidths], the padding's count: ISSUES_LOG
 * "A fit that counted what the file pads".
 */
private fun fitWidths(lines: List<String>, fitting: (Int) -> Boolean, gap: Int): List<Int> {
    // A cell merged across columns has the room its words need past the
    // columns not fitted, as drawn now, shared among those fitted
    // (ISSUES_LOG "A merged cell with no room"); [gap]: [roomyChars].
    val table = parseTable(lines)
    val drawn = table.roomyChars(gap)
    val widths = table.charWidths.indices.map { if (fitting(it)) maxOf(4, table.charWidths[it]) else drawn[it] }.toMutableList()
    shareSpanRoom(widths, table.spanNeeds(gap), fitting)
    return widths
}

/** A column fitted to what it holds: the desktop's "Autofit column width". */
fun autofitColumn(lines: List<String>, column: Int, gap: Int = 0): List<String> {
    val widths = fitWidths(lines, { it == column }, gap)
    return withColumnMechanics(lines) { cols, _, _ ->
        if (column in cols.indices && column in widths.indices) cols[column] = cols[column].copy(width = widths[column], hidden = false)
    }
}

/**
 * Every column fitted at once, in one pass: the desktop's
 * `_grid_autofit_cols` over the whole table (it fits the columns a
 * selection touches; a finger has no selection to drag). A hidden column
 * stays hidden: a selection never holds one, and "fit them all" is not a
 * request to bring one back.
 */
fun autofitAllColumns(lines: List<String>, gap: Int = 0): List<String> {
    val hidden = parseTable(lines).columns.map { it.hidden }
    val widths = fitWidths(lines, { !hidden.getOrElse(it) { false } }, gap)
    return withColumnMechanics(lines) { cols, _, _ ->
        for (c in cols.indices) if (c in widths.indices && !cols[c].hidden) cols[c] = cols[c].copy(width = widths[c])
    }
}

/** A column hidden; [unhideAllColumns] shows them again. */
fun hideColumn(lines: List<String>, column: Int): List<String> = withColumnMechanics(lines) { cols, _, _ ->
    if (column in cols.indices) cols[column] = cols[column].copy(hidden = true)
}

/** Every hidden column shown: "Unhide all columns". */
fun unhideAllColumns(lines: List<String>): List<String> = withColumnMechanics(lines) { cols, _, _ ->
    for (i in cols.indices) cols[i] = cols[i].copy(hidden = false)
}

/**
 * Parses one block of table lines into a grid.
 *
 * Short rows are padded so every row has the same number of columns: a
 * ragged table is a table someone is still typing, and drawing it ragged
 * would move the columns under the reader's eyes.
 */
fun parseTable(lines: List<String>): TableBlock {
    val raw = lines.map { splitRow(it) }
    val width = raw.maxOfOrNull { it.size } ?: 0
    val grid = raw.map { row -> List(width) { c -> row.getOrElse(c) { "" } } }

    val separatorAt = separatorIndexOf(lines)
    val columns = if (separatorAt >= 0) {
        val parsed = parseSeparator(lines[separatorAt])
        List(width) { c -> parsed.getOrElse(c) { TableColumn(null, false) } }
    } else {
        List(width) { TableColumn(null, false) }
    }

    // Merges are read over the data rows as written, as the desktop's `merge_map`
    // reads them: over the whole grid a "^" under the header joined the dashes,
    // and over padded rows one under a short row merged into a cell padding made.
    val dataLines = grid.indices.filter { it != separatorAt }
    val anchors = mergeAnchors(dataLines.map { raw[it] })
    // Anchor -> how many columns it swallows to its right.
    val colSpans = HashMap<Pair<Int, Int>, Int>()
    for ((covered, anchor) in anchors) {
        if (covered.first != anchor.first) continue      // a row merge, not a column one
        val span = covered.second - anchor.second + 1
        colSpans[anchor] = maxOf(colSpans[anchor] ?: 1, span)
    }

    val rows = ArrayList<List<TableCell?>>()
    for ((d, r) in dataLines.withIndex()) {
        val row = ArrayList<TableCell?>(width)
        val padding = cellAlignments(lines[r])
        for (c in 0 until width) {
            if (anchors.containsKey(d to c)) {
                row.add(null)                            // swallowed by an anchor
                continue
            }
            val value = grid[r][c]
            row.add(
                TableCell(
                    lines = value.split(LINE_BREAK),
                    checked = checkboxState(value),
                    colSpan = colSpans[d to c] ?: 1,
                    align = padding.getOrElse(c) { CellAlign.LEFT },
                )
            )
        }
        rows.add(row)
    }

    // Column widths, in the grid's characters ([displayChars]), a cell
    // spanning several left out here and given its room after ([roomyChars]).
    val charWidths = MutableList(width) { 1 }
    for (row in rows) {
        for (c in 0 until width) {
            val cell = row.getOrNull(c) ?: continue
            if (cell.colSpan > 1) continue
            val longest = if (cell.checked != null) 1
                          else cell.lines.maxOfOrNull { displayChars(it) } ?: 0
            if (longest > charWidths[c]) charWidths[c] = longest
        }
    }

    return TableBlock(
        rows = rows,
        columns = columns,
        charWidths = charWidths,
        headerRows = if (rows.isEmpty()) 0 else 1,
        separatorAt = separatorAt,
        swallowedBy = anchors.entries.associate { (cell, anchor) ->
            CellAt(cell.first, cell.second) to CellAt(anchor.first, anchor.second)
        },
    )
}
