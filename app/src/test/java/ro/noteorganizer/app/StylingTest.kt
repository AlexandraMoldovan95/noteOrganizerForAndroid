package ro.noteorganizer.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Span algebra: what a style means where another one already is.
 *
 * Written as "which spans exist afterwards", because that is what lands
 * in the file and what the desktop will read back.
 */
class StylingTest {

    private fun s(start: Int, end: Int, style: String, value: String = "") =
        FormatSpan(start, end, style, value)

    private fun shape(spans: List<FormatSpan>) =
        spans.sortedWith(compareBy({ it.start }, { it.style }))
            .map { "${it.start}-${it.end}:${it.style}${if (it.value.isEmpty()) "" else "=" + it.value}" }

    // ---- the simple cases ----

    @Test
    fun `applying a style to plain text makes one span`() {
        assertEquals(listOf("2-5:bold"), shape(setStyle(emptyList(), 2, 5, "bold")))
    }

    @Test
    fun `applying the same style beside itself makes one span, not two`() {
        val first = setStyle(emptyList(), 0, 5, "bold")
        assertEquals(listOf("0-10:bold"), shape(setStyle(first, 5, 10, "bold")))
    }

    @Test
    fun `an empty selection changes nothing`() {
        val before = listOf(s(0, 5, "bold"))
        assertEquals(before, setStyle(before, 3, 3, "italic"))
        assertEquals(before, toggleStyle(before, 3, 3, "bold"))
    }

    @Test
    fun `bold and italic stored as two spans are read as one, so B takes the bold alone off`() {
        // A desktop file from before its normalize_formatting folded the two.
        val note = notesFrom("""[{"id": 1, "body": "Note it",
            "formatting": [{"start": 0, "end": 4, "style": "bold"}, {"start": 0, "end": 7, "style": "italic"}]}]""").single()
        assertEquals(listOf("0-4:bold_italic", "4-7:italic"), shape(note.formatting))
        assertEquals("the italic stays where the bold goes", listOf("0-7:italic"), shape(toggleStyle(note.formatting, 0, 4, "bold")))
    }

    // ---- removing from the middle ----

    @Test
    fun `clearing the middle of a span leaves the two ends`() {
        val bold = listOf(s(0, 20, "bold"))
        assertEquals(listOf("0-5:bold", "10-20:bold"), shape(clearStyle(bold, 5, 10, "bold")))
    }

    @Test
    fun `clearing the front of a span shortens it`() {
        val bold = listOf(s(0, 20, "bold"))
        assertEquals(listOf("5-20:bold"), shape(clearStyle(bold, 0, 5, "bold")))
    }

    @Test
    fun `clearing all of a span removes it`() {
        assertEquals(emptyList<String>(), shape(clearStyle(listOf(s(0, 20, "bold")), 0, 20, "bold")))
    }

    // ---- the rule the desktop imposes ----

    @Test
    fun `bolding italic text stores bold_italic, not two spans`() {
        // Two Tk tags that both set a font do not compose, so the desktop
        // keeps the combination as one style. Storing "bold" and "italic"
        // separately would make the desktop draw one and lose the other.
        val italic = listOf(s(0, 10, "italic"))
        assertEquals(listOf("0-10:bold_italic"), shape(setStyle(italic, 0, 10, "bold")))
    }

    @Test
    fun `un-bolding bold_italic text leaves it italic`() {
        val both = listOf(s(0, 10, "bold_italic"))
        assertEquals(listOf("0-10:italic"), shape(clearStyle(both, 0, 10, "bold")))
    }

    @Test
    fun `bolding half of an italic run splits it correctly`() {
        val italic = listOf(s(0, 10, "italic"))
        assertEquals(
            listOf("0-5:bold_italic", "5-10:italic"),
            shape(setStyle(italic, 0, 5, "bold")),
        )
    }

    @Test
    fun `a selection that is bold_italic reports as both bold and italic`() {
        val both = listOf(s(0, 10, "bold_italic"))
        val styles = stylesOver(both, 2, 8)
        assertTrue(styles.contains("bold"))
        assertTrue(styles.contains("italic"))
    }

    // ---- groups that do not collide ----

