package ro.noteorganizer.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GuideTest {

    @Test
    fun `the stage is read from the phone's own key, and anything else shows nothing`() {
        assertEquals(Guide.Stage.LIST, Guide.stage(JSONObject().put("phone_guide", "list")))
        assertEquals(Guide.Stage.NOTE, Guide.stage(JSONObject().put("phone_guide", "note")))
        assertEquals(Guide.Stage.FORMAT, Guide.stage(JSONObject().put("phone_guide", "format")))
        assertNull("done", Guide.stage(JSONObject().put("phone_guide", "done")))
        assertNull("missing: a notebook that never had the guide", Guide.stage(JSONObject()))
        assertNull("a value the desktop or an older phone could not have meant", Guide.stage(JSONObject().put("phone_guide", true)))
    }

    @Test
    fun `the list leads to a note, a note to the format bar, and the bar ends the guide`() {
        assertEquals("note", Guide.after(Guide.Stage.LIST))
        assertEquals("format", Guide.after(Guide.Stage.NOTE))
        assertEquals("done", Guide.after(Guide.Stage.FORMAT))
    }

    @Test
    fun `a box stands on the side with more room, inside the window, its middle under its target's`() {
        // The + at a phone's foot: the box above it, never over it.
        val plus = androidx.compose.ui.geometry.Rect(900f, 1900f, 1040f, 2040f)
        val (x, y) = cardAt(plus, 900, 300, 1080, 2400, 42, 37, 16, 63, 126)
        assertEquals("above the ring and its gap", 1900 - 16 - 37 - 300, y)
        assertEquals("as far right as the window's margin lets it", 1080 - 42 - 900, x)
        // The search at the top: below it.
        val search = androidx.compose.ui.geometry.Rect(30f, 240f, 1050f, 620f)
        assertEquals(620 + 16 + 37, cardAt(search, 900, 300, 1080, 2400, 42, 37, 16, 63, 126).second)
        // Taller than either side holds, and as wide as the window: kept inside its safe edges.
        val middle = androidx.compose.ui.geometry.Rect(0f, 1100f, 1080f, 1300f)
        val (_, top) = cardAt(middle, 900, 2300, 1080, 2400, 42, 37, 16, 63, 126)
        assertEquals(63, top)
        // A turned phone's rail at the largest letters: no room above or below
        // the Calendar, so the box stands to its right, in line with it, over nothing.
        val calendar = androidx.compose.ui.geometry.Rect(0f, 475f, 272f, 675f)
        assertEquals(272 + 16 + 37 to 575 - 474 / 2, cardAt(calendar, 945, 474, 2400, 1080, 42, 37, 16, 63, 0))
    }
}
