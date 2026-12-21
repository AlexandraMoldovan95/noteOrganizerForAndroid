package ro.noteorganizer.app

import org.json.JSONObject

/**
 * The guide a new notebook opens with: four boxes over the list, one over a
 * note's ≡ the first time a note opens, and one over the format bar the first
 * time it shows. Begun for a brand-new notebook ([Startup]) or from Settings →
 * About, never for a notebook that had one; where it waits is the phone's own
 * key in settings.json, which the desktop keeps and ignores.
 */
object Guide {

    /** settings.json's key: the stage the guide waits at, or `done`. */
    const val PHONE_GUIDE = "phone_guide"
    const val DONE = "done"

    /** Where the guide waits: the list's boxes, a note's ≡, the format bar. */
    enum class Stage(val key: String) { LIST("list"), NOTE("note"), FORMAT("format") }

    /** The list's boxes, in their order, each named by what it points at. */
    enum class Step { NEW_NOTE, SEARCH, CALENDAR, SETTINGS }

    /** The stage the settings hold; anything else, `done` or missing, shows nothing. */
    fun stage(settings: JSONObject): Stage? = Stage.values().firstOrNull { it.key == settings.opt(PHONE_GUIDE) }

    /** What is written once [stage] is through: the list leads to a note, a note to the bar, the bar ends it. */
    fun after(stage: Stage): String = when (stage) {
        Stage.LIST -> Stage.NOTE.key
        Stage.NOTE -> Stage.FORMAT.key
        Stage.FORMAT -> DONE
    }
}
