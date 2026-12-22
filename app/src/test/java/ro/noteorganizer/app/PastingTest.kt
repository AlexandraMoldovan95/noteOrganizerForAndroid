package ro.noteorganizer.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

/**
 * Pasting with formatting. A few rules by hand first, each one named;
 * then the fixture: several hundred fragments the desktop's own
 * `html_to_note` read, and the phone has to read every one the same.
 */
class PastingTest {

    private fun spans(p: Pasting.Pasted) = p.formatting.map { listOf(it.start, it.end, it.style, it.value) }

    // ---- by hand ----

    @Test
    fun `a pasted markdown separator is spelled at its minimum, colons and the hidden mark kept`() {
        // "---:" is four characters, read as a width set by hand: the column
        // was drawn four wide and "How much" cut to "How…".
        val (text, shifts) = Pasting.forgetWidths("| What | How much |\n| --- | ---: |\n| rent | 1500 |")
        assertEquals("| What | How much |\n| --- | --: |\n| rent | 1500 |", text)
        assertEquals(listOf(31 to -1), shifts)
        assertEquals("|:--|:-:|~|", Pasting.forgetWidths("| a | b | c |\n|:------|:-----:|~|").first.split("\n")[1])
        val minimum = "| a | b |\n| --- | :-: |"
        assertEquals("one already at its minimum comes back as it went", minimum to emptyList<Pair<Int, Int>>(),
                     Pasting.forgetWidths(minimum))
    }

    @Test
    fun `the app's own copy keeps the widths set in it, words from elsewhere do not`() {
        val table = "| a | b |\r\n| ------------ | ---: |"
        val mine = Pasting.OwnCopy("| a | b |\n| ------------ | ---: |", emptyList(), emptyList(), "<table></table>")
        assertEquals("| a | b |\n| ------------ | ---: |", Pasting.foreignPlain(table, mine))
        assertEquals("| a | b |\n| --- | --: |", Pasting.foreignPlain(table, null))
    }

    @Test
    fun `a template's text forgets the widths of what is pasted in, never of what is typed`() {
        val before = "Shopping\n"
        val pasted = before + "| What | How much |\n| --- | ---: |\n| milk | 2 |"
        assertEquals(before + "| What | How much |\n| --- | --: |\n| milk | 2 |",
                     Pasting.forgetPastedWidths(before, pasted, null))
        val typing = "| a | b |\n| --- | ---"
        assertEquals("a dash typed is the person's own", "$typing:", Pasting.forgetPastedWidths(typing, "$typing:", null))
        val mine = Pasting.OwnCopy("| What | How much |\n| --- | ---: |\n| milk | 2 |", emptyList(), emptyList(), "")
        assertEquals("our own copy keeps its dashes", pasted, Pasting.forgetPastedWidths(before, pasted, mine))
    }

    @Test
    fun `a table pasted into the comments leaves its rows behind, the prose kept`() {
        // The desktop's _on_comments_paste: the comments draw no table.
        val pasted = "Notes:\n\n| a | b |\n| --- | --- |\n| 1 | 2 |\n\n\nThanks"
        assertEquals("Notes:\n\nThanks", Pasting.intoComments(pasted))
        assertEquals(null, Pasting.intoComments("plain words\nand more"))
        assertEquals("Seen: Notes:\n\nThanks!", Pasting.commentsAfter("Seen: !", "Seen: $pasted!"))
        assertEquals("a row typed letter by letter stays", null, Pasting.commentsAfter("| a | b ", "| a | b |"))
        assertEquals("a table alone leaves nothing", "", Pasting.commentsAfter("", "| a | b |\n| 1 | 2 |"))
    }

    @Test
    fun `a pasted table is weighed with its padding, and never lands past the paste ceiling`() {
        // One 60,000-character cell over 2,000 rows: padded after the ceiling,
        // every row came to 60,000 characters -- 120 million, out of memory.
        val hostile = "<table><tr><td>" + "x".repeat(60_000) + "</td><td>b</td></tr>" +
            "<tr><td>a</td><td>b</td></tr>".repeat(2_000) + "</table>"
        val p = Pasting.htmlToNote(hostile)
        assertTrue("${p.text.length} characters", p.text.codePointCount(0, p.text.length) <= Pasting.MAX_PASTE_CHARS)
        // Left ragged, each cell as its alignment needs; the grid reads the same cells.
        val lines = p.text.split("\n")
        assertEquals("| a | b |", lines[1])
        assertEquals("x".repeat(60_000), parseTable(lines).rows[0][0]!!.lines[0])
        // A spreadsheet's 1,000 rows with one long comment: 3 million characters once.
        val sheet = "<table>" + (0 until 1_000).joinToString("") { r ->
            "<tr><td>row $r</td><td>${if (r == 7) "note ".repeat(600) else "ok"}</td><td>$r</td></tr>"
        } + "</table>"
        val s = Pasting.htmlToNote(sheet)
        assertTrue("${s.text.length} characters", s.text.length < 40_000)
        assertTrue(!s.textCut)
        // Left ragged, a row of centred cells still gains the spaces each
        // needs: what lands is held to the ceiling, whole lines, and said.
        val centred = "<table>" + "<tr><td style=\"text-align:center\">a</td><td style=\"text-align:center\">b</td></tr>".repeat(20_000) + "</table>"
        val c = Pasting.htmlToNote(centred)
        assertTrue("${c.text.length} characters", c.text.codePointCount(0, c.text.length) <= Pasting.MAX_PASTE_CHARS)
        assertTrue(c.textCut)
        assertTrue(c.text.split("\n").all { it.endsWith("|") })
        // A table whose padding fits is lined up, as before.
        assertEquals(listOf("| a        | bbbbbbbbbbb |", "| cccccccc | d           |"),
            Pasting.htmlToNote("<table><tr><td>a</td><td>bbbbbbbbbbb</td></tr><tr><td>cccccccc</td><td>d</td></tr></table>").text.split("\n"))
    }

