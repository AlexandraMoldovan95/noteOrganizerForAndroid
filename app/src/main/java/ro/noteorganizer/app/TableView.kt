package ro.noteorganizer.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ro.noteorganizer.app.ui.theme.LocalPalette

/*
 * A table, drawn as a grid.
 *
 * **Monospaced on purpose.** Column widths come out of the parser counted
 * in CHARACTERS, exactly as the desktop counts them, and a fixed-advance
 * font turns that count into a width with no measuring pass and no
 * guessing. It also happens to be the right look for a table of figures.
 *
 * A wide table scrolls sideways rather than squeezing: a real notebook has
 * tables twenty columns across, and twenty columns crushed into a phone's
 * width is not a table, it is a smear.
 */

/** The size the cells' text is drawn at -- in sp, so it grows with the phone's text size. */
private val CELL_TEXT = 13.sp

/**
 * One character of the cells' face, MEASURED at the size it is drawn.
 * It was a number in dp, fixed: right while the phone's text size was
 * 100%, and short of the letters at 115%, which grow in sp while dp do
 * not -- every cell then wrapped its last letter onto a second line
 * ("g / g"), found on a real phone. Measured, the width and the letters
 * cannot disagree. Bold too, for the header row, and the wider of the two.
 */
@Composable
private fun charWidth(): androidx.compose.ui.unit.Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(measurer, density) {
        val sample = "0".repeat(20)
        val widest = listOf(FontWeight.Normal, FontWeight.Bold).maxOf { weight ->
            measurer.measure(sample, TextStyle(fontSize = CELL_TEXT, fontFamily = FontFamily.Monospace,
                                               fontWeight = weight), softWrap = false).size.width
        }
        with(density) { (widest / 20f).toDp() }
    }
}

/**
 * What a cell adds to its text's width: its padding (12), the grid line
 * inside it (1), and one more so a measured fraction of a pixel never
 * tips the last letter onto a second line.
 */
private val CELL_EXTRA = 14.dp

/**
 * The whole characters a line between two columns adds to a cell merged
 * across them -- the [CELL_EXTRA] of each column after its first: room
 * its words have already, which Fit and the drawn widths count
 * ([roomyChars]); left out, Fit made it wider than its words.
 */
@Composable
fun cellGapChars(): Int = (CELL_EXTRA / charWidth()).toInt()

/** A cell's padding above and below its words. */
private val CELL_PAD_V = 5.dp

/** What a row adds to its lines: the padding above and below them, and the grid line under it. */
private val ROW_EXTRA = CELL_PAD_V * 2 + 1.dp

/**
 * The chosen cell: its table, by the body line the table starts on, and the
 * cell. A tap chooses it, framed with its edges' handles and the table's bar,
 * the keyboard down; [writing] once it is tapped again, its field open. A
 * choice that raised the keyboard put it in the way of every resize (the
 * owner, on 1.3.0).
 */
data class ActiveCell(val firstLine: Int, val at: CellAt, val writing: Boolean = false)

/**
 * [found] are the cells the find bar matched, [current] the one it is on,
 * outlined as the desktop boxes it, and [reveal] counts the requests to
 * scroll it into sight, sideways too. [place] is where the table sits --
 * left, centred or right -- and [highlights] the cells a highlight covers.
 * [active] is the chosen cell, outlined, drawn by [editor] while written in
 * (told the lines it is drawn on), unless a checkbox a tap ticks.
 */