    @Test
    fun `underline and bold live on the same letters happily`() {
        val bold = setStyle(emptyList(), 0, 10, "bold")
        assertEquals(
            listOf("0-10:bold", "0-10:underline"),
            shape(setStyle(bold, 0, 10, "underline")),
        )
    }

    @Test
    fun `a second colour replaces the first rather than stacking`() {
        // Two text colours on one letter is not a thing.
        val red = setStyle(emptyList(), 0, 10, "text_color", "#ff0000")
        assertEquals(
            listOf("0-10:text_color=#0000ff"),
            shape(setStyle(red, 0, 10, "text_color", "#0000ff")),
        )
    }

    @Test
    fun `a colour and a highlight are different groups and coexist`() {
        val colored = setStyle(emptyList(), 0, 5, "text_color", "#ff0000")
        val result = setStyle(colored, 0, 5, "highlight", "#fff3b0")
        assertEquals(
            listOf("0-5:highlight=#fff3b0", "0-5:text_color=#ff0000"),
            shape(result),
        )
    }

    // ---- what a toolbar button does ----

    @Test
    fun `a button turns a style off when the whole selection has it`() {
        val bold = listOf(s(0, 10, "bold"))
        assertEquals(emptyList<String>(), shape(toggleStyle(bold, 0, 10, "bold")))
    }

    @Test
    fun `a button turns it ON when only part of the selection has it`() {
        // Otherwise the user would have to press it twice to make a mixed
        // selection uniformly bold.
        val partly = listOf(s(0, 5, "bold"))
        assertEquals(listOf("0-10:bold"), shape(toggleStyle(partly, 0, 10, "bold")))
    }

    @Test
    fun `asking for a different colour changes it instead of clearing it`() {
        val red = listOf(s(0, 10, "text_color", "#ff0000"))
        assertEquals(
            listOf("0-10:text_color=#0000ff"),
            shape(toggleStyle(red, 0, 10, "text_color", "#0000ff")),
        )
    }

    @Test
    fun `the SAME colour tapped again stays, as the desktop's swatch sets it`() {
        // Tapped again "to be sure", it took the colour away; only ✕ does now.
        val red = listOf(s(0, 10, "text_color", "#ff0000"))
        assertEquals(listOf("0-10:text_color=#ff0000"), shape(toggleStyle(red, 0, 10, "text_color", "#ff0000")))
        val marked = listOf(s(0, 10, "highlight", "#fff3b0"))
        assertEquals(listOf("0-10:highlight=#fff3b0"), shape(toggleStyle(marked, 0, 10, "highlight", "#fff3b0")))
        assertEquals("over half of it, the whole selection takes it",
                     listOf("0-10:text_color=#ff0000"),
                     shape(toggleStyle(listOf(s(0, 5, "text_color", "#ff0000")), 0, 10, "text_color", "#ff0000")))
    }

    // ---- typing, as the desktop's text box styles what is typed ----

    private fun typed(old: String, new: String, caret: Int, spans: List<FormatSpan>, pending: Set<String> = emptySet()) =
        shape(spansAfterTyping(old, new, caret, spans, pending))

    @Test
    fun `a letter deleted beside its twin takes its own style away, as Tk deletes at the cursor`() {
        // Read off the texts, the deletion was found one letter late: the
        // twin kept the deleted letter's bold.
        assertEquals("Backspace after the bold first l of Hello", emptyList<String>(),
                     typed("Hello", "Helo", 2, listOf(s(2, 3, "bold"))))
        assertEquals("Backspace after the first t of tthe: the bold the stays whole", listOf("0-3:bold"),
                     typed("tthe end", "the end", 0, listOf(s(1, 4, "bold"))))
    }

    @Test
    fun `letters typed before a styled word stay plain`() {
        // "Very " typed at a line's start, before a bold "Important".
        assertEquals(listOf("5-14:bold"), typed("Important", "Very Important", 5, listOf(s(0, 9, "bold"))))
    }

