package ro.noteorganizer.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The table rules, pinned against the behaviour `core/tables.py` defines.
 * These run on the computer; no phone is involved.
 */
class TablesTest {

    private fun table(vararg lines: String) = parseTable(lines.toList())

    // ---- finding the blocks ----

    @Test
    fun `a row is a row by Python's spaces, for the editor and the paste alike`() {
        // U+0085 is a space to Python's strip() and not to Kotlin's trim():
        // the editor's test and the paste's once answered this line apart.
        val line = "| a | b |\u0085"
        assertTrue(isTableRow(line))
        assertTrue(Pasting.isRow(line))
        assertEquals(listOf("a", "b"), splitRow("\u0085| a\u0085 | b |"))
    }

    @Test
    fun `a run of rows is one block, and a gap starts another`() {
        val body = "text\n| a | b |\n| c | d |\ntext\n| e | f |"
        assertEquals(listOf(1..2, 4..4), tableBlocks(body))
    }

    @Test
    fun `a body with no table has no blocks`() {
        assertEquals(emptyList<IntRange>(), tableBlocks("only text\non two lines"))
    }

    @Test
    fun `a table running to the end of the body is still a block`() {
        assertEquals(listOf(1..2), tableBlocks("text\n| a | b |\n| c | d |"))
    }

    // ---- the grid ----

    @Test
    fun `a plain table becomes rows of cells`() {
        val t = table("| Item | Qty |", "| Milk | 2 |")
        assertEquals(2, t.rows.size)
        assertEquals("Item", t.rows[0][0]!!.lines.single())
        assertEquals("2", t.rows[1][1]!!.lines.single())
    }

    @Test
    fun `the separator is mechanics and is not drawn`() {
        val t = table("| Item | Qty |", "| --- | ---: |", "| Milk | 2 |")
        assertEquals("only the two rows of content", 2, t.rows.size)
        assertEquals(1, t.headerRows)
        assertNull(t.columns[0].align)
        assertEquals(CellAlign.RIGHT, t.columns[1].align)
    }

    @Test
    fun `alignment colons are read on both sides`() {
        val columns = parseSeparator("| :--- | :---: | ---: | --- | ~ |")
        assertEquals(CellAlign.LEFT, columns[0].align)
        assertEquals(CellAlign.CENTER, columns[1].align)
        assertEquals(CellAlign.RIGHT, columns[2].align)
        assertNull(columns[3].align)
        assertTrue(columns[4].hidden)
    }

    @Test
    fun `a ragged table is padded so the columns cannot shift`() {
        val t = table("| a | b | c |", "| d |")
        assertEquals(3, t.rows[1].size)
        assertEquals("", t.rows[1][2]!!.lines.single())
    }

    // ---- what a cell can hold ----

    @Test
    fun `a checkbox cell is a control, not the characters that spell it`() {
        val t = table("| [x] | [ ] | text |")
        assertEquals(true, t.rows[0][0]!!.checked)
        assertEquals(false, t.rows[0][1]!!.checked)
        assertNull(t.rows[0][2]!!.checked)
    }

    @Test
    fun `a break marker inside a cell is the line break it draws`() {
        val t = table("| one<br>two | x |")
        assertEquals(listOf("one", "two"), t.rows[0][0]!!.lines)
    }

    // ---- merges, the case a real notebook uses 102 times ----

    @Test
    fun `a cell merged to the left swallows the position beside it`() {
        val t = table("| wide | < | c |")
        assertEquals(2, t.rows[0][0]!!.colSpan)
        assertNull("the swallowed position is not drawn", t.rows[0][1])
        assertEquals("c", t.rows[0][2]!!.lines.single())
    }

    @Test
    fun `several markers in a row extend the same anchor`() {
        val t = table("| wide | < | < | < |")
        assertEquals(4, t.rows[0][0]!!.colSpan)
        assertNull(t.rows[0][1])
        assertNull(t.rows[0][2])
        assertNull(t.rows[0][3])
    }

    @Test
    fun `a marker with nothing to attach to stays ordinary text`() {
        // "<" in the first column has no cell on its left. The desktop
        // leaves it alone rather than guessing, and so does this.
        val t = table("| < | b |")
        assertEquals("<", t.rows[0][0]!!.lines.single())
        assertEquals(1, t.rows[0][0]!!.colSpan)
    }

    @Test
    fun `a merge upwards is understood even though no real note uses one`() {
        val rows = listOf(listOf("up", "b"), listOf("^", "d"))
        assertEquals(mapOf((1 to 0) to (0 to 0)), mergeAnchors(rows))
    }

    @Test
    fun `a merge upwards under a row too short to have its column is content, as the desktop has it`() {
        // Read through getOrNull, the missing cell above was "no marker", and
        // the "^" was merged into it: the page and the PDF left it out, the
        // grid drew an empty merge. The desktop's test, as its f8818dd has it.
        assertEquals(mapOf((1 to 0) to (0 to 0), (1 to 1) to (0 to 1)),
            mergeAnchors(listOf(listOf("a", "b"), listOf("^", "^", "^"))))
        val t = table("| a | b |", "| ^ | ^ | ^ |")
        assertEquals("^", t.rows[1][2]!!.lines.single())
        assertNull(t.rows[1][0])
        val html = Exporting.noteToHtml("| a | b |\n| ^ | ^ | ^ |")
        val rowsHtml = html.substringAfter("<table").split("<tr").drop(1)
        assertEquals(html, 2, rowsHtml.size)
        assertTrue("the second row keeps its third cell: $html", rowsHtml[1].contains("^"))
    }

    // ---- column widths ----

    @Test
    fun `a column is as wide as its widest cell`() {
        val t = table("| a | short |", "| longer | b |")
        assertEquals("longer".length, t.charWidths[0])
        assertEquals("short".length, t.charWidths[1])
    }

    @Test
    fun `a cell that spans columns does not stretch any of them`() {
        // Letting it would widen a column to fit text that is not in it.
        val t = table("| a very long text right here | < |", "| a | b |")
        assertEquals(1, t.charWidths[0])
        assertEquals(1, t.charWidths[1])
    }

    @Test
    fun `a checkbox column stays one character wide`() {
        val t = table("| [x] | b |", "| [ ] | c |")
        assertEquals(1, t.charWidths[0])
    }

    @Test
    fun `a column is drawn at least eight characters wide, as the desktop's MIN_COLUMN floor, up to the cap`() {
        // An empty column of a new table, a short word, a checkbox: all at
        // the floor, where an empty cell had been a sliver no finger found.
        val t = table("|  |  | Mon |", "| --- | --- | --- |", "| [x] |  | " + "w".repeat(40) + " |")
        assertEquals(8, t.drawnChars(0))
        assertEquals(8, t.drawnChars(1))
        assertEquals(26, t.drawnChars(2))
        // A width set by hand is drawn exactly, narrower than the floor too.
        val set = table("| a | b |", "| ---- | ------------ |")
        assertEquals(4, set.drawnChars(0))
        assertEquals(12, set.drawnChars(1))
    }

    @Test
    fun `a wrapped cell is measured by its longest line, not its whole text`() {
        val t = table("| short<br>much-much-longer | b |")
        assertEquals("much-much-longer".length, t.charWidths[0])
    }

    // ---- editing a table ----

    @Test
    fun `alignment is read off the padding, because that is where it lives`() {
        val line = "|  centre  |    right |left    |"
        assertEquals(
            listOf(CellAlign.CENTER, CellAlign.RIGHT, CellAlign.LEFT),
            cellAlignments(line),
        )
    }