@Composable
fun TableView(
    table: TableBlock,
    modifier: Modifier = Modifier,
    editing: Boolean = false,
    onCellTap: ((CellAt) -> Unit)? = null,
    found: Set<CellAt> = emptySet(),
    current: CellAt? = null,
    reveal: Int = 0,
    place: String = "left",
    highlights: Map<CellAt, Color> = emptyMap(),
    active: CellAt? = null,
    editor: (@Composable (style: TextStyle, lines: Int) -> Unit)? = null,
    onResizeColumn: ((column: Int, chars: Int) -> Unit)? = null,
    onResizeRow: ((row: Int, lines: Int) -> Unit)? = null,
    onResizeStart: (() -> Unit)? = null,
) {
    if (table.rows.isEmpty() || table.columns.isEmpty()) return

    // A drag on the chosen cell's edge: the column and the pixels the finger
    // has gone; the row, its lines drawn when the drag began, and the pixels.
    // Drawn at once, as it will be written when the finger lifts.
    val density = LocalDensity.current
    var widthDrag by remember { mutableStateOf<Pair<Int, Float>?>(null) }
    var heightDrag by remember { mutableStateOf<Triple<Int, Int, Float>?>(null) }
    val rowHeights = remember { mutableStateMapOf<Int, Int>() }
    val linePx = cellLinePx()

    // A width set by hand -- the separator's dashes, more than three -- is the
    // column's width exactly, as on the desktop, its words cut with "…"; a plain
    // "---" sets none, and the column takes what it holds ([TableBlock.drawnChars]).
    val unit = charWidth()
    // A cell merged across columns has room for its words in those it spans ([roomyChars]).
    val gap = cellGapChars()
    val chars = remember(table, gap) { table.roomyChars(gap) }
    val widths = table.charWidths.indices.map { i ->
        val drawn = unit * chars.getOrElse(i) { table.drawnChars(i) }.coerceAtLeast(1)
        val dragged = widthDrag?.takeIf { it.first == i }?.second ?: 0f
        if (dragged == 0f) drawn else maxOf(unit, drawn + with(density) { dragged.toDp() })
    }

    // The theme's own colours: the grid lines are the hairline showing
    // through, the header row the accent's tint.
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = when (place) {
            "center" -> Alignment.TopCenter
            "right" -> Alignment.TopEnd
            else -> Alignment.TopStart
        },
    ) {
    Column(
        modifier = Modifier
            .horizontalScroll(rememberScrollState())
            .background(LocalPalette.current.hairline)
    ) {
        table.rows.forEachIndexed { r, row ->
            val isHeader = r < table.headerRows
            // A row whose cell is merged down draws over the rows under it, and
            // takes their taps there ([reachDown]); an earlier one over a later.
            val mergesDown = row.indices.any { row[it] != null && table.mergedDown(CellAt(r, it)) }
            // The row's lines, as the file holds them: a row made taller keeps
            // empty lines in a cell, which a cut cell's words may wrap into.
            val rowLines = table.rowLines(r)
            // Dragged, the row is drawn on the lines it will be written with,
            // up or down as the finger goes ([rowLinesDragged]).
            val drag = heightDrag?.takeIf { it.first == r }
            val dragged = drag?.third
            val shown = if (drag == null) rowLines else rowLinesDragged(drag.second, drag.third, linePx, table.rowFloor(r))
            Row(modifier = Modifier
                .zIndex(if (mergesDown) (table.rows.size - r).toFloat() else 0f)
                .height(IntrinsicSize.Min)
                .onSizeChanged { rowHeights[r] = it.height }) {
                var c = 0
                while (c < row.size) {
                    val column = table.columns.getOrNull(c)
                    // A merged cell its first column hidden is drawn on its others,
                    // its words with it: skipped with the column, they were gone.
                    val spanned = row[c]?.colSpan ?: 1
                    if (column?.hidden == true &&
                        (c until minOf(c + spanned, row.size)).all { table.columns.getOrNull(it)?.hidden == true }) {
                        c += 1
                        continue
                    }
                    val cell = row[c]
                    // A merged cell is as wide as the cells it swallows, each
                    // with the whole CELL_EXTRA it adds to its text: counting the
                    // line alone drew it short, the grid showing at its right.
                    fun spanOf(until: Int): androidx.compose.ui.unit.Dp {
                        var span = 0.dp
                        var counted = 0
                        for (i in c until until) {
                            if (table.columns.getOrNull(i)?.hidden == true) continue
                            span += widths.getOrElse(i) { unit }
                            counted += 1
                        }
                        return if (counted > 1) span + CELL_EXTRA * (counted - 1) else span
                    }
                    if (cell == null) {
                        // Swallowed from above: drawn in the merged cell's colour, over
                        // the line between them, as wide as the merge, it reads as one
                        // cell with it (apart, a merge looked undone); a tap chooses it.
                        val anchor = table.swallowedBy[CellAt(r, c)]
                        var last = c + 1
                        while (last < row.size && row[last] == null && table.swallowedBy[CellAt(r, last)] == anchor) last++
                        CellBox(null, spanOf(last), null, anchor != null && anchor.row < table.headerRows, editing,
                                fill = anchor?.let { highlights[it] }, joinsAbove = anchor != null) {
                            anchor?.let { onCellTap?.invoke(it) }
                        }
                        c = last
                        continue
                    }
                    val here = CellAt(r, c)
                    val last = minOf(c + cell.colSpan, row.size)
                    val span = spanOf(last)
                    // The cell's own padding says where its words sit, as on the
                    // desktop; the separator's colons only travel with it (read, a
                    // ":---:" column drew centred here and left everywhere else).
                    val align = cell.align
                    val writing = here == active && cell.checked == null && editor != null
                    // The chosen cell's edges: its last column's width, the height of the
                    // row its bottom edge is on -- merged down, the last row it covers --
                    // and none on a row with no cell of its own (ISSUES_LOG "A merged cell that was still two").
                    val edge = last - 1
                    val bottom = table.bottomRowOf(here)
                    val resizing = here == active && onResizeColumn != null && onResizeRow != null
                    val widthGrip = if (!resizing) null else EdgeDrag(
                        start = { onResizeStart?.invoke(); widthDrag = edge to 0f },
                        moved = { px -> widthDrag = edge to px },
                        done = {
                            val px = widthDrag?.second ?: 0f
                            widthDrag = null
                            val unitPx = with(density) { unit.toPx() }
                            // From the width drawn, a merged cell's room in it: from the
                            // column's own, the drag let go of drew it narrower.
                            val now = chars.getOrElse(edge) { table.drawnChars(edge) }
                            val written = now + (px / unitPx).roundToInt()
                            if (written != now) onResizeColumn?.invoke(edge, written.coerceAtLeast(1))
                        },
                    )
                    val heightGrip = if (!resizing || table.rowOwnCells(bottom).isEmpty()) null else EdgeDrag(
                        start = {
                            // From the row under the finger, before its field closes ([rowLinesDrawn]).
                            val drawn = rowLinesDrawn(table.rowLines(bottom), (rowHeights[bottom] ?: 0).toFloat(),
                                                      with(density) { ROW_EXTRA.toPx() }, linePx)
                            onResizeStart?.invoke()
                            heightDrag = Triple(bottom, drawn, 0f)
                        },
                        moved = { px -> heightDrag = heightDrag?.copy(third = px) },
                        done = {
                            val drag = heightDrag
                            heightDrag = null
                            // Written as it was drawn when the finger lifted: nothing moves after.
                            val lines = table.rowLines(bottom)
                            val want = if (drag == null) lines
                                       else rowLinesDragged(drag.second, drag.third, linePx, table.rowFloor(bottom))
                            if (want != lines) onResizeRow?.invoke(bottom, want)
                        },
                    )
                    // Merged down, one box over the rows it covers, as the desktop draws
                    // one cell over them ([reachDown]): its words in their middle.
                    val below = (r + 1..bottom).toList()
                    val covered = below.sumOf { rowHeights[it] ?: 0 }
                    // Cut to its column, its words wrap into the lines its row was
                    // made taller by ([unfoldInto]); merged down, it keeps its own.
                    val cut = column?.width != null
                    val unfold = if (below.isEmpty()) unfoldInto(cell.lines, shown, cut && cell.checked == null) else 0
                    // While its row is dragged, every other cell is drawn as tall as the row will be.
                    val tall = if (dragged != null && below.isEmpty() && unfold == 0) shown else 0
                    CellBox(cell, span, align, isHeader, editing,
                            found = here in found, current = here == current || here == active, reveal = reveal,
                            fill = highlights[here], clip = cut, unfold = unfold, tall = tall, mergedDown = below.isNotEmpty(),
                            editor = if (writing) editor else null,
                            reach = with(density) { covered.toDp() },
                            widthGrip = widthGrip, heightGrip = heightGrip) {
                        onCellTap?.invoke(here)
                    }
                    c = last
                }
            }
        }
    }
    }
}