    @Test
    fun `letters glued after a styled word wear its styles, up to a space`() {
        val quick = listOf(s(0, 5, "highlight", "#fff3b0"), s(0, 5, "bold"))
        assertEquals("\"ly\" after a highlighted bold \"quick\"",
                     listOf("0-7:bold", "0-7:highlight=#fff3b0"), typed("quick fox", "quickly fox", 7, quick))
        assertEquals("typed with a space, the styles stop at it",
                     listOf("0-7:bold", "0-7:highlight=#fff3b0"), typed("quick", "quicker now", 11, quick))
        assertEquals("a space typed first, nothing follows",
                     listOf("0-5:bold", "0-5:highlight=#fff3b0"), typed("quick", "quick ly", 8, quick))
        assertEquals("after a styled space, nothing follows either",
                     listOf("0-6:bold"), typed("quick ", "quick ly", 8, listOf(s(0, 6, "bold"))))
        assertEquals("its size and face too",
                     listOf("0-7:font_family=Georgia", "0-7:font_size=20"),
                     typed("Title", "Titles!", 7, listOf(s(0, 5, "font_size", "20"), s(0, 5, "font_family", "Georgia"))))
    }

    @Test
    fun `letters typed inside a styled run are inside it, spaces and all`() {
        assertEquals(listOf("0-12:bold"), typed("bold run", "bold new run", 9, listOf(s(0, 8, "bold"))))
    }

    @Test
    fun `typing over a selection takes the selection's styles out first`() {
        // "big" selected inside "a big dog", red on "big" alone, "red" typed over it.
        assertEquals(emptyList<String>(), typed("a big dog", "a red dog", 5, listOf(s(2, 5, "text_color", "#ff0000"))))
        // A bold run reaching past the selection keeps the rest and takes the new word in.
        assertEquals(listOf("0-9:bold"), typed("a big dog", "a red dog", 5, listOf(s(0, 9, "bold"))))
    }

    @Test
    fun `a word the keyboard corrected before a lone cursor keeps what the whole old one wore`() {
        // Gboard replaces the word as the space comes; where its first letter
        // changes ("next" made "Next"), nothing else carried the styles over.
        fun corrected(old: String, new: String, caret: Int, spans: List<FormatSpan>,
                      values: Map<String, String> = emptyMap()) =
            shape(spansAfterTyping(old, new, caret, spans, emptySet(), values, caretOnly = true))
        assertEquals(listOf("2-6:bold"), corrected("a next", "a Next ", 7, listOf(s(2, 6, "bold"))))
        assertEquals("the line's first word capitalised, its colour and highlight kept",
                     listOf("10-14:highlight=#fff3b0", "10-14:text_color=#ff0000"),
                     corrected("Start red\nnext", "Start red\nNext ", 15,
                               listOf(s(10, 14, "text_color", "#ff0000"), s(10, 14, "highlight", "#fff3b0"))))
        assertEquals("the end of a run stays the run's, the space typed after it plain", listOf("0-8:bold"),
                     corrected("red next", "red Next ", 9, listOf(s(0, 8, "bold"))))
        assertEquals("its size too", listOf("2-6:font_size=20"),
                     corrected("a next", "a Next ", 7, listOf(s(2, 6, "font_size", "20"))))
        assertEquals("a style on part of the word only is not spread over the new one", emptyList<String>(),
                     corrected("a next", "a Next ", 7, listOf(s(3, 6, "bold"))))
        // The word was there before the colour was chosen: the keyboard typed
        // it again, so it keeps its own, and the space after it is new.
        assertEquals("a colour waiting goes on what follows the word, not on it",
                     listOf("2-6:text_color=#ff0000", "6-7:text_color=#0000ff"),
                     corrected("a next", "a Next ", 7, listOf(s(2, 6, "text_color", "#ff0000")),
                               mapOf("text_color" to "#0000ff")))
        assertEquals("nor on a plain one", listOf("6-7:text_color=#0000ff"),
                     corrected("a next", "a Next ", 7, emptyList(), mapOf("text_color" to "#0000ff")))
        assertEquals("a colour turned off leaves the word its own", listOf("2-6:text_color=#ff0000"),
                     shape(spansAfterTyping("a next", "a Next ", 7, listOf(s(2, 6, "text_color", "#ff0000")),
                                            caretOnly = true, off = setOf("text_color"))))
        // Over a selection the desktop's rule stands: typed over, the styles go.
        assertEquals(emptyList<String>(), typed("a next", "a Next ", 7, listOf(s(2, 6, "bold"))))
    }