    @Test
    fun `an empty cell is left aligned, not guessed at`() {
        assertEquals(listOf(CellAlign.LEFT, CellAlign.LEFT), cellAlignments("|    |   |"))
    }

    @Test
    fun `a rewritten row keeps every column at least the minimum width`() {
        val out = formatRow(listOf("a", "b"), layoutWidths(listOf(listOf("a", "b")),
            listOf(listOf(CellAlign.LEFT, CellAlign.LEFT))), listOf(CellAlign.LEFT))
        assertEquals("| a        | b        |", out)
    }

    @Test
    fun `a rewritten table reads back with the SAME alignments`() {
        // The round trip that matters: padding in, padding out. Rebuild a
        // table without this and a right-aligned column silently goes left.
        val original = "|  centre  |    right | left   |"
        val edited = TableEdit(listOf(original)).setCell(0, 2, "left").lines()
        assertEquals(cellAlignments(original), cellAlignments(edited[0]))
    }

    @Test
    fun `editing a cell changes that cell and nothing else`() {
        val lines = listOf("| a | b |", "| c | d |")
        val out = TableEdit(lines).setCell(1, 0, "NEW").lines()
        val rows = out.map { splitRow(it) }
        assertEquals(listOf("a", "b"), rows[0])
        assertEquals(listOf("NEW", "d"), rows[1])
    }

    @Test
    fun `a pipe typed into a cell cannot split the table, and stays a bar`() {
        // Left alone it would read as two cells next time, changing the
        // table's shape without anyone asking; it is kept as a bar that
        // divides nothing, as the desktop's cell_words keeps it ("/" until 2026-12-22).
        val out = TableEdit(listOf("| a | b |")).setCell(0, 0, "one | two").lines()
        assertEquals(2, splitRow(out[0]).size)
        assertEquals("one $PIPE_IN_CELL two", splitRow(out[0])[0])
        assertEquals("\u2502", PIPE_IN_CELL)
    }

    @Test
    fun `a new row arrives empty and the right width`() {
        val out = TableEdit(listOf("| a | b | c |")).insertRowAfter(0).lines()
        assertEquals(2, out.size)
        assertEquals(listOf("", "", ""), splitRow(out[1]))
    }

    @Test
    fun `a row can be removed, but never the last one`() {
        val two = TableEdit(listOf("| a |", "| b |")).removeRow(0).lines()
        assertEquals(1, two.size)
        assertEquals(listOf("b"), splitRow(two[0]))
        // The last row stays: a table with no rows stops being a table at
        // all, and its lines would read as prose on the next open.
        val one = TableEdit(listOf("| b |")).removeRow(0).lines()
        assertEquals(1, one.size)
    }

    @Test
    fun `a new column is mechanics in the separator row and empty elsewhere`() {
        val lines = listOf("| a | b |", "| --- | --- |", "| c | d |")
        val out = TableEdit(lines).insertColumnAfter(0).lines()
        assertEquals(listOf("a", "", "b"), splitRow(out[0]))
        assertEquals(listOf("---", "---", "---"), splitRow(out[1]))
        assertTrue("the separator row must stay a separator", isSeparatorRow(out[1]))
        assertEquals(listOf("c", "", "d"), splitRow(out[2]))
    }

    @Test
    fun `a column is removed from three, and emptied at two, as the desktop does`() {
        val three = TableEdit(listOf("| a | b | c |", "| --- | --- | --- |", "| d | e | f |")).removeColumn(0).lines()
        assertEquals(listOf("b", "c"), splitRow(three[0]))
        assertTrue(isSeparatorRow(three[1]))
        assertEquals(listOf("e", "f"), splitRow(three[2]))
        // One column reads as prose, not as a table: at two, the column is
        // emptied and the table stays one.
        val two = TableEdit(listOf("| a | b |", "| --- | --- |", "| c | d |")).removeColumn(0).lines()
        assertEquals(listOf("", "b"), splitRow(two[0]))
        assertTrue("the separator keeps its dashes", isSeparatorRow(two[1]))
        assertEquals(listOf("", "d"), splitRow(two[2]))
        val single = TableEdit(listOf("| a |")).removeColumn(0).lines()
        assertEquals(1, splitRow(single[0]).size)
    }

    @Test
    fun `the header row deleted, the next row is the header and the dashes stay under it`() {
        val out = TableEdit(listOf("| A | B |", "| --- | --- |", "| 1 | 2 |", "| 3 | 4 |")).removeRow(0).lines()
        assertEquals(listOf("1", "2"), splitRow(out[0]))
        assertTrue("the separator is under the first row", isSeparatorRow(out[1]))
        assertEquals(listOf("3", "4"), splitRow(out[2]))
        // The separator is no row to delete, and the last data row stays.
        val sep = listOf("| A | B |", "| --- | --- |", "| 1 | 2 |")
        assertEquals(sep, TableEdit(sep).removeRow(1).lines())
        val last = listOf("| A | B |", "| --- | --- |")
        assertEquals(last, TableEdit(last).removeRow(0).lines())
    }

    @Test
    fun `a merge marker left joining nothing is emptied, as the desktop's _dissolve_orphan_markers`() {
        // Its merged cell's first column deleted, the cell keeps its words in
        // what is left of it (they went with that column until 2026-12-25).
        val out = TableEdit(listOf("| A | B | C |", "| --- | --- | --- |", "| 1 | < | x |")).removeColumn(0).lines()
        assertEquals(listOf("1", "x"), splitRow(out[2]))
        // A row deleted the same way: the header gone, the cell merged down from it keeps its word.
        val up = TableEdit(listOf("| A | B |", "| --- | --- |", "| ^ | 2 |", "| 3 | 4 |")).removeRow(0).lines()
        assertEquals(listOf("A", "2"), splitRow(up[0]))
        // A marker that still joins something is kept.
        val kept = TableEdit(listOf("| A | B |", "| --- | --- |", "| 1 | 2 |", "| ^ | 3 |", "| 5 | 6 |")).removeRow(4).lines()
        assertEquals(listOf("^", "3"), splitRow(kept[3]))
    }

    @Test
    fun `a ragged table is squared up before it is edited`() {
        val out = TableEdit(listOf("| a | b | c |", "| d |")).setCell(1, 2, "x").lines()
        assertEquals(listOf("d", "", "x"), splitRow(out[1]))
    }

    @Test
    fun `an edited table still parses as the same shape`() {
        val lines = listOf("| Item | Qty |", "| --- | ---: |", "| Milk | 2 |")
        val out = TableEdit(lines).setCell(2, 1, "3").lines()
        val table = parseTable(out)
        assertEquals(2, table.rows.size)
        assertEquals(1, table.headerRows)
        assertEquals(CellAlign.RIGHT, table.columns[1].align)
        assertEquals("3", table.rows[1][1]!!.lines.single())
    }

    @Test
    fun `a checkbox stays a checkbox through an edit`() {
        val out = TableEdit(listOf("| [x] | a |")).setCell(0, 1, "b").lines()
        assertEquals(true, checkboxState(splitRow(out[0])[0]))
    }

    @Test
    fun `a drawn row number is not a file line number`() {
        // The grid skips the separator, so from that row on the screen is one
        // behind the file: taken at face value, tapping "Milk" edited the header.
        // Two columns: one is no table (the desktop's `_MIN_CELLS`), and measured nothing.
        val t = table("| Item | Qty |", "| --- | --- |", "| Milk | 2 |")
        assertEquals(1, t.separatorAt)
        assertEquals(0, t.fileRow(0))       // the header row, before it
        assertEquals(2, t.fileRow(1))       // "Milk" -- file line 2, not 1
    }