    @Test
    fun `bold, italic and a real colour come in - a page's grey and its dark background do not`() {
        val p = Pasting.htmlToNote("""<b>Bold</b> <i>it</i> <span style="color:#d32f2f">red</span>""" +
            """ <span style="color:#777777">grey</span> <span style="background:#222244">dark</span>""")
        assertEquals("Bold it red grey dark", p.text)
        assertEquals(listOf(listOf(0, 4, "bold", ""), listOf(5, 7, "italic", ""), listOf(8, 11, "text_color", "#d32f2f")), spans(p))
    }

    @Test
    fun `one cell or one column copied as a table pastes as its words`() {
        assertEquals("rent", Pasting.htmlToNote("<table><tr><td>rent</td></tr></table>").text)
        assertEquals("rent\n\nfood",
                     Pasting.htmlToNote("<table><tr><td>rent</td></tr><tr><td></td></tr><tr><td>food</td></tr></table>").text)
        assertTrue(Pasting.htmlToNote("<table><tr><td>a</td><td>b</td></tr></table>").text.startsWith("| a"))
    }

    @Test
    fun `a pasted cell's pipe arrives as the bar a cell keeps, the table two columns still`() {
        // A "|" in a page's or Excel's cell divided it here, a column too many.
        val pasted = Pasting.htmlToNote("<table><tr><td>rent|bills</td><td>sum</td></tr><tr><td>may</td><td>10</td></tr></table>")
        assertEquals(listOf("rent${PIPE_IN_CELL}bills", "sum"), splitRow(pasted.text.split("\n")[0]))
    }

    @Test
    fun `a lone cell's colour and line breaks come with its words, and what follows keeps its line`() {
        val coloured = Pasting.htmlToNote("""<table><tr><td> <span style="color:#d32f2f">rent</span> due</td></tr></table>""")
        assertEquals("rent due", coloured.text)
        assertEquals(listOf(listOf(0, 4, "text_color", "#d32f2f")), spans(coloured))
        val broken = Pasting.htmlToNote("""<table><tr><td>a<br>b</td></tr><tr><td>c</td></tr></table><p style="text-align:center">d</p>""")
        assertEquals("a\nb\nc\nd", broken.text)
        assertTrue(broken.paragraphs.toString(), broken.paragraphs.any { it.line == 3 && it.align == "center" })
    }

    @Test
    fun `words pasted after a note's last table go on a line of their own, the row kept`() {
        // The place to write after a note's last table pastes at the end of
        // that table's last row: a paragraph pasted there was glued onto it.
        val body = "Costs:\n| Item | Cost |\n| --- | --- |\n| fuel | 120 |"
        val end = body.codePointCount(0, body.length)
        val after = Pasting.insert(body, emptyList(), emptyMap(), end, end, "A new paragraph.")
        assertEquals("$body\nA new paragraph.", after.body)
        assertEquals(after.body.codePointCount(0, after.body.length), after.caret)
        // ...and words pasted at a row's start leave the row whole below them.
        val start = body.indexOf("| fuel")
        val before = Pasting.insert(body, emptyList(), emptyMap(), start, start, "Note:")
        assertEquals("Costs:\n| Item | Cost |\n| --- | --- |\nNote:\n| fuel | 120 |", before.body)
        // Rows pasted there are rows, as before: no line of words in between.
        val rows = Pasting.insert(body, emptyList(), emptyMap(), end, end, "| tolls | 45 |")
        assertEquals("$body\n| tolls | 45 |", rows.body)
    }

    @Test
    fun `a page's non-breaking spaces come in as spaces, as many as there were`() {
        val p = Pasting.htmlToNote("<p>The&nbsp;<b>Burj Khalifa</b>&nbsp;is tall, a&nbsp;&nbsp;b</p>")
        assertEquals("The Burj Khalifa is tall, a  b", p.text)
        assertEquals(listOf(listOf(4, 16, "bold", "")), spans(p))
    }

    @Test
    fun `a Google Docs copy is not bold all over because of its wrapper`() {
        val p = Pasting.htmlToNote("""<b style="font-weight:normal"><p><span style="font-weight:700">Title</span> and text</p></b>""")
        assertEquals("Title and text", p.text)
        assertEquals(listOf(listOf(0, 5, "bold", "")), spans(p))
    }