@Composable
private fun CellBox(
    cell: TableCell?,
    width: androidx.compose.ui.unit.Dp,
    align: CellAlign?,
    isHeader: Boolean,
    editing: Boolean = false,
    found: Boolean = false,
    current: Boolean = false,
    reveal: Int = 0,
    fill: Color? = null,
    clip: Boolean = false,
    unfold: Int = 0,
    tall: Int = 0,
    mergedDown: Boolean = false,
    editor: (@Composable (style: TextStyle, lines: Int) -> Unit)? = null,
    joinsAbove: Boolean = false,
    reach: androidx.compose.ui.unit.Dp = 0.dp,
    widthGrip: EdgeDrag? = null,
    heightGrip: EdgeDrag? = null,
    onTap: (() -> Unit)? = null,
) {
    val palette = LocalPalette.current
    val ground = when {
        found -> findAllColour(palette)
        fill != null -> fill
        isHeader -> palette.calendarHasNotes
        else -> palette.card
    }
    val requester = remember { BringIntoViewRequester() }
    if (current) {
        LaunchedEffect(reveal, editor != null) { requester.bringIntoView() }
    }
    // Over the theme's text style, as a Text's own parameters are: built
    // from nothing, it lost the theme's line height, and a bold header row
    // and a plain one each took their own face's -- rows of two heights.
    val style = LocalTextStyle.current.merge(
        color = palette.text,
        fontSize = CELL_TEXT,
        fontFamily = FontFamily.Monospace,
        fontWeight = if (isHeader) FontWeight.Bold else FontWeight.Normal,
        textAlign = when (align) {
            CellAlign.CENTER -> TextAlign.Center
            CellAlign.RIGHT -> TextAlign.End
            else -> TextAlign.Start
        },
    )
    Box(
        modifier = Modifier
            .then(if (reach > 0.dp) Modifier.reachDown(reach) else Modifier)
            .width(width + CELL_EXTRA)
            .fillMaxHeight()
            // The 1dp gap is not a border: the grid's own background shows
            // through it, which is one drawn rectangle instead of four
            // lines per cell.
            .padding(end = 1.dp, bottom = 1.dp)
            .bringIntoViewRequester(requester)
            .then(
                // Part of the cell above it: the line between them painted over.
                if (joinsAbove) Modifier.drawBehind {
                    drawRect(ground, topLeft = Offset(0f, -1.dp.toPx()), size = Size(size.width, 1.dp.toPx()))
                } else Modifier
            )
            .background(ground)
            .then(if (current) Modifier.drawWithContent {
                drawContent()
                // Merged down, round the rows the cell covers too, its box laid over them
                // ([reachDown]): round its own row alone, the merge looked undone (a tester).
                val line = 2.dp.toPx()
                drawRect(palette.accent, topLeft = Offset(line / 2, line / 2),
                         size = Size(size.width - line, size.height - line), style = Stroke(line))
            } else Modifier)
            .then(
                // The cell being written in takes its taps itself: a tap there
                // moves the cursor, it does not choose the cell again.
                if (editing && onTap != null && editor == null) Modifier.clickable { onTap() } else Modifier
            ),
    ) {
        Box(
            Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = CELL_PAD_V),
            contentAlignment = when (align) {
                CellAlign.CENTER -> Alignment.Center
                CellAlign.RIGHT -> Alignment.CenterEnd
                else -> Alignment.CenterStart
            },
        ) {
            if (cell == null) return@Box
            // Merged down, its words alone: the empty lines at their end are a
            // row's height, and the rows it covers are its height now ([rowLines]).
            val drawn = if (mergedDown) ownLines(cell.lines) else cell.lines
            // The lines the cell is drawn on: written in, its field takes as
            // many, its words where they are drawn; centred in a taller cell,
            // they moved when the cell was left (the owner, on 1.3.0).
            val lines = maxOf(unfold, tall).takeIf { it > 0 } ?: drawn.size
            if (editor != null) {
                editor(style, lines)
                return@Box
            }
            Text(
                // A checkbox is a control, so it is drawn as one rather than as
                // the three characters that spell it in the file.
                text = when (cell.checked) {
                    true -> "☑"
                    false -> "☐"
                    null -> (if (unfold > 0 || tall > 0) ownLines(cell.lines) else drawn).joinToString("\n")
                },
                style = style,
                // A column narrowed by hand cuts its words short rather than
                // growing taller, as the desktop's does -- unless its row was
                // made taller: then they wrap into its lines, the row's height.
                softWrap = !clip || unfold > 0,
                maxLines = if (unfold > 0) unfold else Int.MAX_VALUE,
                minLines = maxOf(unfold, tall, 1),
                overflow = if (clip) androidx.compose.ui.text.style.TextOverflow.Ellipsis
                           else androidx.compose.ui.text.style.TextOverflow.Clip,
            )
        }
        // The chosen cell's edges, to drag: its column wider or narrower
        // from the right, its row taller or shorter from below -- the lines
        // a desktop drags, made a finger's size; merged down, the whole cell's.
        widthGrip?.let { Grip(it, across = false, label = stringResource(R.string.tb_grip_width),
                              modifier = Modifier.align(Alignment.CenterEnd)) }
        heightGrip?.let { Grip(it, across = true, label = stringResource(R.string.tb_grip_height),
                               modifier = Modifier.align(Alignment.BottomCenter)) }
    }
}