    @Test
    fun `a table with no separator maps its rows one to one`() {
        val t = table("| a | b |", "| c | d |")
        assertEquals(-1, t.separatorAt)
        assertEquals(1, t.fileRow(1))
    }

    @Test
    fun `editing a cell leaves every OTHER line byte for byte the same`() {
        // Rebuilding the whole table re-pads every line, and the span remap drops
        // every style in one huge changed region: one cell edit lost a colour
        // three rows away. So a cell edit touches only its own line.
        val lines = listOf(
            "| Item      | Qty      |",
            "| Milk      | 2        |",
            "| Bread     | 1        |",
        )
        val out = TableEdit(lines).setCell(1, 1, "3").lines()
        assertEquals(lines[0], out[0])
        assertEquals(lines[2], out[2])
        assertEquals(listOf("Milk", "3"), splitRow(out[1]))
    }

    @Test
    fun `a cell that outgrows its column widens only its own line`() {
        val lines = listOf("| a        | b        |", "| c        | d        |")
        val out = TableEdit(lines).setCell(0, 1, "a much longer piece of text").lines()
        assertEquals("the row below is not touched", lines[1], out[1])
        assertEquals(listOf("a", "a much longer piece of text"), splitRow(out[0]))
    }

    @Test
    fun `a cell edit keeps the alignment its padding carried`() {
        val lines = listOf("|    right |  centre  |")
        val out = TableEdit(lines).setCell(0, 0, "other").lines()
        assertEquals(cellAlignments(lines[0]), cellAlignments(out[0]))
    }

    @Test
    fun `a structural change does rebuild, because it has to`() {
        // Adding a column changes every line by definition; there is no
        // surgical version of that, and pretending otherwise would leave
        // the table ragged.
        val lines = listOf("| a | b |", "| c | d |")
        val out = TableEdit(lines).insertColumnAfter(0).lines()
        assertEquals(3, splitRow(out[0]).size)
        assertEquals(3, splitRow(out[1]).size)
    }

    // ---- putting the table back in the body ----

    @Test
    fun `replacing a table leaves the prose around it alone`() {
        val body = "before\n| a | b |\n| c | d |\nafter"
        val out = replaceTable(body, 1..2, listOf("| X | Y |"))
        assertEquals("before\n| X | Y |\nafter", out)
    }

    @Test
    fun `a table can grow or shrink without disturbing what follows`() {
        val body = "| a |\nafter"
        assertEquals("| a |\n| b |\nafter", replaceTable(body, 0..0, listOf("| a |", "| b |")))
        assertEquals("after", replaceTable("| a |\n| b |\nafter", 0..1, emptyList()))
    }

    @Test
    fun `replacing a block that is not there changes nothing`() {
        val body = "only text"
        assertEquals(body, replaceTable(body, 5..7, listOf("| x |")))
    }

    // ---- an empty or odd table must not throw ----

    @Test
    fun `an empty list of lines parses to an empty table`() {
        val t = parseTable(emptyList())
        assertEquals(0, t.rows.size)
        assertEquals(0, t.columns.size)
    }

    @Test
    fun `a table that is only a separator draws nothing but keeps its columns`() {
        val t = table("| --- | ---: |")
        assertEquals(0, t.rows.size)
        assertEquals(2, t.columns.size)
        assertEquals(CellAlign.RIGHT, t.columns[1].align)
        assertFalse(t.columns[0].hidden)
    }

    // ---- the cell menu ----

    private val grid = listOf("| A | B | C |", "| --- | --- | --- |", "| a | b | c |", "| d | e | f |")

    /** A merge's writes applied as the editor applies them, one cell at a time. */
    private fun applied(lines: List<String>, plan: MergePlan): List<String> =
        plan.writes.fold(lines) { now, w -> TableEdit(now).setCell(parseTable(now).fileRow(w.at.row), w.at.column, w.text).lines() }

    @Test
    fun `a merge keeps the words of both cells, joined in reading order, as the desktop's _grid_merge_selection`() {
        val plan = mergePlan(grid, CellAt(1, 1), up = false)!!
        assertEquals(listOf(CellWrite(CellAt(1, 0), "a b"), CellWrite(CellAt(1, 1), "<")), plan.writes)
        assertEquals(listOf(CellAt(1, 0), CellAt(1, 1)), plan.pieces)
        val merged = parseTable(applied(grid, plan))
        assertEquals(listOf("a b"), merged.rows[1][0]!!.lines)
        assertEquals(2, merged.rows[1][0]!!.colSpan)
        // Above, too: the upper cell's words first.
        val up = mergePlan(grid, CellAt(2, 1), up = true)!!
        assertEquals(listOf(CellWrite(CellAt(1, 1), "b e"), CellWrite(CellAt(2, 1), "^")), up.writes)
    }

    @Test
    fun `a merged cell offers its merges too, right and down past its own edge`() {
        // A tester's case: a merged cell offered only Split.
        val plain = mergeChoices(parseTable(grid), CellAt(1, 1)).map { Triple(it.way, it.from, it.up) }
        assertEquals("a plain cell, as before",
                     listOf(Triple("left", CellAt(1, 1), false), Triple("right", CellAt(1, 2), false),
                            Triple("up", CellAt(1, 1), true), Triple("down", CellAt(2, 1), true)), plain)
        // "a" spans two columns: right is "c", past it, not the "b" it swallowed.
        val wide = TableEdit(grid).setCell(2, 1, "<").lines()
        val across = mergeChoices(parseTable(wide), CellAt(1, 0)).associateBy { it.way }
        assertEquals(setOf("right", "up", "down"), across.keys)
        assertEquals(CellAt(1, 2), across.getValue("right").from)
        assertEquals("merged right, the whole cell takes the next one",
                     CellWrite(CellAt(1, 0), "a c"), mergePlan(wide, across.getValue("right").from, up = false)!!.writes.first())
        // "a" spans two rows: down is "g", under them, not the "d" it swallowed.
        val tall = TableEdit(listOf("| A | B |", "| --- | --- |", "| a | b |", "| d | e |", "| g | h |")).setCell(3, 0, "^").lines()
        val downward = mergeChoices(parseTable(tall), CellAt(1, 0)).associateBy { it.way }
        assertEquals(CellAt(3, 0), downward.getValue("down").from)
        assertEquals("merged down, the whole cell takes the one below",
                     CellWrite(CellAt(1, 0), "a g"), mergePlan(tall, downward.getValue("down").from, up = true)!!.writes.first())
    }

    @Test
    fun `a cell merged with an empty one keeps its words, whichever of the two is kept`() {
        // The owner's case on her phone: words merged with the empty cell on
        // their left came out as an empty cell.
        val lines = listOf("| A | B |", "| --- | --- |", "|  | gym |")
        val plan = mergePlan(lines, CellAt(1, 1), up = false)!!
        assertEquals(CellWrite(CellAt(1, 0), "gym"), plan.writes.first())
        assertEquals(listOf("gym", "<"), splitRow(applied(lines, plan)[2]))
        assertNull("no neighbour on the left of the first column", mergePlan(lines, CellAt(1, 0), up = false))
        assertNull("none above the first row", mergePlan(lines, CellAt(0, 1), up = true))
    }