    @Test
    fun `lists arrive as the editor would have typed them, markers in the text`() {
        val p = Pasting.htmlToNote("<ul><li>one<ul><li>deep</li></ul></li></ul><ol><li>first</li><li>second</li></ol>")
        assertEquals("• one\n◦ deep\n1. first\n2. second", p.text)
        assertEquals(listOf(Exporting.Paragraph(0, "bullet", 0, null), Exporting.Paragraph(1, "bullet", 1, null),
                            Exporting.Paragraph(2, "number", 0, null), Exporting.Paragraph(3, "number", 0, null)), p.paragraphs)
    }

    @Test
    fun `a table becomes rows lined up, a merged cell its marker`() {
        val p = Pasting.htmlToNote("""<table><tr><td colspan="2">wide</td></tr><tr><td>a</td><td><b>b</b></td></tr></table>""")
        assertEquals("| wide     | <        |\n| a        | b        |", p.text)
        // The bold moved with the padding: it is still on the b.
        val b = p.text.indexOf("b        |", p.text.indexOf('\n'))
        assertEquals(listOf(listOf(b, b + 1, "bold", "")), spans(p))
    }

    @Test
    fun `offsets count an emoji as one character, as the desktop does`() {
        val p = Pasting.htmlToNote("😀<b>after</b>")
        assertEquals(listOf(listOf(1, 6, "bold", "")), spans(p))
    }

    @Test
    fun `references read as Python reads them, a broken one left as it was`() {
        assertEquals("& < © ¬it; € �", Pasting.unescape("&amp; &lt; &copy &notit; &#128; &#xD800;"))
        assertEquals("&#; &#x and &", Pasting.unescape("&#; &#x and &"))
    }

    @Test
    fun `a number with more digits than Python reads is a paste of nothing, as on the desktop`() {
        assertEquals("", Pasting.htmlToNote("before &#" + "1".repeat(4301) + "; after").text)
        // Leading zeros are digits too: 4,300 of them in all is the most.
        assertEquals("A", Pasting.htmlToNote("&#" + "0".repeat(4298) + "65;").text)
        assertEquals("", Pasting.htmlToNote("&#" + "0".repeat(4299) + "65;").text)
    }

    @Test
    fun `newlines are kept only when the fragment has no block at all - a PDF's lines`() {
        assertEquals("line one\nline two", Pasting.htmlToNote("line one\nline two").text)
        assertEquals("line one line two\nblock", Pasting.htmlToNote("line one\nline two<p>block</p>").text)
    }

    @Test
    fun `the caps say what they cut`() {
        val long = Pasting.htmlToNote("x".repeat(Pasting.MAX_PASTE_CHARS) + " and more")
        assertEquals(Pasting.MAX_PASTE_CHARS, long.text.length)
        assertTrue(long.textCut)
        val styled = Pasting.htmlToNote("<b>x</b> ".repeat(Pasting.MAX_PASTE_SPANS + 1))
        assertTrue(styled.stylesCut)
        assertEquals(Pasting.MAX_PASTE_SPANS, styled.formatting.size)
    }

    // ---- where a paste lands ----

    @Test
    fun `pasted inside a bold run the words join it - at its edge they do not, as a Tk tag behaves`() {
        val bold = listOf(FormatSpan(0, 6, "bold"))
        val inside = Pasting.insert("abcdef", bold, emptyMap(), 3, 3, "XY")
        assertEquals("abcXYdef", inside.body)
        assertEquals(listOf(FormatSpan(0, 8, "bold")), inside.spans)
        assertEquals(5, inside.caret)
        val atEnd = Pasting.insert("abcdef", bold, emptyMap(), 6, 6, "XY")
        assertEquals(listOf(FormatSpan(0, 6, "bold")), atEnd.spans)
        val atStart = Pasting.insert("abcdef", bold, emptyMap(), 0, 0, "XY")
        assertEquals(listOf(FormatSpan(2, 8, "bold")), atStart.spans)
    }

    @Test
    fun `a paste over whole list items keeps the next item's number`() {
        // "zz" over items 2 and 3 gave "zz4. four": the next marker among the words.
        val done = Pasting.insert("1. one\n2. two\n3. three\n4. four", emptyList(), emptyMap(), 7, 23, "zz")
        assertEquals("1. one\n2. zz\n3. four", done.body)
        assertEquals(12, done.caret)
    }

    @Test
    fun `bullets pasted as words take the depth their glyphs say`() {
        // The desktop's _paragraph_indent_of: "◦ " is one in, "▪ " two.
        val done = Pasting.insert("Start", emptyList(), emptyMap(), 5, 5, "\n• a\n◦ b\n▪ c")
        assertEquals("Start\n• a\n◦ b\n▪ c", done.body)
        assertEquals(mapOf(2 to Paragraphs.Props(1), 3 to Paragraphs.Props(2)), done.props)
        // A line already in the note keeps the depth it was given.
        val joined = Pasting.insert("◦ old", emptyList(), emptyMap(), 5, 5, " more\n◦ new")
        assertEquals(mapOf(1 to Paragraphs.Props(1)), joined.props)
    }

    @Test
    fun `a selection is replaced, its styles going with it, and a selection ending at a run's end does not stretch it`() {
        val spans = listOf(FormatSpan(0, 3, "bold"), FormatSpan(4, 6, "italic"))
        val done = Pasting.insert("abc def", spans, emptyMap(), 1, 3, "Z")
        assertEquals("aZ def", done.body)
        assertEquals(listOf(FormatSpan(0, 1, "bold"), FormatSpan(3, 5, "italic")), done.spans)
    }