/**
 * Laid out [reach] taller than its row, down over the rows a cell merged
 * down covers, its row's own height reported: one box, so its ground, frame,
 * handles and taps are the whole cell's. Painted row by row, the line between
 * them showed through and the bottom handle sat on it (ISSUES_LOG "A merged
 * cell that was still two"). Asked its height for its row ([IntrinsicSize.Min]),
 * it answers with its own.
 */
private fun Modifier.reachDown(reach: androidx.compose.ui.unit.Dp): Modifier = layout { measurable, constraints ->
    if (!constraints.hasBoundedHeight) {
        val own = measurable.measure(constraints)
        return@layout layout(own.width, own.height) { own.place(0, 0) }
    }
    val tall = constraints.maxHeight + reach.roundToPx()
    val box = measurable.measure(constraints.copy(minHeight = tall, maxHeight = tall))
    layout(box.width, constraints.maxHeight) { box.place(0, 0) }
}

/**
 * A drag on one of the chosen cell's edges: [moved] with the pixels the
 * finger has gone since it took the edge, [done] when it lifts.
 */
private class EdgeDrag(val start: () -> Unit, val moved: (Float) -> Unit, val done: () -> Unit)

/**
 * A handle on an edge of the chosen cell: a bar in the accent on a finger's
 * touch area. [across] is the bottom edge's, dragged up and down; else the
 * right edge's. The drag is its own, so neither table nor note scrolls under
 * it. The finger is read on the screen, not in the handle, which moves with
 * its edge: in it, a field closing under the finger counted as the drag.
 */