    @Test
    fun `a merge grows to take a merge it touches whole, and the box is written the desktop's way`() {
        // "a" already spans two columns; "d" merged up into it takes the whole box.
        val wide = TableEdit(grid).setCell(2, 1, "<").lines()
        val plan = mergePlan(wide, CellAt(2, 0), up = true)!!
        assertEquals(CellWrite(CellAt(1, 0), "a d e"), plan.writes.first())
        assertEquals(setOf(CellWrite(CellAt(1, 1), "<"), CellWrite(CellAt(2, 0), "^"), CellWrite(CellAt(2, 1), "<")),
                     plan.writes.drop(1).toSet())
        val merged = parseTable(applied(wide, plan))
        assertEquals(2, merged.rows[1][0]!!.colSpan)
        assertEquals("the row under it, swallowed into it whole",
                     mapOf(CellAt(2, 0) to CellAt(1, 0), CellAt(2, 1) to CellAt(1, 0)),
                     merged.swallowedBy.filterKeys { it.row == 2 })
        assertEquals(listOf("c"), merged.rows[1][2]!!.lines)
    }

    @Test
    fun `a row made taller pads its tallest cell with empty lines, as the desktop's _grid_set_row_lines`() {
        val lines = listOf("| A | B |", "| --- | --- |", "| Mon<br>early | gym |")
        assertEquals(listOf(CellWrite(CellAt(1, 0), "Mon<br>early<br>")), rowLinesPlan(lines, 1, 3))
        val tall = applied(lines, MergePlan(rowLinesPlan(lines, 1, 3), emptyList()))
        assertEquals(listOf("Mon", "early", ""), parseTable(tall).rows[1][0]!!.lines)
        // Already that tall: nothing to write.
        assertEquals(emptyList<CellWrite>(), rowLinesPlan(lines, 1, 2))
    }

    @Test
    fun `a row made shorter trims empty lines only, never the words a cell holds`() {
        val lines = listOf("| A | B |", "| --- | --- |", "| Mon<br><br> | gym<br> |")
        assertEquals(setOf(CellWrite(CellAt(1, 0), "Mon"), CellWrite(CellAt(1, 1), "gym")), rowLinesPlan(lines, 1, 1).toSet())
        val words = listOf("| A | B |", "| --- | --- |", "| Mon<br>early | gym |")
        assertEquals("two lines of words stay two lines", emptyList<CellWrite>(), rowLinesPlan(words, 1, 1))
    }

    @Test
    fun `a row dragged is drawn on the lines it will be written with, up as well as down`() {
        // Lines of 40 px: a drag of a line and a bit is a line more; under half a line, none.
        assertEquals(3, rowLinesDragged(lines = 2, draggedPx = 45f, linePx = 40f, floor = 1))
        assertEquals(2, rowLinesDragged(lines = 2, draggedPx = 15f, linePx = 40f, floor = 1))
        // Up: lines fewer, as the finger goes -- down to the words a cell holds, not past them.
        assertEquals(5, rowLinesDragged(lines = 8, draggedPx = -120f, linePx = 40f, floor = 1))
        assertEquals(2, rowLinesDragged(lines = 8, draggedPx = -400f, linePx = 40f, floor = 2))
        // Past its top: one line, never none.
        assertEquals(1, rowLinesDragged(lines = 3, draggedPx = -400f, linePx = 40f, floor = 0))
    }

    @Test
    fun `a drag begins from the lines the row was drawn on, not the file's`() {
        // A cell written in, its words wrapped onto four lines of 40 px, 11 px of padding:
        // the file holds one line, and the drag begins from four.
        assertEquals(4, rowLinesDrawn(lines = 1, drawnPx = 171f, paddingPx = 11f, linePx = 40f))
        // Not written in, drawn as the file holds it.
        assertEquals(1, rowLinesDrawn(lines = 1, drawnPx = 51f, paddingPx = 11f, linePx = 40f))
        // Never fewer than the file's.
        assertEquals(3, rowLinesDrawn(lines = 3, drawnPx = 51f, paddingPx = 11f, linePx = 40f))
    }

    @Test
    fun `a cell's field shows its words without the row's empty lines, and writes them back`() {
        // A row made taller: its empty lines are not words, and the field shows none.
        val tall = CellField("paid by card\n\n\n")
        assertEquals("paid by card", tall.shown)
        // Written back, the cell keeps its four lines: Enter at the end takes one of them.
        assertEquals("paid by card more\n\n\n", tall.written("paid by card more"))
        assertEquals("paid by card\n\n\n", tall.written("paid by card\n"))
        // Words longer than the lines it had: no empty lines added, none taken from the words.
        assertEquals("a\nb\nc\nd\ne", tall.written("a\nb\nc\nd\ne"))
        // A cell without empty lines at its end writes what was typed, as before.
        assertEquals("fuel\n", CellField("fuel").written("fuel\n"))
        // An empty cell that holds a taller row's lines stays as many lines.
        assertEquals("", CellField("\n\n").shown)
        assertEquals("x\n\n", CellField("\n\n").written("x"))
    }

    @Test
    fun `a cut cell's words wrap into the lines its row was made taller by, and only then`() {
        // Its row as tall as its own line: cut on that line, as before.
        assertEquals(0, unfoldInto(listOf("paid by card at the station"), rowLines = 1, cut = true))
        // Its row three lines: its words take them.
        assertEquals(3, unfoldInto(listOf("paid by card at the station"), rowLines = 3, cut = true))
        // Its own empty last lines are the row's height, not words: the same three.
        assertEquals(3, unfoldInto(listOf("paid by card at the station", "", ""), rowLines = 3, cut = true))
        assertEquals(listOf("paid by card at the station"), ownLines(listOf("paid by card at the station", "", "")))
        // A column not narrowed by hand is as wide as its words: nothing to wrap.
        assertEquals(0, unfoldInto(listOf("fuel"), rowLines = 3, cut = false))
        // Two lines of words in a row of two: no room more than its own.
        assertEquals(0, unfoldInto(listOf("Mon", "early"), rowLines = 2, cut = true))
        // An empty cell keeps its one line.
        assertEquals(listOf(""), ownLines(listOf("", "")))
    }

    @Test
    fun `a cell merged down over several rows is left alone by a row's height`() {
        val lines = listOf("| A | B |", "| --- | --- |", "| Mon | gym |", "| ^ | run |")
        assertEquals(listOf(CellWrite(CellAt(1, 1), "gym<br>")), rowLinesPlan(lines, 1, 2))
    }

    @Test
    fun `a merge joins the cells' words without the empty lines a taller row left in them`() {
        // The owner, on 1.3.1: a row dragged taller, then merged down -- its
        // empty lines came between the words and held the first row tall.
        val down = listOf("| A | B |", "| --- | --- |", "| Gggg | top<br><br><br> |", "| one | low |")
        assertEquals(listOf(CellWrite(CellAt(1, 1), "top low"), CellWrite(CellAt(2, 1), "^")),
                     mergePlan(down, CellAt(2, 1), up = true)!!.writes)
        // Lines of words stay lines; only the empty ones at a piece's end go.
        val worded = listOf("| A | B |", "| --- | --- |", "| x | Mon<br>early<br> |", "| y | gym |")
        assertEquals(CellWrite(CellAt(1, 1), "Mon<br>early gym"), mergePlan(worded, CellAt(2, 1), up = true)!!.writes.first())
        // A cell holding only a taller row's lines has no words to give.
        val padded = listOf("| A | B |", "| --- | --- |", "| x | <br><br> |", "| y | gym |")
        val plan = mergePlan(padded, CellAt(2, 1), up = true)!!
        assertEquals(CellWrite(CellAt(1, 1), "gym"), plan.writes.first())
        assertEquals(listOf(CellAt(2, 1)), plan.pieces)
    }