    @Test
    fun `the pasted styles are laid over, a highlight never over a line's end`() {
        val pasted = Pasting.htmlToNote("""<span style="background:#fff3b0">one<br>two</span>""")
        assertEquals("one\ntwo", pasted.text)
        val done = Pasting.insert("x", emptyList(), emptyMap(), 1, 1, pasted.text, pasted.formatting, pasted.paragraphs)
        assertEquals("xone\ntwo", done.body)
        assertEquals(listOf(FormatSpan(1, 4, "highlight", "#fff3b0"), FormatSpan(5, 8, "highlight", "#fff3b0")), done.spans)
    }

    @Test
    fun `table rows get lines of their own, and a blank line from a table they would touch`() {
        val rows = "| a | b |\n| c | d |"
        val mid = Pasting.insert("before after", emptyList(), emptyMap(), 7, 7, rows)
        assertEquals("before \n| a | b |\n| c | d |\nafter", mid.body)
        val table = "| x | y |\n"
        val under = Pasting.insert(table, emptyList(), emptyMap(), table.length, table.length, rows)
        assertEquals("| x | y |\n\n| a | b |\n| c | d |", under.body)
    }

    @Test
    fun `a pasted numbered list carries on the list it joins`() {
        val pasted = Pasting.htmlToNote("<ol><li>three</li><li>four</li></ol>")
        val body = "1. one\n2. two\n"
        val done = Pasting.insert(body, emptyList(), emptyMap(), body.length, body.length, pasted.text,
                                  pasted.formatting, pasted.paragraphs)
        assertEquals("1. one\n2. two\n3. three\n4. four", done.body)
    }

    @Test
    fun `lines after the paste keep their properties, moved down - the caret's line keeps its own`() {
        val props = mapOf(0 to Paragraphs.Props(align = "center"), 1 to Paragraphs.Props(indent = 2))
        val done = Pasting.insert("top\nnext", emptyList(), props, 1, 1, "a\nb\nc")
        assertEquals("ta\nb\ncop\nnext", done.body)
        // ...and so do the caret's line's words the paste pushed down, as the
        // desktop's text carries its tags with them.
        assertEquals(mapOf(0 to Paragraphs.Props(align = "center"), 2 to Paragraphs.Props(align = "center"),
                           3 to Paragraphs.Props(indent = 2)), done.props)
    }

    @Test
    fun `a source's centring on a table row is not kept, on a paragraph it is`() {
        val pasted = Pasting.htmlToNote("""<p style="text-align:center">title</p><table><tr style="text-align:center"><td>a</td><td>b</td></tr></table>""")
        val done = Pasting.insert("", emptyList(), emptyMap(), 0, 0, pasted.text, pasted.formatting, pasted.paragraphs)
        assertTrue(pasted.paragraphs.any { it.line == 1 && it.align == "center" })
        assertEquals(mapOf(0 to Paragraphs.Props(align = "center")), done.props)
    }

    @Test
    fun `the app's own copy comes back whole, its size included, which HTML cannot carry`() {
        val body = "big words here"
        val spans = listOf(FormatSpan(0, 3, "font_size", "24"), FormatSpan(4, 9, "bold"))
        val copy = Pasting.copyOut(body, spans, emptyMap(), 0, 9)!!
        assertEquals("big words", copy.text)
        val back = Pasting.fromHtml(copy.html, copy)!!
        assertEquals(listOf(FormatSpan(0, 3, "font_size", "24"), FormatSpan(4, 9, "bold")), back.formatting)
        // From another app the same HTML is read as HTML: the size is left behind.
        val foreign = Pasting.fromHtml(copy.html, null)!!
        assertEquals(listOf(FormatSpan(4, 9, "bold")), foreign.formatting)
    }

    @Test
    fun `a plain paragraph's indent stays home - one word copied from an indented line indents nothing`() {
        val props = mapOf(0 to Paragraphs.Props(indent = 2))
        val copy = Pasting.copyOut("indented line", emptyList(), props, 0, 8)!!
        assertEquals(listOf(Exporting.Paragraph(0, null, 2, null)), copy.paragraphs)
        assertEquals(emptyList<Exporting.Paragraph>(), Pasting.fromHtml(copy.html, copy)!!.paragraphs)
    }

    /** The app's own copy of [from, to) of [body], pasted at [at] of [into]. */
    private fun movedBy(body: String, props: Map<Int, Paragraphs.Props>, from: Int, to: Int,
                        into: String, intoProps: Map<Int, Paragraphs.Props>, at: Int): Pasting.Inserted {
        val copy = Pasting.copyOut(body, emptyList(), props, from, to)!!
        val read = Pasting.fromHtml(copy.html, copy)!!
        return Pasting.insert(into, emptyList(), intoProps, at, at, read.text, read.formatting, read.paragraphs)
    }