@Composable
private fun Grip(drag: EdgeDrag, across: Boolean, label: String, modifier: Modifier) {
    val palette = LocalPalette.current
    val now by rememberUpdatedState(drag)
    var origin by remember { mutableStateOf(Offset.Zero) }
    var from by remember { mutableFloatStateOf(0f) }
    fun onScreen(at: Offset) = if (across) origin.y + at.y else origin.x + at.x
    Box(
        modifier
            // The right edge's as tall as its cell, no taller: 48 dp of it made a row of one line taller once chosen.
            .then(if (across) Modifier.size(48.dp, 24.dp) else Modifier.width(24.dp).fillMaxHeight())
            .semantics { contentDescription = label }
            .onGloballyPositioned { origin = it.positionInWindow() }
            .pointerInput(across) {
                val begin = { at: Offset -> from = onScreen(at); now.start() }
                if (across) {
                    detectVerticalDragGestures(onDragStart = begin, onDragEnd = { now.done() },
                                               onDragCancel = { now.done() }) { change, _ ->
                        change.consume()
                        now.moved(onScreen(change.position) - from)
                    }
                } else {
                    detectHorizontalDragGestures(onDragStart = begin, onDragEnd = { now.done() },
                                                 onDragCancel = { now.done() }) { change, _ ->
                        change.consume()
                        now.moved(onScreen(change.position) - from)
                    }
                }
            },
        contentAlignment = if (across) Alignment.BottomCenter else Alignment.CenterEnd,
    ) {
        // In the cell's padding, by its frame: farther in, the bar lay over the
        // last letter of a column fitted to its words.
        Box(Modifier.padding(bottom = if (across) 1.dp else 0.dp, end = if (across) 0.dp else 2.dp)
            .size(if (across) 20.dp else 4.dp, if (across) 4.dp else 18.dp)
            .clip(RoundedCornerShape(2.dp)).background(palette.accent))
    }
}

/** One line of the cells' text, measured: how far a row's edge goes for a line more or less. */
@Composable
private fun cellLinePx(): Float {
    val measurer = rememberTextMeasurer()
    val style = LocalTextStyle.current.merge(fontSize = CELL_TEXT, fontFamily = FontFamily.Monospace)
    return remember(measurer, style) {
        val two = measurer.measure("0\n0", style).size.height
        val one = measurer.measure("0", style).size.height
        (two - one).toFloat().coerceAtLeast(1f)
    }
}