    @Test
    fun `a merge in one row keeps the row as tall as it was, the words first`() {
        // Across, the merged cell is one of its row's: its lines hold the row's height.
        val lines = listOf("| A | B |", "| --- | --- |", "| a<br><br> | b |")
        assertEquals(CellWrite(CellAt(1, 0), "a b<br><br>"), mergePlan(lines, CellAt(1, 1), up = false)!!.writes.first())
        assertEquals(listOf("a b", "", ""), parseTable(applied(lines, mergePlan(lines, CellAt(1, 1), up = false)!!)).rows[1][0]!!.lines)
        // Words on more lines than any piece's padding: nothing added.
        val tall = listOf("| A | B |", "| --- | --- |", "| a<br>b | c |")
        assertEquals(CellWrite(CellAt(1, 0), "a<br>b c"), mergePlan(tall, CellAt(1, 1), up = false)!!.writes.first())
    }

    @Test
    fun `a cell merged down is one cell over its rows, its words alone in its first row, its bottom on its last`() {
        val t = table("| A | B |", "| --- | --- |", "| Gggg | <br><br><br> |", "| one | ^ |", "| two | ^ |", "| x | y |")
        // Its empty lines are not a height its first row keeps, nor its last: no handle reaches them.
        assertEquals(listOf(1, 1, 1, 1, 1), t.rows.indices.map { t.rowLines(it) })
        assertEquals(3, t.bottomRowOf(CellAt(1, 1)))
        assertEquals("a cell not merged down ends on its own row", 1, t.bottomRowOf(CellAt(1, 0)))
        assertTrue(t.mergedDown(CellAt(1, 1)))
        assertFalse(t.mergedDown(CellAt(3, 1)))
        // A row made taller keeps its height in a cell of its own, as before.
        assertEquals(3, table("| A | B |", "| --- | --- |", "| a<br><br> | b |").rowLines(1))
        // The cells a row's height is written in: its own, not one merged down from it.
        assertEquals(listOf(0), t.rowOwnCells(1))
        assertEquals(listOf(0), t.rowOwnCells(3))
        assertEquals(1, t.rowFloor(1))
        // Two whole rows merged: the lower row has no cell of its own, no height to write.
        val whole = table("| A | B |", "| --- | --- |", "| a | b |", "| ^ | ^ |")
        assertEquals(emptyList<Int>(), whole.rowOwnCells(2))
        assertEquals(emptyList<CellWrite>(), rowLinesPlan(listOf("| A | B |", "| --- | --- |", "| a | b |", "| ^ | ^ |"), 2, 3))
    }

    @Test
    fun `the bottom of a cell merged down makes its last row taller, in that row's own cell`() {
        // As the desktop's line under a merged cell: the row it is the bottom of.
        val lines = listOf("| A | B |", "| --- | --- |", "| Gggg | top |", "| one | ^ |")
        assertEquals(listOf(CellWrite(CellAt(2, 0), "one<br><br>")), rowLinesPlan(lines, 2, 3))
        val tall = applied(lines, MergePlan(rowLinesPlan(lines, 2, 3), emptyList()))
        assertEquals("its first row as it was", listOf("Gggg"), parseTable(tall).rows[1][0]!!.lines)
        assertEquals("and back up, the words staying", listOf(CellWrite(CellAt(2, 0), "one")), rowLinesPlan(tall, 2, 1))
    }

    // The owner, on the desktop, 2026-12-25: a merged cell's words cut short,
    // Fit shrinking it, Add column right inside it; and the review's deletes
    // (ISSUES_LOG "A merged cell with no room").

    @Test
    fun `a column put in through a merged cell widens it, one put in after it leaves it be`() {
        val lines = listOf("| Item | Cost | Note |", "| --- | --- | --- |", "| fuel | long words | < |", "| tolls | 45 | cash |")
        val inside = TableEdit(lines).insertColumnAfter(1).lines()
        assertEquals(listOf("fuel", "long words", "<", "<"), splitRow(inside[2]))
        assertEquals(listOf("tolls", "45", "", "cash"), splitRow(inside[3]))
        assertEquals(3, parseTable(inside).rows[1][1]!!.colSpan)
        val after = TableEdit(lines).insertColumnAfter(2).lines()
        assertEquals(listOf("fuel", "long words", "<", ""), splitRow(after[2]))
        assertEquals(2, parseTable(after).rows[1][1]!!.colSpan)
    }

    @Test
    fun `a row put in through a merged cell lengthens it, under its first column a caret`() {
        val lines = listOf("| A | B | C |", "| --- | --- | --- |", "| M | < | x |", "| ^ | < | y |", "| e | f | g |")
        val inside = TableEdit(lines).insertRowAfter(2).lines()
        assertEquals(listOf("^", "<", ""), splitRow(inside[3]))
        assertEquals(3, parseTable(inside).bottomRowOf(CellAt(1, 0)))
        val after = TableEdit(lines).insertRowAfter(3).lines()
        assertEquals(listOf("", "", ""), splitRow(after[4]))
        assertEquals(2, parseTable(after).bottomRowOf(CellAt(1, 0)))
    }

    @Test
    fun `a merged cell's first row deleted keeps its words, and the cell above swallows nothing`() {
        val lines = listOf("| Head | Two |", "| --- | --- |", "| A | x |", "| M | y |", "| ^ | z |", "| B | w |")
        val edit = TableEdit(lines)
        val out = edit.removeRow(3).lines()
        assertEquals(listOf("M", "z"), splitRow(out[3]))
        assertTrue("no merge is left", parseTable(out).swallowedBy.isEmpty())
        // Its words' origin goes with them: their styles follow ([origins]).
        assertEquals(3 to 0, edit.origins()[3][0])
        // A three-row one keeps two rows.
        val three = TableEdit(listOf("| H | I |", "| --- | --- |", "| M | y |", "| ^ | z |", "| ^ | q |")).removeRow(2).lines()
        assertEquals(listOf("M", "z"), splitRow(three[2]))
        assertEquals(listOf("^", "q"), splitRow(three[3]))
    }

    @Test
    fun `a merged cell's first column deleted keeps its words, and the cell before swallows nothing`() {
        val lines = listOf("| H | I | J | K |", "| --- | --- | --- | --- |", "| A | M | < | D |", "| e | f | g | h |")
        val out = TableEdit(lines).removeColumn(1).lines()
        assertEquals(listOf("A", "M", "D"), splitRow(out[2]))
        assertTrue("no merge is left", parseTable(out).swallowedBy.isEmpty())
        // Its middle column deleted: it shrinks.
        val wide = TableEdit(listOf("| H | I | J | K |", "| --- | --- | --- | --- |", "| M | < | < | D |")).removeColumn(1).lines()
        assertEquals(listOf("M", "<", "D"), splitRow(wide[2]))
        // In a table of two, the column emptied, what is left of the merge stays where it was.
        val two = TableEdit(listOf("| H | I |", "| --- | --- |", "| M | < |", "| e | f |")).removeColumn(0).lines()
        assertEquals(listOf("", "M"), splitRow(two[2]))
    }