    @Test
    fun `a whole line cut and pasted before another carries no looks of the line after it, and the other keeps its own`() {
        // Counted in, the line after a copy ending in a break went with it: a
        // line moved from above a centred one centred the line it was pasted
        // before.
        val week = "Call the bank\nTuesday\nDentist at 10\nBuy stamps"
        val centred = mapOf(1 to Paragraphs.Props(align = "center"))
        assertEquals(emptyList<Exporting.Paragraph>(), Pasting.copyOut(week, emptyList(), centred, 0, 14)!!.paragraphs)
        val cut = "Tuesday\nDentist at 10\nBuy stamps"
        val moved = movedBy(week, centred, 0, 14, cut, mapOf(0 to Paragraphs.Props(align = "center")), cut.indexOf("Dentist"))
        assertEquals("Tuesday\nCall the bank\nDentist at 10\nBuy stamps", moved.body)
        assertEquals(mapOf(0 to Paragraphs.Props(align = "center")), moved.props)
        // Pasted straight back, before the centred line: that line's words go
        // down with their centring, the line pasted takes none of it.
        val back0 = movedBy(week, centred, 0, 14, cut, mapOf(0 to Paragraphs.Props(align = "center")), 0)
        assertEquals(week, back0.body)
        assertEquals(centred, back0.props)
        // ...and a nested item put before another keeps both on their level:
        // the line pasted before keeps its own depth, which stayed on the line
        // the paste began while the words went down.
        val agenda = "Agenda\n1. Plan the trip\n1. Book hotel\n2. Pack\n2. Go"
        val nested = mapOf(2 to Paragraphs.Props(indent = 1), 3 to Paragraphs.Props(indent = 1))
        val without = "Agenda\n1. Plan the trip\n1. Book hotel\n2. Go"
        val pack = agenda.indexOf("2. Pack")
        val back = movedBy(agenda, nested, pack, pack + "2. Pack\n".length,
                           without, mapOf(2 to Paragraphs.Props(indent = 1)), without.indexOf("1. Book hotel"))
        assertEquals("Agenda\n1. Plan the trip\n1. Pack\n2. Book hotel\n2. Go", back.body)
        assertEquals(nested, back.props)
    }

    @Test
    fun `a copy begun at a line's end carries none of that line's looks, an empty line copied whole keeps its own`() {
        // The other end of the test below: copied from a centred title's end, the
        // next line centred the line it was pasted into.
        val body = "Title\nMonday: gym"
        val centred = mapOf(0 to Paragraphs.Props(align = "center"))
        val copy = Pasting.copyOut(body, emptyList(), centred, 5, body.length)!!
        assertEquals(emptyList<Exporting.Paragraph>(), copy.paragraphs)
        val read = Pasting.fromHtml(copy.html, copy)!!
        val done = Pasting.insert("Tuesday", emptyList(), emptyMap(), 7, 7, read.text, read.formatting, read.paragraphs)
        assertEquals("Tuesday\nMonday: gym", done.body)
        assertEquals(emptyMap<Int, Paragraphs.Props>(), done.props)
        assertEquals(listOf(Exporting.Paragraph(0, null, 0, "center")),
                     Pasting.copyOut("x\n\ny", emptyList(), mapOf(1 to Paragraphs.Props(align = "center")), 2, 4)!!.paragraphs)
    }

    @Test
    fun `a copy begun after a line's start carries none of its looks - a word from a nested item nests nothing`() {
        // A line's looks travel with its start: the word set the level of the
        // item it was pasted into, and the list renumbered.
        val body = "1. Fruit\n1. Apple pie"
        val props = mapOf(1 to Paragraphs.Props(indent = 1))
        val from = body.indexOf("Apple")
        assertEquals(emptyList<Exporting.Paragraph>(), Pasting.copyOut(body, emptyList(), props, from, from + 5)!!.paragraphs)
        val moved = movedBy(body, props, from, from + 5, "1. Veg", emptyMap(), "1. Veg".length)
        assertEquals("1. VegApple", moved.body)
        assertEquals(emptyMap<Int, Paragraphs.Props>(), moved.props)
    }

    @Test
    fun `a whole item pasted over another takes its place whole, its marker and its break`() {
        // Kept as a letter typed over the selection keeps them, the paste read
        // "2. 3. Bread".
        val list = "Shopping\n1. Milk\n2. Eggs\n3. Bread\nCall mum"
        val eggs = list.indexOf("2. Eggs")
        val bread = list.indexOf("3. Bread")
        for (pasted in listOf("3. Bread\n", "3. Bread")) {
            val done = Pasting.insert(list, emptyList(), emptyMap(), eggs, bread, pasted)
            assertEquals(pasted, "Shopping\n1. Milk\n2. Bread\n3. Bread\nCall mum", done.body)
        }
        // A letter typed over the same selection still keeps the item's marker.
        assertEquals(Paragraphs.Pos(2, 3) to Paragraphs.Pos(2, 7),
                     Paragraphs.deletionRange(list.split("\n"), Paragraphs.Pos(2, 0), Paragraphs.Pos(3, 0), typing = true))
        // ...over the last item, one item's words, the note's end: begun at the
        // item's marker, the paste's own marker takes its place.
        val last = "Shopping\n1. Milk\n2. Bread\n3. Jam\nCall mum"
        assertEquals("Shopping\n1. Milk\n2. Bread\n3. Milk\nCall mum",
                     Pasting.insert(last, emptyList(), emptyMap(), last.indexOf("Jam"), last.indexOf("Call mum"), "1. Milk\n").body)
        val words = last.indexOf("Bread")
        assertEquals("Shopping\n1. Milk\n2. Milk\n3. Jam\nCall mum",
                     Pasting.insert(last, emptyList(), emptyMap(), words, words + 5, "1. Milk").body)
        val end = "Shopping\n1. Milk\n2. Bread\n3. Jam"
        assertEquals("Shopping\n1. Milk\n2. Bread\n3. Milk",
                     Pasting.insert(end, emptyList(), emptyMap(), end.indexOf("Jam"), end.length, "1. Milk").body)
        // A letter typed over an item's words keeps its marker.
        assertEquals(null, Paragraphs.deletionRange(last.split("\n"), Paragraphs.Pos(2, 3), Paragraphs.Pos(2, 8), typing = true))
    }

