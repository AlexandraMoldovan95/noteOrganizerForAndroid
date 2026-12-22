package ro.noteorganizer.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ro.noteorganizer.app.ui.theme.LocalPalette

/** The places the guide points at, by the names they are kept under ([AppState.guideTargets]). */
object GuidePlace {
    const val NEW_NOTE = "new_note"
    const val SEARCH = "search"
    const val SETTINGS = "tab_settings"
    const val MENU = "note_menu"
    const val FORMAT = "format_bar"
    const val MONTH = "calendar_month"
}

/** The list's three boxes, in [Guide.Step]'s order: where each points, and what it says. */
private val LIST_BOXES = listOf(
    GuidePlace.NEW_NOTE to R.string.guide_new_note,
    GuidePlace.SEARCH to R.string.guide_search,
    GuidePlace.SETTINGS to R.string.guide_settings,
)

/** This place, for the guide to point at while it is laid out; dropped as it leaves. */
@Composable
fun Modifier.guideTarget(state: AppState, place: String): Modifier {
    DisposableEffect(place) { onDispose { state.guideTargets.remove(place) } }
    return onGloballyPositioned { layout ->
        val bounds = layout.boundsInRoot()
        if (state.guideTargets[place] != bounds) state.guideTargets[place] = bounds
    }
}

/** One box of the guide: where it points, its words, and its number among its stage's; no stage for the Calendar's. */
data class GuideBox(val stage: Guide.Stage?, val place: String, val words: Int, val number: Int, val of: Int)

/**
 * The box due now, or null: the list's while the list shows and nothing is
 * selected, a note's ≡ while a note is open, the format bar's while the bar
 * is there, the Calendar's while its month shows once the list's are done --
 * each only once its place is laid out, so none points at nothing.
 */
fun guideBox(state: AppState, listShown: Boolean, noteShown: Boolean, calendarShown: Boolean): GuideBox? {
    val stage = Guide.stage(state.settings)
    val box = if (calendarShown && stage != Guide.Stage.LIST && Guide.calendarWaits(state.settings)) {
        GuideBox(null, GuidePlace.MONTH, R.string.guide_calendar, 1, 1)
    } else when (stage) {
        null -> null
        Guide.Stage.LIST -> if (!listShown || state.listSelecting) null else {
            val at = state.guideStep.coerceIn(0, LIST_BOXES.size - 1)
            GuideBox(stage, LIST_BOXES[at].first, LIST_BOXES[at].second, at + 1, LIST_BOXES.size)
        }
        Guide.Stage.NOTE -> if (!noteShown) null else GuideBox(stage, GuidePlace.MENU, R.string.guide_menu, 1, 1)
        Guide.Stage.FORMAT -> GuideBox(stage, GuidePlace.FORMAT, R.string.guide_format, 1, 1)
    }
    return box?.takeIf { it.place in state.guideTargets }
}

/**
 * The guide over the whole window: the window dimmed but for the place the
 * box points at, ringed, and the box beside it, where it covers nothing it
 * points at. Taps elsewhere do nothing; Back skips the guide, as Skip does.
 */