    @Test
    fun `a merged cell's missing room is shared evenly, a set width kept, none past the cap`() {
        val even = mutableListOf(8, 6, 8)
        shareSpanRoom(even, listOf(Triple(1, 2, 30)), { true })
        assertEquals(listOf(8, 14, 16), even)
        val kept = mutableListOf(8, 6, 8)
        shareSpanRoom(kept, listOf(Triple(1, 2, 30)), { it != 2 })
        assertEquals(listOf(8, 22, 8), kept)
        val capped = mutableListOf(8, 8)
        shareSpanRoom(capped, listOf(Triple(0, 1, 60)), { true }, cap = 26)
        assertEquals(listOf(26, 26), capped)
        val roomy = mutableListOf(20, 20)
        shareSpanRoom(roomy, listOf(Triple(0, 1, 30)), { true })
        assertEquals(listOf(20, 20), roomy)
    }

    // What a review of the tables found, 2026-12-25 (ISSUES_LOG "What a review of the tables found").

    @Test
    fun `a hidden column keeps its width and side, so Show gives them back`() {
        val lines = listOf("| A | B |", "| ---------- | :--: |", "| a | b |")
        val hidden = hideColumn(hideColumn(lines, 0), 1)
        assertEquals("| ~---------- | ~:--: |", hidden[1].replace(Regex(" +"), " "))
        assertTrue(isSeparatorRow(hidden[1]))
        assertEquals(listOf(TableColumn(null, true, 10), TableColumn(CellAlign.CENTER, true, 4)), parseSeparator(hidden[1]))
        assertEquals(listOf(10, 4), parseSeparator(unhideAllColumns(hidden)[1]).map { it.width })
        // With neither, "~" alone, as every version wrote it; anything but dashes after it is no separator.
        assertEquals(listOf("~"), separatorCells(listOf(TableColumn(null, true))))
        assertFalse(isSeparatorRow("| ~x | --- |"))
        assertFalse(isSeparatorRow("| ~~ | --- |"))
    }

    @Test
    fun `boxes merged keep one box, the first, as Excel keeps the first cell's`() {
        val lines = listOf("| A | B |", "| --- | --- |", "| [ ] | [x] |")
        val plan = mergePlan(lines, CellAt(1, 1), up = false)!!
        assertEquals(CellWrite(CellAt(1, 0), "[ ]"), plan.writes.first())
        assertEquals(listOf(CellAt(1, 0)), plan.pieces)
        // A box and words keep both, as before.
        val mixed = listOf("| A | B |", "| --- | --- |", "| [x] | milk |")
        assertEquals("[x] milk", mergePlan(mixed, CellAt(1, 1), up = false)!!.writes.first().text)
    }

    @Test
    fun `a cell merged down is as tall as its words, what its rows lack on its last`() {
        val t = table("| A | B |", "| --- | --- |", "| one<br>two<br>three | x |", "| ^ | y |", "| s | t |")
        assertEquals(listOf(1, 1, 2, 1), t.rows.indices.map { t.rowLines(it) })
        assertEquals("a drag leaves the last row what the merged words need", 2, t.rowFloor(2))
        assertEquals(1, t.rowFloor(1))
    }

    @Test
    fun `an emoji or a wide letter is two of the grid's characters, a joined mark none`() {
        assertEquals(2, displayChars("\uD83D\uDE00"))
        assertEquals(4, displayChars("中文"))
        assertEquals(1, displayChars("e\u0301"))
        assertEquals(5, displayChars("fuel│"))
        // Fit gives an emoji cell its drawn width.
        val lines = listOf("| A | B |", "| --- | --- |", "| \uD83D\uDE00\uD83D\uDE00\uD83D\uDE00 | b |")
        assertEquals(6, parseTable(autofitColumn(lines, 0)).columns[0].width)
    }

    @Test
    fun `a merged cell, its first column hidden, is drawn, found and exported on its others`() {
        val lines = listOf("| A | B | C |", "| ~ | --- | --- |", "| wide words | < | < |", "| p | q | r |")
        val html = Exporting.noteToHtml(lines.joinToString("\n"), inlineTables = true)
        assertTrue(html, "wide words" in html && "colspan=\"2\"" in html && ">p<" !in html)
        fun found(word: String) = Finding.scan(lines.joinToString("\n"), word, matchCase = true)
            .filterIsInstance<Finding.InCell>().map { it.row to it.column }
        assertEquals("found where it is drawn", listOf(1 to 0), found("wide"))
        assertEquals("a cell of the hidden column alone is not found", emptyList<Pair<Int, Int>>(), found("p"))
    }

    @Test
    fun `a table pads no more than twenty thousand spaces, a long cell over thirty rows left ragged`() {
        assertEquals(20_000, MAX_TABLE_PADDING)
        val rows = listOf(listOf("x".repeat(3000), "y")) + List(30) { listOf("a", "b") }
        assertTrue(formatTable(rows, rows.map { listOf(CellAlign.LEFT, CellAlign.LEFT) }).joinToString("\n").length < 3000 + 31 * 20)
    }

    @Test
    fun `a cell merged across columns has room for its words, drawn and fitted`() {
        val words = "a long text in one merged cell"          // 30 characters
        val lines = listOf("| Item | Cost | Note |", "| --- | --- | --- |", "| fuel | $words | < |", "| tolls | 45 | cash |")
        val t = parseTable(lines)
        val drawn = t.roomyChars(gap = 1)
        assertTrue("its two columns and the line between them hold it", drawn[1] + drawn[2] + 1 >= words.length)
        // Fit on its column: what the other column, as drawn, leaves to hold.
        val fitted = parseTable(autofitColumn(lines, 1, gap = 1)).columns[1].width!!
        assertEquals(words.length - drawn[2] - 1, fitted)
        // A set width keeps its own: the other column takes the room.
        val set = listOf("| Item | Cost | Note |", "| --- | --- | ---------- |", "| fuel | $words | < |")
        val setDrawn = parseTable(set).roomyChars(gap = 1)
        assertEquals(10, setDrawn[2])
        assertEquals(words.length - 10 - 1, setDrawn[1])
    }

    @Test
    fun `the separator is read in the first two lines only, as the desktop's separator_index`() {
        // Lower down, a row of dashes is a row of the table, drawn and numbered.
        val t = table("| A | B |", "| x | y |", "| --- | --- |", "| c | d |")
        assertEquals(-1, t.separatorAt)
        assertEquals(4, t.rows.size)
        assertEquals(listOf("---"), t.rows[2][0]!!.lines)
        // A merge on the last row writes the last row, numbered as it was read.
        val lines = listOf("| A | B |", "| x | y |", "| --- | --- |", "| c | d |")
        val plan = mergePlan(lines, CellAt(3, 1), up = false)!!
        assertEquals(listOf("| --- | --- |", "c d", "<"),
                     applied(lines, plan).let { listOf(it[2], splitRow(it[3])[0], splitRow(it[3])[1]) })
    }

    @Test
    fun `a row added under the header goes under the separator, as the desktop's _grid_insert_row`() {
        val out = TableEdit(grid).insertRowAfter(0).lines()
        assertTrue("the separator is still the second line", isSeparatorRow(out[1]))
        assertEquals(listOf("", "", ""), splitRow(out[2]))
        assertEquals(listOf("a", "b", "c"), splitRow(out[3]))
    }

    @Test
    fun `a ragged table's separator grows by dashes, so it stays a separator`() {
        // One row typed past the rest: any edit squares the table up.
        val lines = listOf("| A | B |", "| --- | --- |", "| a | b | c |")
        val out = TableEdit(lines).insertRowAfter(2).lines()
        assertTrue(out[1], isSeparatorRow(out[1]))
        assertEquals(3, splitRow(out[1]).size)
    }