    @Test
    fun `a paste bringing its own marker at an item's marker end, nothing selected, takes its place or goes before`() {
        // Where Enter in a list leaves the cursor: copied items pasted into the
        // new empty one read "3. 1. Kiwi".
        val list = "Shopping\n1. Milk\n2. Bread\n3. "
        assertEquals("Shopping\n1. Milk\n2. Bread\n3. Kiwi\n4. Plum",
                     Pasting.insert(list, emptyList(), emptyMap(), list.length, list.length, "1. Kiwi\n2. Plum").body)
        // ...a nested empty item keeps its level.
        val nested = "Plan\n1. Fruit\n1. "
        val done = Pasting.insert(nested, emptyList(), mapOf(2 to Paragraphs.Props(indent = 1)),
                                  nested.length, nested.length, "1. Kiwi")
        assertEquals("Plan\n1. Fruit\n1. Kiwi", done.body)
        assertEquals(Paragraphs.Props(indent = 1), done.props[2])
        // A tap on an item's marker, then a whole item with its break: it goes in before.
        val jam = "Shopping\n1. Milk\n2. Jam\n3. Tea"
        val at = jam.indexOf("Jam")
        assertEquals("Shopping\n1. Milk\n2. Kiwi\n3. Jam\n4. Tea",
                     Pasting.insert(jam, emptyList(), emptyMap(), at, at, "1. Kiwi\n").body)
        // Words with no marker still go in after the item's.
        assertEquals("Shopping\n1. Milk\n2. KiwiJam\n3. Tea", Pasting.insert(jam, emptyList(), emptyMap(), at, at, "Kiwi").body)
        // The item keeps its kind and its level whatever the paste brings, as
        // the desktop keeps the line's tags: another kind, our own copy at
        // another level, several lines with words after.
        val nestedProps = mapOf(2 to Paragraphs.Props(indent = 1))
        val bullet = Pasting.insert(nested, emptyList(), nestedProps, nested.length, nested.length, "• Kiwi")
        assertEquals("Plan\n1. Fruit\n1. Kiwi", bullet.body)
        assertEquals(Paragraphs.Props(indent = 1), bullet.props[2])
        val ownTop = Pasting.insert(nested, emptyList(), nestedProps, nested.length, nested.length, "3. three",
                                    pastedLines = listOf(Exporting.Paragraph(0, "number", 0, null)))
        assertEquals("Plan\n1. Fruit\n1. three", ownTop.body)
        assertEquals(Paragraphs.Props(indent = 1), ownTop.props[2])
        val fruit = "1. Fruit\n1. Apple\n2. Pear\n2. Veg"
        val sub = mapOf(1 to Paragraphs.Props(indent = 1), 2 to Paragraphs.Props(indent = 1))
        val two = Pasting.insert(fruit, emptyList(), sub, 12, 12, "1. Kiwi\n2. Plum")
        assertEquals("1. Fruit\n1. Kiwi\n2. PlumApple\n3. Pear\n2. Veg", two.body)
        assertEquals((1..3).associateWith { Paragraphs.Props(indent = 1) }, two.props)
    }

    @Test
    fun `a page with no formatting at all - a PDF - has its column rejoined`() {
        // Each line broken because the next word would not have fitted.
        val column = "The quick brown fox jumps over the lazy dog and then\n" +
            "continues running through the long field until evening\n" +
            "arrives with the light going down behind distant hills.\n"
        assertEquals("The quick brown fox jumps over the lazy dog and then continues running through the long " +
                     "field until evening arrives with the light going down behind distant hills.",
                     Pasting.fromHtml(column, null)!!.text)
        // The same lines with a style on them keep their breaks: the style's offsets count them.
        assertEquals(3, Pasting.fromHtml("<b>The</b>" + column.drop(3), null)!!.text.split("\n").size)
    }

    @Test
    fun `a list item's depth is given only to a line that is still that kind of item`() {
        // Pasted onto the end of a line, the item's marker is no longer at a line's start.
        val merged = Pasting.insert("abc", emptyList(), emptyMap(), 3, 3, "◦ deep",
                                    pastedLines = listOf(Exporting.Paragraph(0, "bullet", 1, null)))
        assertEquals("abc◦ deep", merged.body)
        assertEquals(emptyMap<Int, Paragraphs.Props>(), merged.props)
        val own = Pasting.insert("abc\n", emptyList(), emptyMap(), 4, 4, "◦ deep",
                                 pastedLines = listOf(Exporting.Paragraph(0, "bullet", 1, null)))
        assertEquals(mapOf(1 to Paragraphs.Props(indent = 1)), own.props)
    }