    @Test
    fun `an emoji before the caret counts as one`() {
        assertEquals(listOf("0-4:bold"), typed("😀ab", "😀abc", 4, listOf(s(0, 3, "bold"))))
    }

    @Test
    fun `a pending style goes on everything typed, and nothing else`() {
        assertEquals(listOf("4-7:bold"), typed("say ", "say new", 7, emptyList(), setOf("bold")))
        assertEquals("italic over bold: both", listOf("0-3:bold", "3-5:bold_italic"),
                     typed("abc", "abcde", 5, listOf(s(0, 3, "bold")), setOf("italic")))
        assertEquals(listOf("0-2:strike", "0-2:underline"), typed("", "ok", 2, emptyList(), setOf("underline", "strike")))
        assertEquals("a colour waits only with its value, never among the on/off keys", emptyList<String>(),
                     typed("", "ok", 2, emptyList(), setOf("text_color")))
    }

    @Test
    fun `a colour, highlight, size and face chosen first go on what is typed, the highlight never over a line's end`() {
        // The desktop's pending colours, size and face (_apply_pending_style_to_typed_char),
        // its highlight laid without the newline (_tag_add_no_newline).
        fun chosen(old: String, new: String, caret: Int, values: Map<String, String>,
                   spans: List<FormatSpan> = emptyList()) =
            shape(spansAfterTyping(old, new, caret, spans, emptySet(), values))
        assertEquals(listOf("4-7:text_color=#ff0000"), chosen("say ", "say new", 7, mapOf("text_color" to "#ff0000")))
        assertEquals("a line's end is never highlighted",
                     listOf("0-2:highlight=#fff3b0", "3-5:highlight=#fff3b0"),
                     chosen("", "ab\ncd", 5, mapOf("highlight" to "#fff3b0")))
        assertEquals("a colour runs on over it", listOf("0-5:text_color=#ff0000"),
                     chosen("", "ab\ncd", 5, mapOf("text_color" to "#ff0000")))
        assertEquals(listOf("0-2:font_family=Georgia", "0-2:font_size=20"),
                     chosen("", "ok", 2, mapOf("font_size" to "20", "font_family" to "Georgia")))
        assertEquals("typed inside a red run, the colour chosen replaces it there",
                     listOf("0-2:text_color=#ff0000", "2-4:text_color=#0000ff", "4-6:text_color=#ff0000"),
                     chosen("abcd", "abXYcd", 4, mapOf("text_color" to "#0000ff"), listOf(s(0, 4, "text_color", "#ff0000"))))
        assertEquals("an empty value, or a style that takes none, is nothing", emptyList<String>(),
                     chosen("", "ok", 2, mapOf("text_color" to "", "bold" to "x")))
    }

    @Test
    fun `a style turned off with nothing selected stays off what is typed next, glued on or inside its run`() {
        // The owner's report on 1.2.0: ✕ in the colours, mid-word, and the
        // next letters were red still, until a space (ISSUES_LOG, "An off
        // the next letter missed").
        fun off(old: String, new: String, caret: Int, spans: List<FormatSpan>, styles: Set<String>,
                pending: Set<String> = emptySet(), values: Map<String, String> = emptyMap()) =
            shape(spansAfterTyping(old, new, caret, spans, pending, values, off = styles))
        val red = listOf(s(0, 2, "text_color", "#ff0000"))
        assertEquals("glued on the red letters, the colour turned off", listOf("0-2:text_color=#ff0000"),
                     off("ab", "abcd", 4, red, setOf("text_color")))
        assertEquals("the highlight too", listOf("0-2:highlight=#fff3b0"),
                     off("ab", "abcd", 4, listOf(s(0, 2, "highlight", "#fff3b0")), setOf("highlight")))
        assertEquals("inside a red run, the letters typed are out of it",
                     listOf("0-2:text_color=#ff0000", "4-6:text_color=#ff0000"),
                     off("abcd", "abXYcd", 4, listOf(s(0, 4, "text_color", "#ff0000")), setOf("text_color")))
        assertEquals("bold off on a bold-italic word leaves the new letters italic",
                     listOf("0-2:bold_italic", "2-4:italic"),
                     off("ab", "abcd", 4, listOf(s(0, 2, "bold_italic")), setOf("bold")))
        assertEquals("underline and strike", listOf("0-2:strike", "0-2:underline"),
                     off("ab", "abcd", 4, listOf(s(0, 2, "underline"), s(0, 2, "strike")), setOf("underline", "strike")))
        assertEquals("its size and face", listOf("0-2:font_family=Georgia", "0-2:font_size=20"),
                     off("ab", "abcd", 4, listOf(s(0, 2, "font_size", "20"), s(0, 2, "font_family", "Georgia")),
                         setOf("font_size", "font_family")))
        assertEquals("only the style turned off: the bold beside it goes on",
                     listOf("0-4:bold", "0-2:text_color=#ff0000"),
                     off("ab", "abcd", 4, red + s(0, 2, "bold"), setOf("text_color")))
        assertEquals("a letter typed before the word is untouched, as it was", listOf("1-3:text_color=#ff0000"),
                     off("ab", "xab", 1, red, setOf("text_color")))
    }