    @Test
    fun `a right-aligned or centred cell typed full keeps its alignment`() {
        val lines = listOf("| Item | Cost |", "| --- | --- |", "| fuel |    1 |")
        assertEquals(CellAlign.RIGHT, cellAlignments(lines[2])[1])
        val full = TableEdit(lines).setCell(2, 1, "12345").lines()
        assertEquals(CellAlign.RIGHT, cellAlignments(full[2])[1])
        val centred = TableEdit(lines).setAlignment(2, 1, CellAlign.CENTER).lines()
        val typed = TableEdit(centred).setCell(2, 1, "1234567").lines()
        assertEquals(CellAlign.CENTER, cellAlignments(typed[2])[1])
    }

    @Test
    fun `wider is never narrower than what the column holds, though the phone draws it capped`() {
        val long = "w".repeat(40)
        val t = table("| A | B |", "| --- | --- |", "| $long | b |")
        assertEquals(26, t.drawnChars(0))
        assertEquals("the whole column, not 30 cutting its own words", 40, t.widerChars(0))
        assertEquals("a short column: four more than drawn", 12, t.widerChars(1))
        assertEquals("a set width: four more than set", 16, table("| A |", "| ------------ |", "| a |").widerChars(0))
    }

    @Test
    fun `a merge's marker or a box is mechanics, any other words are words`() {
        for (token in listOf("<", "^", "[ ]", "[x]", " [X] ", "\u0085<")) assertTrue(token, isCellToken(token))
        for (words in listOf("<5 €", "^up", "[ ] milk", "", "x")) assertFalse(words, isCellToken(words))
    }

    @Test
    fun `a cell is stored stripped as the desktop strips it`() {
        val out = TableEdit(listOf("| A | B |", "| a | b |")).setCell(1, 0, "\u0085new\u0085").lines()
        assertEquals("new", splitRow(out[1])[0])
        assertFalse("no Python space is left in the row", out[1].contains('\u0085'))
    }

    @Test
    fun `the first row is the header with or without a separator, as the desktop draws it`() {
        assertEquals(1, table("| Day | Task |", "| Mon | gym |").headerRows)
        assertEquals(1, table("| Day | Task |", "| --- | --- |", "| Mon | gym |").headerRows)
    }

    @Test
    fun `widths are counted in characters, an emoji one, as the desktop counts them`() {
        val out = formatTable(listOf(listOf("😀", "b"), listOf("abcdefghij", "c")),
                              listOf(listOf(CellAlign.LEFT, CellAlign.LEFT), listOf(CellAlign.LEFT, CellAlign.LEFT)))
        assertEquals("both rows the same characters wide",
                     out[0].codePointCount(0, out[0].length), out[1].codePointCount(0, out[1].length))
    }

    @Test
    fun `a table whose padding would pass the ceiling is left ragged, its cells and alignment kept`() {
        // A cell of 5,000 characters over 50 rows: lined up, 250,000 spaces.
        val rows = listOf(listOf("x".repeat(5_000), "right")) + List(49) { listOf("a", "b") }
        val aligns = List(50) { listOf(CellAlign.LEFT, CellAlign.RIGHT) }
        val out = formatTable(rows, aligns)
        assertTrue("${out.sumOf { it.length }} characters", out.sumOf { it.length } < 6_000)
        assertEquals("| a |  b |", out[1])
        assertEquals(CellAlign.RIGHT, cellAlignments(out[1])[1])
        assertEquals(rows.map { r -> r }, out.map { splitRow(it) })
        // Under the ceiling, every row as wide as the widest, as before.
        val small = formatTable(List(3) { listOf("abc", "d") }, List(3) { listOf(CellAlign.LEFT, CellAlign.LEFT) })
        assertEquals(1, small.map { it.length }.toSet().size)
    }

    @Test
    fun `a merge down from under the header joins the header's cell, not the separator's dashes`() {
        // Read over the whole grid, the "^" took the dashes for the cell above it.
        val t = table("| Day | Task |", "| --- | --- |", "| ^ | gym |")
        assertEquals(CellAt(0, 0), t.swallowedBy[CellAt(1, 0)])
        assertNull(t.rows[1][0])
    }

    @Test
    fun `splitting empties every cell the merge swallowed, the anchor keeps its text`() {
        val merged = TableEdit(grid).setCell(2, 1, "<").lines().let { TableEdit(it).setCell(2, 2, "<").lines() }
        assertTrue(TableEdit(merged).isMerged(2, 0))
        assertFalse(TableEdit(merged).isMerged(3, 0))
        val split = TableEdit(merged).split(2, 2).lines()
        assertEquals("split from a swallowed cell, too", listOf("a", "", ""), splitRow(split[2]))
        assertFalse(TableEdit(split).isMerged(2, 0))
        // Another merge in the same table is left alone.
        val two = TableEdit(merged).setCell(3, 1, "<").lines()
        val one = TableEdit(two).split(2, 0).lines()
        assertEquals(listOf("d", "<", "f"), splitRow(one[3]))
        assertTrue(TableEdit(one).isMerged(3, 0))
    }

    @Test
    fun `a cell's alignment is its padding, and the drawn cell reads it back`() {
        val centred = TableEdit(grid).setAlignment(2, 1, CellAlign.CENTER).lines()
        assertEquals(CellAlign.CENTER, cellAlignments(centred[2])[1])
        assertEquals(CellAlign.CENTER, parseTable(centred).rows[1][1]!!.align)
        assertEquals("the others stay left", CellAlign.LEFT, parseTable(centred).rows[1][0]!!.align)
        val marker = TableEdit(grid).setCell(2, 1, "<").lines()
        assertEquals("a marker's padding says nothing", cellAlignments(marker[2]),
            cellAlignments(TableEdit(marker).setAlignment(2, 1, CellAlign.RIGHT).lines()[2]))
    }

    @Test
    fun `a row above the header becomes the header, the separator staying under the first row`() {
        val lines = TableEdit(grid).insertRowBefore(0).lines()
        assertEquals(5, lines.size)
        assertTrue("still the separator", isSeparatorRow(lines[1]))
        assertEquals(listOf("", "", ""), splitRow(lines[0]))
        assertEquals("the old header is the first data row", listOf("A", "B", "C"), splitRow(lines[2]))
        val below = TableEdit(grid).insertRowBefore(2).lines()
        assertEquals("above a data row, simply above it", listOf("", "", ""), splitRow(below[2]))
        assertTrue(isSeparatorRow(below[1]))
    }

    @Test
    fun `nothing changed is no change to the table's lines`() {
        val untidy = listOf("| a |b|", "|c| d |")
        assertEquals(untidy, TableEdit(untidy).setCell(5, 0, "<").lines())
        assertEquals(listOf("| a | b |"), TableEdit(listOf("| a | b |")).removeRow(0).lines())
    }

    @Test
    fun `a table deleted takes its lines and the break after them`() {
        assertEquals("before\nafter", Editing.deleteLines("before\n| a | b |\n| c | d |\nafter", 1, 2))
        assertEquals("closing the note, the line before keeps its break", "before\n",
            Editing.deleteLines("before\n| a | b |", 1, 1))
        assertEquals("", Editing.deleteLines("| a | b |", 0, 0))
    }