    @Test
    fun `a copied table carries its own borders, for Word, which reads no stylesheet`() {
        val copy = Pasting.copyOut("| a | b |\n| c | d |", emptyList(), emptyMap(), 0, 19)!!
        assertTrue(copy.html, copy.html.startsWith("<table style=\"border-collapse:collapse;\">"))
        assertTrue(copy.html, "border:1px solid #999;padding:4px 10px;" in copy.html)
    }

    @Test
    fun `the app's own copy cut short by the caps is read as the HTML it is, and said to be cut`() {
        val body = "x".repeat(Pasting.MAX_PASTE_CHARS + 10)
        val copy = Pasting.copyOut(body, emptyList(), emptyMap(), 0, body.length)!!
        val back = Pasting.fromHtml(copy.html, copy)!!
        assertEquals(Pasting.MAX_PASTE_CHARS, back.text.length)
        assertTrue(back.textCut)
    }

    @Test
    fun `a copy carries the properties of its own lines only`() {
        val props = mapOf(0 to Paragraphs.Props(align = "right"), 1 to Paragraphs.Props(align = "center"))
        val copy = Pasting.copyOut("first\nsecond", emptyList(), props, 0, 3)!!
        assertEquals(listOf(Exporting.Paragraph(0, null, 0, "right")), copy.paragraphs)
        val second = Pasting.copyOut("first\nsecond", emptyList(), props, 6, 9)!!
        assertEquals(listOf(Exporting.Paragraph(0, null, 0, "center")), second.paragraphs)
    }

    @Test
    fun `plain text is table rows on lines of their own only when an edge line is a row`() {
        assertEquals("text\n| a | b |", Pasting.pipeRows("text\n| a | b |"))
        assertEquals("| a | b |", Pasting.pipeRows("| a | b |\n"))
        assertEquals("| a | b |\ntext", Pasting.pipeRows("\r\n| a | b |\r\ntext"))
        assertEquals(null, Pasting.pipeRows("text\n| a | b |\nmore"))
        assertEquals(null, Pasting.pipeRows("a | b"))
        assertEquals(null, Pasting.pipeRows(""))
    }

    @Test
    fun `paste as plain text leaves the markers behind`() {
        assertEquals("milk\neggs\n- dash", Pasting.plainText("• milk\n1. eggs\n- dash"))
    }

    // ---- the fixture: what the desktop's own reader made ----

    private fun fixture(): JSONObject {
        val stream = javaClass.classLoader?.getResourceAsStream("paste_cases.json")
        assertNotNull("paste_cases.json is missing - rebuild it with tools/make_paste_fixture.py", stream)
        return JSONObject(stream!!.readBytes().toString(Charsets.UTF_8))
    }

    private fun input(case: JSONObject): String {
        if (case.has("html")) return case.getString("html")
        val parts = case.getJSONArray("html_parts")
        return (0 until parts.length()).joinToString("") {
            val part = parts.getJSONArray(it)
            part.getString(0).repeat(part.getInt(1))
        }
    }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private fun rows(array: JSONArray): List<List<Any?>> = (0 until array.length()).map { i ->
        val row = array.getJSONArray(i)
        (0 until row.length()).map { if (row.isNull(it)) null else row.get(it) }
    }

    @Test
    fun `a pasted table narrower than its separator is laid out as the desktop lays it out`() {
        // The desktop's html_to_note, asked on 2026-11-12: a column narrower
        // than its separator's marker, aligned, and a table pasted as text.
        val desktop = mapOf(
            "<table><tr><th>a</th><th>b</th></tr><tr><td>1</td><td>2</td></tr></table>" to
                "| a        | b        |\n| 1        | 2        |",
            "<table><tr><th align=right>a</th><th>bb</th></tr><tr><td align=right>1</td><td>2</td></tr></table>" to
                "| a        | bb       |\n| 1        | 2        |",
            "<p>| a | b |<br>|:-:|---:|<br>| 1 | 2 |</p>" to
                "| a        | b        |\n| :-:      | --:      |\n| 1        | 2        |",
        )
        for ((html, said) in desktop) assertEquals(html, said, Pasting.htmlToNote(html).text)
    }