@Composable
fun GuideLayer(state: AppState, box: GuideBox) {
    val target = state.guideTargets[box.place] ?: return
    val palette = LocalPalette.current
    val density = LocalDensity.current
    fun finish(value: String) {
        state.guideStep = 0
        state.putSetting(Guide.PHONE_GUIDE, value)
    }
    // Skip and Back end the whole guide, the Calendar's box with it.
    fun skip() {
        finish(Guide.DONE)
        state.putSetting(Guide.PHONE_GUIDE_CALENDAR, false)
    }
    BackHandler { skip() }
    val ring = with(density) { 6.dp.toPx() }
    val line = with(density) { 2.dp.toPx() }
    val top = WindowInsets.safeDrawing.getTop(density)
    val bottom = WindowInsets.safeDrawing.getBottom(density)
    Layout(
        modifier = Modifier
            .fillMaxSize()
            // Every touch is the guide's: a tap meant for a box's button that
            // missed it pressed nothing underneath.
            .pointerInput(Unit) {
                awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
            },
        content = {
            Canvas(Modifier.fillMaxSize().graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                       .clearAndSetSemantics { }) {
                drawRect(Color.Black.copy(alpha = 0.55f))
                // Inside the window: around ≡ in the corner the ring ran off its edge.
                val hole = target.inflate(ring).intersect(Rect(line, line, size.width - line, size.height - line))
                drawRoundRect(Color.Black, hole.topLeft, hole.size, CornerRadius(ring * 2), blendMode = BlendMode.Clear)
                drawRoundRect(palette.accent, hole.topLeft, hole.size, CornerRadius(ring * 2), style = Stroke(line))
            }
            GuideCard(box, onSkip = { skip() }, onNext = {
                when {
                    box.number < box.of -> state.guideStep = box.number
                    box.stage == null -> state.putSetting(Guide.PHONE_GUIDE_CALENDAR, false)
                    else -> finish(Guide.after(box.stage))
                }
            })
        },
    ) { measurables, constraints ->
        val canvas = measurables[0].measure(constraints)
        val margin = 16.dp.roundToPx()
        val width = minOf(constraints.maxWidth - 2 * margin, 360.dp.roundToPx())
        val card = measurables[1].measure(Constraints(maxWidth = width))
        layout(constraints.maxWidth, constraints.maxHeight) {
            canvas.place(0, 0)
            val (x, y) = cardAt(target, card.width, card.height, constraints.maxWidth, constraints.maxHeight,
                                margin, 14.dp.roundToPx(), ring.toInt(), top, bottom)
            card.place(x, y)
        }
    }
}

/**
 * Where a box of [width] by [height] stands beside [target], a gap past the
 * ring: below it or above it, its middle in line with the target's, where it
 * fits; else to its right or left, as beside a turned phone's rail at the
 * largest letters, where above and below it covered the Calendar; else on
 * the roomier side. Always inside the window's safe edges.
 */
fun cardAt(target: Rect, width: Int, height: Int, windowWidth: Int, windowHeight: Int,
           margin: Int, gap: Int, ring: Int, safeTop: Int, safeBottom: Int): Pair<Int, Int> {
    val above = target.top - ring - gap - safeTop
    val below = windowHeight - safeBottom - (target.bottom + ring + gap)
    val right = windowWidth - margin - (target.right + ring + gap)
    val left = target.left - ring - gap - margin
    val inLineX = (target.center.x - width / 2f).toInt()
    val inLineY = (target.center.y - height / 2f).toInt()
    val underIt = target.bottom.toInt() + ring + gap
    val overIt = target.top.toInt() - ring - gap - height
    val (x, y) = when {
        below >= height -> inLineX to underIt
        above >= height -> inLineX to overIt
        right >= width -> target.right.toInt() + ring + gap to inLineY
        left >= width -> target.left.toInt() - ring - gap - width to inLineY
        below >= above -> inLineX to underIt
        else -> inLineX to overIt
    }
    return x.coerceIn(margin, maxOf(margin, windowWidth - margin - width)) to
        y.coerceIn(safeTop, maxOf(safeTop, windowHeight - safeBottom - height))
}

/** The box itself: its words, its number among its stage's, and its buttons. */
@Composable
private fun GuideCard(box: GuideBox, onSkip: () -> Unit, onNext: () -> Unit) {
    val palette = LocalPalette.current
    val said = stringResource(R.string.guide_said)
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .background(palette.card, shape)
            .border(1.dp, palette.hairline, shape)
            .padding(16.dp)
            .semantics { paneTitle = said },
    ) {
        Text(stringResource(box.words), color = palette.text, fontSize = 15.sp)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End,
            modifier = Modifier.align(Alignment.End)) {
            if (box.of > 1) {
                Text(stringResource(R.string.guide_counter, box.number, box.of), color = palette.subtext, fontSize = 13.sp)
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = onSkip) { Text(stringResource(R.string.guide_skip), color = palette.subtext) }
            }
            Button(onClick = onNext,
                   colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent)) {
                Text(stringResource(when {
                    box.of == 1 -> R.string.guide_got_it
                    box.number < box.of -> R.string.guide_next
                    else -> R.string.guide_done
                }))
            }
        }
    }
}