    @Test
    fun `a cell's highlight lies pipe to pipe, and colours the cell as the export does`() {
        val body = "intro\n" + grid.joinToString("\n")
        val (from, to) = Exporting.cellRange(body, 3, 1)!!
        assertEquals(" b ", body.substring(from, to))
        val spans = setStyle(emptyList(), from, to, "highlight", "#fff3b0")
        assertEquals(mapOf((2 to 1) to "#fff3b0"), Exporting.cellHighlights(body, spans, 1, 4))
        val page = Exporting.noteToHtml(body, org.json.JSONArray().put(org.json.JSONObject()
            .put("start", from).put("end", to).put("style", "highlight").put("value", "#fff3b0")))
        // The desktop's own page for this note, byte for byte.
        assertTrue("the export fills the same cell",
            "<td style=\"background-color:#fff3b0;\"><span style=\"background-color:#fff3b0;\">b</span></td>" in page)
        val words = "| milk | bread |"
        val (m0, _) = Exporting.cellRange(words, 0, 0)!!
        assertEquals("a highlight on part of a cell does not fill it", emptyMap<Pair<Int, Int>, String>(),
            Exporting.cellHighlights(words, setStyle(emptyList(), m0 + 1, m0 + 3, "highlight", "#fff3b0"), 0, 0))
        assertNull("no such cell", Exporting.cellRange(body, 3, 5))
        // An empty cell's highlight rides its padding, and still fills it.
        val empty = "| a |   |"
        val (pad0, pad1) = Exporting.cellRange(empty, 0, 1)!!
        assertEquals(mapOf((0 to 1) to "#cdeac0"),
            Exporting.cellHighlights(empty, setStyle(emptyList(), pad0, pad1, "highlight", "#cdeac0"), 0, 0))
    }

    // ---- column widths ----

    @Test
    fun `a separator says each column's width, alignment and hidden mark, as the desktop reads it`() {
        // The desktop's parse_separator over the same lines.
        assertEquals(listOf(TableColumn(null, false, null), TableColumn(CellAlign.CENTER, false, 5),
                            TableColumn(null, true, null), TableColumn(CellAlign.RIGHT, false, 11)),
                     parseSeparator("| --- | :---: | ~ | ----------: |"))
        assertEquals(listOf(TableColumn(CellAlign.LEFT, false, null), TableColumn(null, false, null)),
                     parseSeparator("| :- | -- |"))
        // ...and its make_separator for these columns.
        assertEquals(listOf("---", ":------:", "~", "-----:", ":----"), separatorCells(listOf(
            TableColumn(null, false, null), TableColumn(CellAlign.CENTER, false, 8), TableColumn(null, true),
            TableColumn(CellAlign.RIGHT, false, 6), TableColumn(CellAlign.LEFT, false, 5))))
    }

    @Test
    fun `a column's width changes the separator line alone, and a table without one gets one under its header`() {
        val table = listOf("| Item     | Cost     |", "| -------- | -------: |", "| fuel     |      120 |")
        assertEquals(listOf(table[0], "| ------------ | -------: |", table[2]), setColumnWidth(table, 0, 12))
        assertEquals("three or fewer reads back as no width, so four at least",
                     "| ---- | -------: |", setColumnWidth(table, 0, 2)[1])
        val hidden = hideColumn(table, 1)
        assertEquals(listOf(table[0], "| -------- | ~-------: |", table[2]), hidden)
        assertEquals("a hidden column comes back with the width and side it had (with none, until 2026-12-25)",
                     "| -------- | -------: |", unhideAllColumns(hidden)[1])
        assertEquals("a width set shows the column again", "| -------- | -----: |", setColumnWidth(hidden, 1, 6)[1])
        val bare = listOf("| Item | Cost |", "| fuel | 120 |")
        assertEquals(listOf(bare[0], "| ---- | --- |", bare[1]), autofitColumn(bare, 0))
        assertEquals(listOf(bare[0], "| ---------- | --- |", bare[1]), setColumnWidth(bare, 0, 10))
        val long = listOf("| Item | Cost |", "| --- | --- |", "| a much longer item | 1 |")
        assertEquals("autofit measures the data, never the separator",
                     "| ------------------ | --- |", autofitColumn(long, 0)[1])
        val widened = listOf("| A | B |", "| -------------- | --- |", "| x | y |")
        assertEquals("a column widened by hand fits back to its words, four at least",
                     "| ---- | --- |", autofitColumn(widened, 0)[1])
    }

    @Test
    fun `autofit all fits every shown column in one pass and leaves a hidden one hidden`() {
        val table = listOf("| Item | Cost | Note |", "| -------------- | ~ | --- |", "| a much longer item | 1 | x |")
        assertEquals(listOf(table[0], "| ------------------ | ~ | ---- |", table[2]), autofitAllColumns(table))
        val bare = listOf("| Item | Cost |", "| fuel | 120 |")
        assertEquals("a table without a separator gets one, each column fitted",
                     listOf(bare[0], "| ---- | ---- |", bare[1]), autofitAllColumns(bare))
        assertEquals("fitting all is fitting each, column by column",
                     autofitColumn(autofitColumn(table, 0), 2), autofitAllColumns(table))
    }

    @Test
    fun `fit takes a column's widest line as the grid draws it, not the cell's lines joined`() {
        // The owner, on 1.3.0: Fit left the box wider than its words. A row made
        // taller pads its cells with empty `<br>` lines, and Fit counted them.
        val taller = listOf("| Item | Cost |", "| --- | --- |", "| fuel<br><br> | 120 |")
        assertEquals("\"fuel\" in a taller row, four, not twelve", "| ---- | --- |", autofitColumn(taller, 0)[1])
        val twoLines = listOf("| Item | Cost |", "| --- | --- |", "| Oil change<br>every 10,000 km | 120 |")
        assertEquals("the widest of its lines", "| --------------- | --- |", autofitColumn(twoLines, 0)[1])
        val centred = listOf("| Item | Cost |", "| --- | --- |", "| fuel |  12000  |")
        assertEquals("a centred cell's spaces are not drawn", "| --- | ----- |", autofitColumn(centred, 1)[1])
        val merged = listOf("| Item | Cost |", "| --- | --- |", "| a cell across both columns | < |", "| fuel | 120 |")
        // A cell across both columns: 26 characters, what the other column,
        // drawn 13 wide with its share of them, leaves to hold (2026-12-25:
        // left out until then, Fit made it narrower than its words).
        assertEquals("a cell across columns has the room its words need past the column not fitted",
                     "| ------------- | --- |", autofitColumn(merged, 0)[1])
        val ticked = listOf("| Ok | Task |", "| --- | --- |", "| [x] | fuel |")
        assertEquals("a checkbox and a short word, four, the fewest dashes that are a width",
                     "| ---- | --- |", autofitColumn(ticked, 0)[1])
        for (table in listOf(taller, twoLines, merged, ticked)) {
            assertEquals("all of them fitted as each is: $table",
                         autofitColumn(autofitColumn(table, 0), 1), autofitAllColumns(table))
        }
    }

    @Test
    fun `a separator put in gives no column a width it was not asked for`() {
        // The phone's own tables have none. Put in, it gave every column the
        // padding's count: a long cell, drawn wrapped at the cap, went out on one
        // line the moment the column beside it was made wider.
        val bare = listOf("| Item | Note |", "| fuel | a note far longer than the twenty-six a column grows to |")
        val wider = setColumnWidth(bare, 0, 10)
        assertEquals(listOf(bare[0], "| ---------- | --- |", bare[1]), wider)
        assertEquals("the other column drawn as before", parseTable(bare).drawnChars(1), parseTable(wider).drawnChars(1))
        val hidden = hideColumn(bare, 1)
        assertEquals("| --- | ~ |", hidden[1])
        assertEquals("the column left in sight drawn as before", parseTable(bare).drawnChars(0), parseTable(hidden).drawnChars(0))
    }
}