    @Test
    fun `every fragment in the fixture is read as the desktop read it`() {
        val cases = fixture().getJSONArray("cases")
        assertTrue("the fixture is too small to mean anything", cases.length() > 500)
        val wrong = ArrayList<String>()
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val got = Pasting.htmlToNote(input(case))
            val label = "#$i (${case.getString("kind")})"
            if (case.has("text")) {
                if (got.text != case.getString("text")) wrong.add("$label text:\n  desktop ${JSONObject.quote(case.getString("text")).take(300)}\n  phone   ${JSONObject.quote(got.text).take(300)}")
            } else {
                val length = got.text.codePointCount(0, got.text.length)
                if (length != case.getInt("text_length") || sha256(got.text) != case.getString("text_sha256")) {
                    wrong.add("$label long text: desktop ${case.getInt("text_length")} characters, phone $length")
                }
            }
            val wantSpans = rows(case.getJSONArray("formatting")).map { r ->
                listOf((r[0] as Number).toInt(), (r[1] as Number).toInt(), r[2], r.getOrNull(3) ?: "")
            }
            if (spans(got) != wantSpans) wrong.add("$label formatting:\n  desktop ${wantSpans.take(8)}\n  phone   ${spans(got).take(8)}")
            val wantLines = rows(case.getJSONArray("paragraphs")).map { r ->
                Exporting.Paragraph((r[0] as Number).toInt(), r[1] as String?, (r[2] as Number).toInt(), r[3] as String?)
            }
            if (got.paragraphs != wantLines) wrong.add("$label paragraphs:\n  desktop $wantLines\n  phone   ${got.paragraphs}")
            if (got.textCut != case.getBoolean("text_cut") || got.stylesCut != case.getBoolean("styles_cut")) {
                wrong.add("$label caps: desktop ${case.getBoolean("text_cut")}/${case.getBoolean("styles_cut")}, phone ${got.textCut}/${got.stylesCut}")
            }
        }
        assertEquals("${wrong.size} differences:\n" + wrong.take(8).joinToString("\n"), 0, wrong.size)
    }

    @Test
    fun `a page of two tables or more answers as the desktop's, every style on its words`() {
        val cases = fixture().getJSONArray("cases")
        val all = (0 until cases.length()).map { cases.getJSONObject(it) }
        val several = all.filter { case ->
            val lines = case.optString("text").split("\n")
            lines.indices.count { i -> Pasting.isRow(lines[i]) && (i == 0 || !Pasting.isRow(lines[i - 1])) } >= 2
        }
        assertTrue("pages of two tables or more, so the agreement is checked", several.size >= 2)
        // The desktop parted here until its cb12941; the fixture keeps no answer of its own now.
        assertTrue("no case parts from the desktop", all.none { it.has("desktop_formatting") })
    }

    @Test
    fun `a note copied out is the HTML the desktop's copy puts on the clipboard`() {
        val cases = fixture().getJSONArray("cases")
        val copies = (0 until cases.length()).map { cases.getJSONObject(it) }.filter { it.has("note") }
        assertTrue("too few copies to mean anything", copies.size > 50)
        assertTrue("both kinds of table border", copies.any { it.getBoolean("inline") } && copies.any { !it.getBoolean("inline") })
        val wrong = ArrayList<String>()
        for ((i, case) in copies.withIndex()) {
            val note = case.getJSONObject("note")
            val got = Exporting.noteToHtml(note.optString("body"), note.opt("formatting"), note.opt("paragraphs"),
                                           inlineTables = case.getBoolean("inline"))
            if (got != case.getString("html")) wrong.add("copy #$i:\n  desktop ${case.getString("html").take(200)}\n  phone   ${got.take(200)}")
        }
        assertEquals("${wrong.size} differences:\n" + wrong.take(4).joinToString("\n"), 0, wrong.size)
    }

    @Test
    fun `plain text is rejoined and unmarked as the desktop's plain paste does`() {
        val plain = fixture().getJSONArray("plain")
        assertTrue(plain.length() > 100)
        val wrong = ArrayList<String>()
        for (i in 0 until plain.length()) {
            val case = plain.getJSONObject(i)
            val text = case.getString("plain")
            val reflowed = Pasting.reflowWrapped(text)
            if (reflowed != case.getString("reflowed")) wrong.add("#$i reflow:\n  desktop ${JSONObject.quote(case.getString("reflowed"))}\n  phone   ${JSONObject.quote(reflowed)}")
            val unmarked = Pasting.stripListMarkers(text)
            if (unmarked != case.getString("unmarked")) wrong.add("#$i markers:\n  desktop ${JSONObject.quote(case.getString("unmarked"))}\n  phone   ${JSONObject.quote(unmarked)}")
        }
        assertEquals("${wrong.size} differences:\n" + wrong.take(4).joinToString("\n"), 0, wrong.size)
    }

    @Test
    fun `markdown tables lose their separators' widths as the desktop's forget_widths loses them`() {
        val cases = fixture().getJSONArray("forgotten")
        assertTrue(cases.length() > 50)
        val wrong = ArrayList<String>()
        var forgot = 0
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val (text, shifts) = Pasting.forgetWidths(case.getString("text"))
            val want = case.getJSONArray("shifts")
            val wanted = (0 until want.length()).map { want.getJSONArray(it).let { s -> s.getInt(0) to s.getInt(1) } }
            if (wanted.isNotEmpty()) forgot++
            if (text != case.getString("forgotten") || shifts != wanted) {
                wrong.add("#$i:\n  desktop ${JSONObject.quote(case.getString("forgotten"))} $wanted\n  phone   ${JSONObject.quote(text)} $shifts")
            }
        }
        assertTrue("the fixture forgets widths in most of its texts ($forgot)", forgot > 30)
        assertEquals("${wrong.size} differences:\n" + wrong.take(4).joinToString("\n"), 0, wrong.size)
    }
}
