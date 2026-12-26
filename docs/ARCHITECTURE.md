# How the Android app is put together

The shape of the code, and the handful of decisions that explain why it
is that shape rather than another. Read the first section if you only
want to know where things are; the rest is the reasoning, and it is where
the surprises live.

- [The short version](#the-short-version)
- [The map](#the-map)
- [Decision: a note has two representations, on purpose](#decision-a-note-has-two-representations-on-purpose)
- [Decision: write to a copy, then to disk, then to the screen](#decision-write-to-a-copy-then-to-disk-then-to-the-screen)
- [Decision: the rules layer knows nothing about Android](#decision-the-rules-layer-knows-nothing-about-android)
- [Decision: one state object, no ViewModel, no injection](#decision-one-state-object-no-viewmodel-no-injection)
- [Decision: one layout at every width](#decision-one-layout-at-every-width)
- [Decision: the notebook is the app's own](#decision-the-notebook-is-the-apps-own)
- [Decision: `org.json`, and the trap that comes with it](#decision-orgjson-and-the-trap-that-comes-with-it)
- [Decision: a paste is recognised under the field, not taken from the menu](#decision-a-paste-is-recognised-under-the-field-not-taken-from-the-menu)
- [Decision: the reminder's alarm reads, inexactly, and asks late](#decision-the-reminders-alarm-reads-inexactly-and-asks-late)
- [The desktop is the specification](#the-desktop-is-the-specification)
- [Words on the phone's own surfaces, measured](#words-on-the-phones-own-surfaces-measured)
- [A large notebook, measured](#a-large-notebook-measured)
- [Where this will hurt next](#where-this-will-hurt-next)

## The short version

One Activity, no fragments, no navigation library: the whole app is
Compose, and which screen you are looking at is a value in one state
object, `AppState`. Below the screens sit twenty-eight files of plain
Kotlin that know the rules — what a note is, how a table is written
down, when a series repeats, what a sum comes to, what a backup may
contain, which theme is which, what a pasted page becomes — and nothing
about Android. That split is why [over 900 tests](../qa/README.md#the-unit-tests) run on a laptop in seconds,
with no emulator anywhere.

There is no database, no network, no account and no background service.
The app reads and writes the same JSON files the desktop app reads and
writes, in its own private folder on the device. The only doors out are
Android's own: the file picker for a backup, the share sheet for a note
or a code, a temporary grant for an attached file, and the browser for
the privacy policy — and its Google Play page, where feedback is a
review. Both addresses live in `Links.kt`; the app
sends nothing with either. And one the person does not open: while the
phone's own backup to a Google account is on, Android copies the app's
files there (and to a new phone), unless Settings → Backup turns the
app's part off (`NotesBackupAgent.kt`).

Words follow the desktop's: a **popup** is anchored to what opened it (a
menu, a bottom sheet), a **dialog** holds the screen until it is
answered (the import's questions, "Delete for good?"). The Trash, which
the desktop keeps in Settings → Recently deleted, is Settings → Trash
here.

## The map

About 30,000 lines of Kotlin on 14 November 2026, the rules a little over
half of them, in files that import nothing from Android, and the drawing
the rest, in files that may. Each file's count below is rounded, and moves
with every change: `wc -l` on the folder gives today's.

**The rules** — ported from the desktop's Python, tested on the JVM:

| File | Lines | What lives there | The desktop's |
|---|---|---|---|
| `Notebook.kt` | 3,070 | The `Note` model, loading, every write to a note, search, sorting, share-code inspection, `_prev` and its restore | `model.py`, `storage.py`, parts of the UI |
| `Pasting.kt` | 1,730 | HTML in, through the desktop's reader and the part of Python's parser it reaches; a selection out as HTML; where a paste lands; a PDF's column rejoined | `richtext.py`'s `html_to_note`, `reflow_wrapped`; `html.parser`, `html.unescape`; the editor's paste |
| `Recurrence.kt` | 970 | Dates read and shown, the repeat rule, a series' days in a range, moved and edited days, the History | `recurrence.py` |
| `Organizing.kt` | 1,160 | Duplicate, pin, move, categories, the Trash for good, restore; Custom order placed and moved; files attached and taken off; duplicates found and cleaned up | `storage.py`, the settings page, the list |
| `Exporting.kt` | 700 | A note as the desktop's web page or plain text, through its own gatekeepers for styles and lines | `richtext.py`'s `note_to_html`, `html_document` |
| `Tables.kt` | 890 | The table grammar: pipe rows to a grid and back, `TableEdit` with the table bar's edits and where each cell came from, a merge's and a row height's writes, a column's width and hidden mark, each cell's place in a body | `tables.py`, the editor's `_grid_*` |
| `Importing.kt` | 1,080 | One planner and one apply for codes and backups: the three questions, what joins without asking | `import_data`, `split_by_identity` |
| `Days.kt` | 620 | The calendar's month and days, painted days and markers, one day of a series saved, deleted, reset, moved — and days off the schedule settled | the calendar view, day mode |
| `Calculator.kt` | 420 | The calculator's parser, its display, its keys, and where an answer goes in a note | `calculator.py` |
| `Paragraphs.kt` | 720 | List markers, indent and alignment; Enter and Backspace in a list; renumbering | `richtext.py`, the editor |
| `Themes.kt` | 390 | The eight themes, the palettes, and the contrast rules that pick legible words | `themes.py` |
| `Normalize.kt` | 610 | The parts of `normalize_note` a writer needs, the fields a version does not know (`unknown_fields`), `_dup_key`, `content_signature` | `model.py` |
| `Backup.kt` | 470 | The `.zip`: export, the guards, unpacking only known names | `_safe_extract_zip` and friends |
| `Styling.kt` | 340 | Format spans over a selection, and the desktop's sizes and faces | `richtext.py` |
| `Settings.kt` | 400 | `settings.json`: the desktop's keys, the phone's theme keys, categories | `storage.py` |
| `Templates.kt` | 380 | `templates.json`: normalising, reading, the two saving rules, a note from a template | `normalize_template`, the templates page |
| `Editing.kt` | 1,130 | A body cut into prose and tables for the editor, a new table, a caption, Undo's history, word count, reading time | the editor |
| `Sharing.kt` | 390 | Share codes: Base64 of zlib of JSON, and the limits that make a pasted one safe | `sharing.py` |
| `Finding.kt` | 190 | Find in note: matches in prose and cells, the count, stepping | the find bar |
| `Welcome.kt` | 110 | The welcome note a new notebook opens on | `welcome.py` |
| `Stats.kt` | 95 | The Statistics page's figures | the statistics page |
| `Files.kt` | 350 | The atomic write, and keeping a broken file aside | `storage.py` |
| `Startup.kt` | 180 | What happens before the first screen: copy-in, welcome, purge, the first-use day | the entry file's start |
| `Outgoing.kt` | 160 | A note shared: whether it has a table, so its words are not offered; its words for a message; the file's name; one share made at a time | the export's `.txt` and file name |
| `Reminders.kt` | 90 | The day's reminder: the notes a day holds, repeats included; whether the bar shows today; the notification's hour and when it is next due | the calendar's reminder bar and `reminder_last_shown` |
| `PyText.kt` | 95 | Python's idea of a space, for the ports that strip and split as it does | `str.isspace` |
| `Links.kt` | 20 | The pages the app opens in the browser: the privacy policy and its Google Play page | `core/diagnostics.py`'s addresses |
| `Guide.kt` | 40 | The guide a new notebook opens with: its stages, where it waits, kept in the phone's own keys of `settings.json` | none: the desktop's welcome note does its work there |

**The drawing** — turns rules into pixels, checked on the emulator:

| File | Lines | What lives there |
|---|---|---|
| `NoteEditor.kt` | 4,330 | The one screen for reading and writing a note: autosave, Undo and Redo, the format bar and its pending styles, copy and paste through the note's clipboard, checklist, comments, files, details, restore, a day's move and the questions for days off the schedule, the series' banner, a cell written in place and the table's bar and More |
| `SettingsScreens.kt` | 1,190 | Settings and its ten pages, Duplicates and Reminders among them |
| `CalendarScreen.kt` | 630 | The month, the day's notes, a day's menu, the History |
| `NotesScreen.kt` | 1,140 | The list: greeting, search, sort and show, groups, selection, the handle that arranges Custom order, the + button |
| `AppState.kt` | 1,340 | The app's state, and every action a screen can take on the notebook |
| `MainActivity.kt` | 840 | The Activity: the notebook's folder, the doors to the rest of the phone, the bar or the rail, the panes, Back |
| `TemplateScreens.kt` | 770 | Choosing and saving a template, Settings → Templates, the template editor |
| `ImportFlow.kt` | 480 | The code dialog and the import's questions, in the desktop's words |
| `CalculatorPanel.kt` | 250 | The calculator docked under the note |
| `RepeatSheet.kt` | 280 | The Repeat sheet |
| `TableView.kt` | 430 | The grid, drawn: a merge down as one cell, the chosen cell holding the field it is written in and the handles on its edges |
| `Components.kt` | 480 | The note card, swatches, the shared dialog, and `AppSheet`, which every bottom sheet is: the app's light or dark for the phone's bars, opened whole |
| `FindBar.kt` | 180 | The find bar, and matches painted |
| `PdfPrint.kt` | 300 | The export's page printed to an A4 PDF by the system's WebView: drawn page by page on the main thread, the file written off it |
| `ShareFlow.kt` | 310 | The Share sheet and its cards, the share mark, and the hand-off to the phone's share sheet |
| `ExportFlow.kt` | 170 | Export as file through Android's "save as" |
| `ReminderAlarm.kt` | 150 | The day's notification: the alarm set for the chosen hour, the receiver that counts the day's notes with the app closed, set again after a restart or an update ([why it only reads](#decision-the-reminders-alarm-reads-inexactly-and-asks-late)) |
| `NotesBackupAgent.kt` | 40 | The app's part in Android's own backup, to a Google account or a new phone: the notebook by the rules in `data_extraction_rules.xml`, or, with Settings → Backup's switch off, one small file saying so |
| `RichText.kt` | 180 | A note plus its spans, turned into an `AnnotatedString` |
| `GuideLayer.kt` | 220 | The guide's boxes, drawn over what each points at, with Skip and Next |
| `ui/theme/` | 290 | A palette as Compose colours, Material 3 mapped onto it, and `ThemeVeil`, the picture a change of theme dissolves under |

The tests mirror the rules, a suite for most files of them; the suites
and their counts are listed in [qa/README](../qa/README.md#the-unit-tests).
Four hold drawing-side classes: `AppStateTest`, the order of the saves
around the open note, which no emulator tap can time
([why](ISSUES_LOG.md#taps-aimed-through-the-keyboard)), and
`EditorCopyTest`, `EditorTableTest` and `EditorTypingTest`, the editor's
model; three more reach into that side for one piece each, `OutgoingTest`
building an `AppState`, `NotebookTest` `RichText`'s drawing of a body
(`renderBody`, `decorations`, `hexColor`, `blend`) and `ImportingTest` the
import's result words (`importMessage`). One holds the test run itself: `TempPlaceTest`, where its
temporary folders go.

## Decision: a note has two representations, on purpose

This is the one that explains the most code.

`Notebook.load()` returns a `Load` holding **both** a `List<Note>` — the
model the screen draws — and `raw: JSONArray`, the array as it was
parsed from the file, with what the load itself mends (a copy's days
brought back, moves the calendar hides dropped, notes set aside made
notes), which the next write keeps.

`Note` deliberately reads only what the screen needs. It does not carry
every field of `exceptions` or `overrides`, and it cannot carry a field
that a future desktop version adds and this app has never heard of.

So a write **never rebuilds the file from `Note`**. Serialising that
model back would silently delete the parts it never read — from every
note in the file, on the first save, invisibly. Writes work on `raw`:
they append to the array that was read, or replace one entry inside it,
and leave every other byte alone. The same rule holds one level down,
inside a note: a paragraph entry renumbered by an edit is copied whole,
not rebuilt from the two fields this app expected it to have
([the story](ISSUES_LOG.md#a-centred-line-that-came-back-as-a-bullet)).

The rule this comes from is the desktop's, and it is written out, with
the guards every write carries, in
[DATA_FORMAT.md](DATA_FORMAT.md#a-partial-reader-must-not-become-a-total-writer):
*a partial reader must not become a total writer.*

The same reason keeps some of `Note`'s fields plain strings where Kotlin
would offer a type. A repeat's frequency is `"daily"`, `"weekly"` and so
on, as the file holds it and the desktop compares it: an `enum` would add
a translation each way, and a value a later version writes would have
nowhere to go but an error or a default, where the string carries it
through.

## Decision: write to a copy, then to disk, then to the screen

Every write in the rules layer follows the same three steps, but for
`Notebook.createNote`, which appends to the live array, writes, and takes
the note back out when the write fails:

1. build a **candidate** — a copy of the array, with the change applied;
2. write the candidate to a sibling `.tmp`, `sync()` it, rename it over
   the real file (`Files.writeAtomic`);
3. only now update the in-memory array the screen is reading, and let
   `AppState` refresh the screen from it.

If step 2 fails, the screen never showed a change the file does not have,
and the failure comes back as a `SaveResult.Failed` carrying a reason to
show — not as a save that looked like it worked.

Two traps live here, and both have drawn blood:

- **Copying a `JSONArray` copies references.** The candidate holds the
  same note objects as the live array, so editing a note "in the copy"
  edits what is on the screen. A note being changed must be rebuilt from
  its own text first. See the [issues log](ISSUES_LOG.md#an-update-that-reached-the-screen-before-it-reached-the-file).
- **The file may exist and not parse.** Its bytes are copied aside first
  and the app starts from an empty array, as the desktop does. Only when
  even the copy cannot be made is `raw` null — and then every write
  refuses, rather than replacing a file nobody has kept.

## Decision: the rules layer knows nothing about Android

The twenty-eight files in the first table contain **zero** `import android`
and **zero** `import androidx`. This is not a coincidence to be preserved
by good intentions; it is the same rule the desktop keeps between its
`core/` layer and tkinter, and it buys two things:

- the tests for those files run on the JVM, with no device and no
  emulator — which is why there are [over 900 of them](../qa/README.md#the-unit-tests)
  and why running them costs seconds;
- the rules can be read, and compared against the Python they were ported
  from, without Compose in the way.

The rule is checked rather than remembered:

    py tools/check_layering.py

It lists both sides by name. A new `.kt` file that is on neither list
fails the gate, because left to default, a rules file nobody listed
would be free to import Android with the gate printing "clean" over it.

The leak it guards against would be quiet: reach for
`android.util.Base64` because it is first in the autocomplete and
everything still compiles, still runs, and can no longer be tested
without a device. The same habit puts a display rule in the right place:
[a date shown one way](ISSUES_LOG.md#the-same-date-written-two-ways)
lives in the rules, where every screen can ask for it.

## Decision: one state object, no ViewModel, no injection

`AppState` holds what the app is showing — the tab, the settings page,
the open note, the loaded notebook, the message waiting to be said — and
every action a screen can take on the notebook. Screens read it and call
it; it calls the rules layer and refreshes itself from what was written.
There is no ViewModel, no DI container, no repository interface and no
abstraction over the file.

At this size those layers would be ceremony: every one of them exists to
decouple things that are not currently coupled. One class does what they
would, and is short enough to read in one sitting.

Three things it does on purpose:

- **The notebook is held with `neverEqualPolicy()`.** A setting is saved
  inside the object that was read, so the refreshed notebook compares
  equal to the old one and Compose would skip the redraw. Every refresh
  is a redraw ([the story](ISSUES_LOG.md#a-setting-saved-and-a-switch-that-did-not-move)).
- **The editor saves through hooks the Activity calls.** A note is saved
  0.8 seconds after the last change, on Back, and in `onStop` — because
  most notes on a phone are left by Home or by switching apps, not by
  Back.
- **Every change from outside the editor to a field the editor holds
  goes through one door**, `outside()`. The editor holds its own copy of
  those fields and writes them all back when it saves, so when the open
  note is among the notes a change touches, the door saves what the editor
  holds first and has the editor read the note back after. A pin from the
  list beside the note, a code shared in over it and applied as an update —
  each was once [put back by the editor's next save](ISSUES_LOG.md#an-update-the-editor-put-back).
  A file attached or taken off, a checklist row removed, a place in Custom
  order or a sort's placing write fields the editor does not hold, and go
  straight to the rules. A new action that writes a field the editor holds
  belongs behind that door.

## Decision: one layout at every width

Material's window widths, measured on the window itself rather than on
the device, so a split screen counts too: under 600 dp, the bar at the
bottom and one screen at a time; from 600, a rail down the left edge; from
840, the note beside the notes or the calendar. Settings has no note to
sit beside, so it never shares the screen.

The three are **one layout**, with the rail, the panes and the bar each
there or not — never three layouts chosen between. Compose keeps a
screen's state by its place in the tree, so a layout per width would
put the editor somewhere else when the phone turns and build a new one:
its find bar shut, its cursor lost, and words not yet saved left in the
old one. Kept in its place, the editor is only moved. The walk turns the
phone with a find bar open and a selection made, and both were shown
lost by a mutant that rebuilt the editor
([the story](ISSUES_LOG.md#what-a-phone-resets-for-free)).

The same story is why each note opened gets **an editor of its own**,
counted by `AppState.opening`. On a phone the editor closes between
notes and starts each one fresh; beside the list it stays, and kept the
last note's scroll until it was told not to.

Inside the wide layout the window's edges are kept once, around the
panes, so the editor's own paddings find nothing left to add; on a phone
each screen keeps its own, as before.

## Decision: the notebook is the app's own

Until Phase 1 the app read a notebook from its external files folder,
where `adb push` could put a copy of the desktop's. Now it lives in
`filesDir/notebook/`: private, no permission needed, gone with the app —
which is why Settings → Backup says it is the way to keep a copy.

`Startup.prepare` runs before the first screen:

1. A notebook found in the older folder is **copied** in, once, the first
   time there is none here — never moved, and on a development build
   only: a release build never kept one there, and took in whatever it
   found, from another app on Android 8 to 10 or a file too large to read
   that stopped every start. One that cannot be read is left there, said,
   and the notebook starts new.
2. A notebook that did not exist until this start gets the welcome note,
   once.
3. The Trash is emptied of what has outlived its window, sparing files a
   note still uses.

Beside these it repairs duplicate ids, makes the notes a series' copy set aside, marks the
Trash's window lost when the settings could not be read, honours the backup's off mark, and
stamps the first launch. It returns the lines worth saying at the top of the list, or nothing.

The doors out are all the system's, so they need no permission — the only
two the app asks for are the day's reminder's, `POST_NOTIFICATIONS` (asked
when the reminder is turned on) and `RECEIVE_BOOT_COMPLETED` (to set its
alarm again after a restart): the file picker (`CreateDocument` / `OpenDocument`) for a backup,
the share sheet for a note or a code, an intent filter for text shared in,
the browser, opened on the privacy policy's page, and a `FileProvider` that grants one attached file, or the PDF or page
being shared, to the app that opens it, for as long as it is open; and
Android's own backup, which takes the app's files while it is on (above).
The share sheet lists the apps itself, so the app declares no `<queries>`
and never looks at what is installed. A backup is written and read on
`Dispatchers.IO`, and so is a shared PDF's file — forty pages written on
the main thread held it 1.2 s
([the story](ISSUES_LOG.md#a-freeze-blamed-on-the-pdf-and-the-one-it-would-have-been)),
a note exported as a file, a file shared into the app and attached files
being copied; everything else is small enough for the main thread
([for now](#where-this-will-hurt-next)).

## Decision: `org.json`, and the trap that comes with it

The notebook is parsed with `org.json`, which **ships inside Android** —
so the whole app has no JSON dependency at all.

The trap: the SDK jar that JVM unit tests compile against contains only
*stubs* of those classes, and every one of them throws "not mocked" at
runtime. Hence the single line in `app/build.gradle.kts`:

    testImplementation("org.json:json:20260719")

Test scope only. The app itself keeps using the platform's own — and the
two are **not the same library**. On the computer, a decimal arrives as a
`BigDecimal` rather than a `Double`, and a `JSONObject` forgets the order
of its keys. A rule that depends on either is written so it holds for
both: whole numbers checked as whole numbers, whatever class they arrive
as; and an order that matters kept in an ordered map, tested there
([the story](ISSUES_LOG.md#the-tests-json-library-is-not-the-phones)).

## Decision: a paste is recognised under the field, not taken from the menu

Pasting with the formatting needs the clipboard's HTML at the moment of
a paste, and a copy needs to put HTML beside the words. Compose's text
field does both itself, through a selection menu it draws (Cut, Copy,
Paste, Select all, then whatever the phone's other apps add — Translate,
Read aloud) and through a keyboard's Ctrl+V.

The obvious route was to take Paste out of that menu and add one of our
own. It works, and it costs: an added item goes **after** everything the
field and the phone put there, so Paste would sit behind Translate and
Read aloud, often in the overflow — and a keyboard's Ctrl+V would still
paste plain, by a road the menu never sees.

So the editor's fields get **the note's own clipboard** instead
(`NoteClipboard` in `NoteEditor.kt`), handed down under each field in
place of the phone's:

- **A copy or a cut** writes through it. When the words written are the
  selection the editor noted, HTML made from that selection goes beside
  them, and the copy is kept for a paste back into a note. A cut takes
  the words out before the clipboard is written, which is why the
  selection is noted as it is made, with the text it was made in.
- **A paste** reads through it. The field then puts the clipboard's text
  in place of the selection; when exactly that arrives within two
  seconds of the read, the editor knows it for the paste and makes it
  itself, from the HTML — through `Pasting`, where everything about what
  a paste becomes lives, tested on the JVM. Anything else is typing.

The menu's own items keep their place and their words, and Ctrl+V comes
the same way. What is added — "Paste as plain text", only when the
clipboard has formatting — is the secondary action, so its place at the
end is the right one. A paste from the keyboard's own clipboard chip
does not read the clipboard through the field, and goes in plain, as
typing does.

The cost is that the menu cannot be walked: it is a floating bar the
phone's UI tree leaves out, so the walk presses the keys that call the
same code, and the menu itself is photographed
([the story](ISSUES_LOG.md#a-menu-the-phones-own-tree-leaves-out)).

## Decision: the reminder's alarm reads, inexactly, and asks late

The day's notification (`ReminderAlarm.kt`; its rules in `Reminders.kt`,
tested on the JVM) is the first code that runs with the app closed, and
three choices shape it:

- **It only reads.** It opens `settings.json` and `notes_data.json` as
  text, counts the day's notes as the calendar does, and writes nothing —
  no rescue copy of a file it cannot read, no Trash purge, both of which
  the app's own start does. A notebook it cannot read gets no
  notification. A second writer behind the app's back is the one thing
  the notebook's every rule is built to avoid.
- **Inexact.** `setAndAllowWhileIdle` may come up to an hour late on
  Android 12 and later, Android's guide says, and later than that under
  Doze or Battery saver; Settings → Reminders says so (it promised "a few
  minutes" until the final audit's second wave). An exact alarm needs `SCHEDULE_EXACT_ALARM`, which
  Google Play reviews and the phone's settings can take away, for a
  reminder that does not need the minute. It is set one day at a time,
  again after each one fires, at every start, and after a restart or an
  update — both of which clear an app's alarms.
- **Asked for late.** The notification is off until the person turns it
  on in Settings → Reminders; Android's question about notifications comes
  then, not at the app's first start for something nobody chose yet.

The receiver is not exported: only the system and the app's own alarm
reach it. **The debug build exports it** (`app/src/debug/AndroidManifest.xml`)
so the walk can fire the alarm at once instead of waiting for its hour.
That is the one place the build that is walked differs from the one
people run, and it is named here so it stays the only one.

## The desktop is the specification

Where a rule here answers *"what should this do?"*, the answer comes from
reading the desktop app's Python — including where the Python is arguably
the worse choice, because a difference between the two programs is a
surprise rather than a feature. The deliberate exceptions, each with its
reason, are in
[STATUS.md](STATUS.md#where-it-differs-from-the-desktop-on-purpose).

That agreement is not left to memory. Three gates read the desktop's source
**as the specification**, and never write to it:

- `tools/check_note_shape.py` compares what a note is: its fields, the
  two places here that build a new one, what a share code carries, and
  what an arriving note — from a code or from a backup — may replace.
- `tools/check_palettes.py` compares the eight themes colour for colour,
  the category and note colours, the highlight palette, and the colours
  the contrast rules choose for words on a fill.
- `tools/check_interop.py`, after the unit tests, reads a share code made
  here as the desktop's import does and compares every field it carries.

Where a rule can be run on its own, it is held to the Python's answers
rather than to a reading of them: a tool in `tools/` runs the desktop's
own function over hundreds of generated cases and writes what it
answered into a fixture under `app/src/test/resources/`, and a unit test
asks the phone the same questions. Repeats, the calculator, the export,
templates and renumbering are held that way
([the ports](STATUS.md#the-phase-2-ports-answer-as-the-desktop-answers)),
since Phase 3 pasting too — the reader, Python's parser under it and
the HTML a copy writes — and since the final audit a series' days and
their rescue copy, and the fields a newer version wrote: eight fixtures ([listed](../qa/README.md#fixtures-the-desktop-wrote)). Where the desktop's lines live inside a window
method that cannot be imported, the tool copies them and fingerprints
the original, and stops when the original changes. Where the phone
deliberately answers differently, the tool makes the phone's answers by
the smallest change to the desktop's own function, run in its own
process, and stops when the line it changes is no longer there -- as the
paste fixture's second-table rule did until 2026-11-11, when the desktop
took the phone's answer and the change went. Reading the spec by hand
instead was [wrong twice](ISSUES_LOG.md#the-answer-written-by-hand-wrong-twice).

The first two run in CI (`check_interop.py` does not: it reads the unit tests' output), in [gates.yml](../.github/workflows/gates.yml), kept apart
from the unit tests in [tests.yml](../.github/workflows/tests.yml) so a
change to a gate does not drag a five-minute build along with it. There
they fetch the desktop app and are run with `--require-desktop`, because
a check that quietly could not run reads exactly like a check that
passed. Both repositories are public, so the desktop is read with no
token; [qa/README.md](../qa/README.md#what-runs-in-ci) says what it took
while they were private.

## Words on the phone's own surfaces, measured

The themes are the desktop's, and the desktop's `tools/check_contrast.py`
measures every pair of words and ground it draws, all at WCAG AA. The
phone draws a few the desktop never does, so they were measured too, on
8 November 2026, from the hex values (WCAG 2.1; small words owe 4.5 to 1).

A chosen card, a chosen row in Recently deleted and an open button of the
table's bar are filled with the theme's calendar colour. There a card's
first words stood as low as 4.14 to 1 and its category as low as 3.50.
They now take the nearest shade that reads on the fill
(`Themes.onChosen`, held by `ThemesTest`), as a category's colour already
did on a card. The arrows are before and after; the rest did not change.

| Theme | First words on a card | Section names on the page | A tab not chosen | On a chosen card: first words | ...its category, the lowest |
|---|---|---|---|---|---|
| Dark | 5.18 | 6.46 | 5.79 | 4.51 → 4.72 | 4.07 → 4.66 |
| Dark Ocean | 5.23 | 7.05 | 6.14 | 4.22 → 4.81 | 3.77 → 4.70 |
| Dark Forest | 5.40 | 7.55 | 6.34 | 4.36 → 4.69 | 3.72 → 4.78 |
| Dark Slate | 5.76 | 7.18 | 6.36 | 5.52 → 5.52 | 4.57 → 4.63 |
| Light | 5.49 | 5.05 | 4.55 | 4.14 → 4.60 | 3.50 → 4.62 |
| Light Sky | 5.54 | 5.09 | 4.56 | 4.37 → 4.63 | 3.66 → 4.60 |
| Light Mint | 5.46 | 5.09 | 4.55 | 4.40 → 4.60 | 3.74 → 4.61 |
| Light Warm | 5.51 | 5.12 | 4.51 | 4.35 → 4.63 | 3.66 → 4.60 |

A category is measured in the five colours a notebook starts with; one a
person picks is shaded the same way. A ratio says nothing of size: the
card's first words are 13 sp and the tags 11 sp, which only an eye on the
phone can judge (the test plan's case for it).

## A large notebook, measured

The largest real notebook seen so far is half a megabyte, the size of the
thousand generated notes below. The app was measured at that size and
at five, ten and twenty thousand notes. Scrolling the list and opening a
note cost the same at every size, and a search a little more at twenty
thousand. A save is the cost that grows most with the notebook, because
it writes the whole file. Memory grows with it too, slowly, and stays
far under the limits Google Play sets
([below](#google-plays-memory-limits)).

`py -I tools/emulator/big_notebook.py <folder>` reproduces these numbers.
It generates a notebook from a fixed seed: a few lines of words in each
note, a checklist on one note in five, a date on one in ten, and
"cinnamon" in one in a hundred, for the search. It writes the notebook into
the app on an emulator started cold (Android 17, four cores, 1080 × 2400,
drawing in software) and reads each cost from the app's own frames and from
the slow messages on its main thread, and the memory from the app's process.
Measured on 20 December 2026, on 1.1.0's code built with AGP 9.5.3 and
Kotlin 2.4.21, the debug build:

| | 1,000 notes | 5,000 | 10,000 | 20,000 |
|---|---|---|---|---|
| the notes file | 0.5 MB | 2.3 MB | 4.6 MB | 9.3 MB |
| a cold start to the first frame, twice | 2.3 and 2.2 s | 2.5 and 2.5 s | 3.0 and 2.8 s | 3.4 and 3.3 s |
| scrolling, 15 flings: the longest of 120 frames | 35 ms | 35 ms | 36 ms | 35 ms |
| a search typed: the longest pause | 0.35 s | 0.30 s | 0.38 s | 0.48 s |
| a note opened: the longest pause | 0.26 s | 0.27 s | 0.27 s | 0.29 s |
| a word typed and saved: the longest pause | 0.11 s | 0.25 s | 0.30 s | 0.47 s |
| memory as Google Play counts it, the highest in the foreground | 117 MB | 119 MB | 143 MB | 152 MB |
| the same, in the background, 15 s after Home | 102 MB | 110 MB | 118 MB | 135 MB |
| bitmaps, in the background | 3 kB | 3 kB | 3 kB | 3 kB |
| memory (PSS) | 85 MB | 99 MB | 106 MB | 131 MB |

- **The list draws only the cards on the screen** (a `LazyColumn`), so
  scrolling it costs the same at twenty thousand notes as at a thousand:
  its longest frame was 35 or 36 ms at every size, none over 50 ms. The
  search found its notes at every size, and the photographs of the list,
  the search, the open note and Statistics, which were looked at, are
  right at every size.
- **A save writes the whole file**
  ([write to a copy, then to disk](#decision-write-to-a-copy-then-to-disk-then-to-the-screen)),
  on the main thread, so the longest pause after a typed word, its save
  included, grows with the notebook: 0.11 s at a thousand notes, 0.30 s
  at ten thousand and 0.47 s at twenty thousand. In a very large notebook
  that is a short hitch while typing. No word is lost: the typed word
  reached the file at every size. The desktop pays the same cost, and its
  [ROADMAP](https://github.com/AlexandraMoldovan95/noteOrganizer/blob/main/docs/ROADMAP.md#under-consideration)
  holds the answer, "A save that writes one note".
- **The numbers compare the sizes with each other.** The emulator draws
  on the computer's processor, so a frame there is slower than on a
  phone. Between two runs one number moved by up to a half. An earlier
  run by the script's first draft gave a longest frame of 35–36 ms at
  every size, and a longest pause after a typed word of 0.12, 0.30 and
  0.30 s. Its first start took 5.9 s, most likely the emulator's own work
  just after starting: the script now waits for the emulator to settle
  (`walk.wait_for_boot`), and the same first start took 3.0 s.
- **Earlier runs.** On 0.15.2, 23 November 2026, at up to ten thousand
  notes: a cold start of 2.8 to 3.4 s, the longest frame 36, 48 and 51 ms,
  the longest pause after a typed word 0.13, 0.21 and 0.29 s, and PSS 87,
  89 and 105 MB. The first measurement, on 13 November at up to 5,000
  notes on an emulator held to two cores, is in
  [STATUS](STATUS.md#how-each-part-was-verified).

### Google Play's memory limits

From 15 February 2027 Google Play holds apps to limits on memory, and an
app over them may be shown less in the store, or shown with a warning
([the requirement](https://support.google.com/googleplay/android-developer/answer/18852573)).
It counts the memory a process holds that no file on storage backs, its
heaps and native allocations, plus what the system keeps of it in swap
([anonymous RSS + swap](https://developer.android.com/google/play/vitals/memory-usage)),
on Android 13 and newer, as the daily 90th percentile over seven days.
The limit depends on how much memory the phone has: below 4 GB there is
none; on a 4 GB phone it is 2 GB in the foreground and 1 GB in the
background, and more on larger phones. A second limit holds bitmaps to
200 MB while the app is not in the foreground, on Android 16 and newer
([bitmap memory](https://developer.android.com/google/play/vitals/bitmap-memory-usage)).

The app stays far below both. At twenty thousand notes, forty times the
largest real notebook, its highest in the foreground was 152 MB, under a
tenth of the strictest limit there (2 GB), and its memory in the
background 135 MB, about an eighth of the strictest there (1 GB). Its
bitmaps in the background were 3 kB at every size: it decodes no image,
and the two pictures it makes, the snapshot that fades one theme into the
next and a PDF's pages, are let go once used. The highest is one reading
after each step, so it moves between runs: a first run the same day, by
a draft of the script, read 181 MB at twenty thousand notes, after a word
typed and saved. The build measured is the debug one, the only one a
notebook can be put inside; it holds more than the one Google Play
delivers. Nothing in the app was changed for the limits.

## Where this will hurt next

Named here so nobody has to discover them by surprise:

- **Notes are written on the main thread.** Fine for the notebooks seen
  so far — the largest real one is half a megabyte. At ten times that the
  longest pause after a typed word, its save included, is 0.3 s on the
  emulator ([measured](#a-large-notebook-measured)), and longer on a slow
  phone. A backup already moved off it, and a shared PDF's file. Its
  pages are still drawn there, as a WebView must be — 0.35 s for the
  forty a PDF holds at most, on the emulator.
- **Where you were does not survive the process being killed.** The note
  is saved before that can happen (`onStop`), but the app reopens on the
  list rather than in the note.
- **`Notebook.kt` is about 3,070 lines, `NoteEditor.kt` 4,330 (14 November 2026).** The first is
  the note model and every write to a note; the seam to split on is the
  day a group of writes needs state the others do not — not before, and
  not by line count. The second holds the editor's model, its clipboard
  and its sheets; the model itself, now with Undo and the paste, is the
  likeliest to leave first, then the table's bar and the format bar.
- **Undo lives in the open note.** It takes back the words and their
  styling while the note is open, as the desktop's does; it is gone when
  the note is closed, and the actions taken from outside the editor —
  the Trash, a moved day — have their own Undo instead, at the foot:
  Android's long length, ten seconds from when it shows, stretched by
  the phone's "Time to take action".

Retired from this list in Phase 2: **one column everywhere** — the rail
and the panes are [above](#decision-one-layout-at-every-width). In
Phase 3: **no undo**.