    @Test
    fun `a change that only takes letters away moves styles as before`() {
        assertEquals(listOf("0-3:bold"), typed("abcdef", "abcef", 3, listOf(s(0, 3, "bold"))))
    }

    // ---- what a button should look like ----

    @Test
    fun `a style counts as on only when it covers the whole selection`() {
        val half = listOf(s(0, 5, "bold"))
        assertTrue(stylesOver(half, 0, 5).contains("bold"))
        assertFalse(stylesOver(half, 0, 10).contains("bold"))
    }

    @Test
    fun `two touching spans of the same style cover the range between them`() {
        val split = listOf(s(0, 5, "bold"), s(5, 10, "bold"))
        assertTrue(stylesOver(split, 2, 8).contains("bold"))
    }

    @Test
    fun `a gap between two spans means the style is not on`() {
        val gapped = listOf(s(0, 4, "bold"), s(6, 10, "bold"))
        assertFalse(stylesOver(gapped, 0, 10).contains("bold"))
    }

    // ---- the other direction of the offset conversion ----

    @Test
    fun `a text field's UTF-16 position becomes the stored code-point one`() {
        // "a", an emoji, "b": the field says the b is at 3, the file calls
        // it 2. Applying a style at 3 would put it one character late.
        val text = "a👣b"
        val map = codePointOffsets(text, listOf(0, 1, 3, 4))
        assertEquals(0, map[0])
        assertEquals(1, map[1])
        assertEquals(2, map[3])
        assertEquals(3, map[4])
    }

    @Test
    fun `the two conversions are inverses of each other`() {
        val text = "👣 ab👣c"
        val forward = utf16Offsets(text, (0..codePointsOf(text).size).toList())
        for ((codePoint, utf16) in forward) {
            assertEquals(codePoint, codePointOffsets(text, listOf(utf16))[utf16])
        }
    }

    @Test
    fun `plain text needs no conversion either way`() {
        assertEquals(mapOf(0 to 0, 4 to 4), codePointOffsets("abcdef", listOf(0, 4)))
    }

    // ---- what the size box says: _uniform_font_in_selection ----

    @Test
    fun `the size box says the size that covers the whole selection`() {
        val spans = listOf(FormatSpan(0, 5, "font_size", "14"), FormatSpan(5, 10, "font_size", "14"))
        assertEquals("14", uniformValue(spans, 2, 8, "font_size"))
    }

    @Test
    fun `a mix of sizes, or a part with none, is no one size`() {
        val mixed = listOf(FormatSpan(0, 5, "font_size", "14"), FormatSpan(5, 10, "font_size", "20"))
        assertEquals(null, uniformValue(mixed, 2, 8, "font_size"))
        val partly = listOf(FormatSpan(0, 5, "font_size", "14"))
        assertEquals(null, uniformValue(partly, 2, 8, "font_size"))
        assertEquals(null, uniformValue(emptyList(), 0, 3, "font_size"))
        // Another style's value is not a size.
        assertEquals(null, uniformValue(listOf(FormatSpan(0, 5, "font_family", "Georgia")), 0, 5, "font_size"))
        assertEquals("Georgia", uniformValue(listOf(FormatSpan(0, 5, "font_family", "Georgia")), 0, 5, "font_family"))
    }
}
