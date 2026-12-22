package ro.noteorganizer.app

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import ro.noteorganizer.app.ui.theme.AppTheme
import ro.noteorganizer.app.ui.theme.LocalPalette
import ro.noteorganizer.app.ui.theme.LocalThemeChange
import ro.noteorganizer.app.ui.theme.Palette
import ro.noteorganizer.app.ui.theme.ThemeVeil
import ro.noteorganizer.app.ui.theme.paletteOf
import java.io.File
import java.time.LocalDate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The one Activity. It finds the notebook, readies it, and hands the
 * screens the few things only an Activity can do: Android's share sheet,
 * its file pickers, opening a file in another app, and the browser.
 */
class MainActivity : ComponentActivity() {

    /**
     * A share as the screen takes it in: its number, in the order shares came
     * (the same words shared twice are two notes); its text, null while a
     * shared file is still being read, which holds back the shares after it;
     * whether the file was longer than what is read of it; and whether it
     * could not be read at all (said, where it went without a word).
     */
    private data class Shared(val number: Long, val text: String?, val cut: Boolean = false, val unread: Boolean = false)

    /**
     * What shares handed the app and the screen has not taken in yet. One
     * slot lost a shared file read late, behind Home, to the words shared
     * next; taken as each read finished, a slow file's code replaced the one
     * shared after it.
     */
    private val incoming = mutableStateListOf<Shared>()
    private var shares = 0L

    companion object {
        /** Whether this process has cleared the cache's leftovers yet ([Startup.clearLeftovers]). */
        private var leftoversCleared = false

        /** The most of a shared file read: about what Android hands over as shared words. */
        private const val SHARED_FILE_CHARS = 500_000

        /** How long a shared file's read is waited for before it is given up and said. */
        private const val SHARED_FILE_WAIT_MS = 30_000L
    }

    /** Counts the times the reminder's notification was tapped: today, on the calendar. */
    private val todayTapped = mutableIntStateOf(0)

    /** Counts the returns to the app, where the day may have turned since the last. */
    private val resumes = mutableIntStateOf(0)

    private var flush: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Once: the bars transparent, with no scrim over three-button
        // navigation. Their icons' contrast follows the theme (showBars).
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        // Private to the app: no other app can read it, and uninstalling the
        // app removes it -- which is why Settings → Backup exists.
        val dir = File(filesDir, "notebook")
        // Where the development tools pushed a notebook before this one --
        // on a development build only (Startup.olderFolder).
        val debuggable = (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val notice = Startup.prepare(dir, Startup.olderFolder(debuggable, getExternalFilesDir(null)))
        // Once a process, before anything of its own can be there.
        if (!leftoversCleared) {
            leftoversCleared = true
            Startup.clearLeftovers(cacheDir)
        }
        // What the app was started with is acted on once: restored or reopened
        // from Recents, the activity is handed the same intent again, and a share
        // code was offered again, its "Update this note" over newer words.
        val fresh = savedInstanceState == null &&
            ((intent?.flags ?: 0) and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0
        if (fresh) {
            takeIn(intent)
            if (intent?.action == ReminderAlarm.ACTION_TODAY) todayTapped.intValue += 1
        }
        setContent {
            val scope = rememberCoroutineScope()
            val state = remember { AppState(dir, scope).also { it.notice = notice; it.draftDir = noBackupFilesDir } }
            LaunchedEffect(state) {
                state.sendText = { text -> share(text) }
                // A file gone from the note's folder is said, as the desktop
                // says it: it opened nothing, without a word.
                state.openFile = { file, name ->
                    if (file.isFile) open(file, name) else state.say(getString(R.string.file_missing))
                }
                flush = {
                    (state.flushAway ?: state.flush)?.invoke()
                    state.keepTemplateDraft?.invoke()
                    state.keepNameDraft?.invoke()
                }
            }
            val waiting = incoming.firstOrNull()
            val sharedNoteSaid = stringResource(R.string.shared_text_note)
            LaunchedEffect(waiting) {
                val shared = waiting ?: return@LaunchedEffect
                val first = "%,d".format(Locale.ENGLISH, SHARED_FILE_CHARS)
                if (shared.unread) {
                    state.say("Nothing could be read from what was shared: the file could not be opened, " +
                        "held no text, was not written in UTF-8, or did not answer within half a minute.", long = true)
                    incoming.remove(shared)
                    return@LaunchedEffect
                }
                // None, or a file still being read: what came after it waits.
                val text = shared.text ?: return@LaunchedEffect
                // A code, with words around it or not, is imported; other text is a
                // note (the owner's choice). A code cut off with its file is said cut;
                // one whole in it goes on, refused or not, and the Import says why.
                val isCode = withContext(Dispatchers.Default) { Sharing.holdsCode(text) }
                val cutCode = isCode && shared.cut &&
                    withContext(Dispatchers.Default) { Sharing.cutShort(text) }
                when {
                    cutCode -> state.say("The shared file was longer than $first characters and only " +
                        "its start was read, so the share code in it is incomplete. Ask for a backup " +
                        "instead (Settings → Backup on the other device).", long = true)
                    // From a cut file, the code alone: its 500,000 characters were
                    // named as the code's length.
                    isCode -> state.incomingCode = if (shared.cut) Sharing.codeIn(text) else text
                    !shared.cut -> state.noteFromShared(text, sharedNoteSaid)
                    else -> state.noteFromShared(text, "$sharedNoteSaid. Only the first $first characters " +
                        "of the file came in; the rest was left out.", long = true)
                }
                incoming.remove(shared)
            }
            val tapped by todayTapped
            LaunchedEffect(tapped) { if (tapped > 0) state.todayAsked += 1 }
            // At every return: the day's bar, once a day, and the next
            // notification set -- an app's alarms go with a restart and an
            // update, and the setting may have changed on another device.
            val resumed by resumes
            LaunchedEffect(resumed) {
                state.resumed = resumed
                state.backAgain?.invoke()
                state.dayIs(Recurrence.formatDate(LocalDate.now()))
                // Held, the settings are their marks, notifications off among
                // them: the answer is unknown, so the alarm set before stays.
                if (state.load.settings?.let { Files.writesHeld(it.file) } != true) {
                    ReminderAlarm.schedule(this@MainActivity, state.settings)
                }
            }
            // And while the app is in front, the day turns at midnight, looked at once
            // a minute as the desktop's `_watch_the_day` does (a clock or zone changed
            // is caught too); only in front, so a phone is never woken for it.
            LaunchedEffect(Unit) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    while (true) {
                        delay(minOf(60_000L, Days.untilNextDay(java.time.ZonedDateTime.now()) + 1_000))
                        val now = Recurrence.formatDate(LocalDate.now())
                        if (now != state.today) state.dayIs(now)
                    }
                }
            }
            val phoneDark = isSystemInDarkTheme()
            val palette = paletteOf(state.themeName(phoneDark))
            LaunchedEffect(state) { state.settleTheme(phoneDark) }
            // A theme changed on Appearance dissolves (ThemeVeil); the bars
            // wait for the middle of the fade, as the screen does not turn
            // before it either.
            val veil = remember { ThemeVeil(scope) }
            val barsWait = veil.barsHeld
            SideEffect { if (!barsWait) showBars(palette) }
            CompositionLocalProvider(LocalThemeChange provides veil::change) {
                AppTheme(palette) { veil.Over { AppRoot(state, versionName()) } }
            }
        }
        // Android 8 focuses the first focusable view as the window starts: the
        // search box, whose keyboard covered the list's buttons at every start.
        // An empty view first catches it (Android 9 and later focus none).
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.P) {
            findViewById<android.view.ViewGroup>(android.R.id.content).addView(android.view.View(this).apply {
                isFocusable = true
                isFocusableInTouchMode = true
                importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, 0, android.view.ViewGroup.LayoutParams(0, 0))
        }
    }

    private var barsDark: Boolean? = null
    private var ground: Int? = null

    /**
     * The clock and the battery in the theme's own contrast, and the window
     * under the app in the theme's own colour: at the start, and halfway
     * through a theme's dissolve (ThemeVeil). Once, an effect ran edge to
     * edge again for every change, laying the window out anew, while under
     * it all the window stayed white.
     */
    private fun showBars(palette: Palette) {
        if (barsDark != palette.isDark) {
            barsDark = palette.isDark
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !palette.isDark
                isAppearanceLightNavigationBars = !palette.isDark
            }
        }
        val colour = palette.bg.toArgb()
        if (ground != colour) {
            ground = colour
            window.setBackgroundDrawable(ColorDrawable(colour))
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeIn(intent)
        if (intent.action == ReminderAlarm.ACTION_TODAY) todayTapped.intValue += 1
    }

    override fun onResume() {
        super.onResume()
        resumes.intValue += 1
    }

    /** Whatever the editor holds is saved when the app leaves the screen. */
    override fun onStop() {
        flush?.invoke()
        super.onStop()
    }

    /**
     * What a share handed the app, taken in: its words at once, a shared
     * file read away from the screen's thread. A .txt from Drive is fetched
     * as it is read, and read on that thread the screen froze while it came
     * (an "isn't responding", which Play counts against the app).
     */
    private fun takeIn(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND || intent.type?.startsWith("text/") != true) return
        // As any text: styled text is a CharSequence, which getStringExtra
        // gave as null, unsaid. An extra of a class this app lacks threw here
        // and ended the app: read as no words.
        val words = try {
            intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        } catch (e: RuntimeException) {
            null
        }?.takeIf { PyText.strip(it).isNotEmpty() }
        if (words != null) {
            arrived(words)
            return
        }
        // Its place taken now, filled when the file is in. A read that does
        // not return (a provider stalled) held back every share after it:
        // given up after half a minute, and said, as one that fails is.
        val place = arrived(null)
        lifecycleScope.launch {
            val reading = async(Dispatchers.IO) { sharedFile(intent) }
            val read = withTimeoutOrNull(SHARED_FILE_WAIT_MS) { reading.await() }
            if (read == null) reading.cancel()
            val at = incoming.indexOfFirst { it.number == place.number }
            if (at < 0) return@launch
            incoming[at] = if (read == null) place.copy(unread = true)
                else place.copy(text = read.first, cut = read.second)
        }
    }

    private fun arrived(text: String?): Shared {
        shares += 1
        return Shared(shares, text).also { incoming.add(it) }
    }

    /**
     * Text shared as a file -- a .txt from Files, a mail's attachment -- with
     * no words in the share itself: read, up to [SHARED_FILE_CHARS], and
     * whether there was more (said, where the rest went without a word).
     */
    private fun sharedFile(intent: Intent): Pair<String, Boolean>? = try {
        // Inside the try: a stream extra that is not a Uri threw, and ended the app.
        @Suppress("DEPRECATION")
        val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        uri?.let { contentResolver.openInputStream(it) }?.use { Files.sharedText(it, SHARED_FILE_CHARS) }
    } catch (e: Exception) {
        null
    }

    private fun share(text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        // A code is held to the ceiling before it comes here (Sharing.MAX_HANDED_CHARS);
        // whatever Android still refuses is said, never the app stopped.
        try {
            startActivity(chooserWithoutThisApp(this, send, getString(R.string.share_code)))
        } catch (e: ActivityNotFoundException) {
            android.widget.Toast.makeText(this, R.string.share_no_app, android.widget.Toast.LENGTH_LONG).show()
        } catch (e: RuntimeException) {
            android.widget.Toast.makeText(this, R.string.share_handed_failed, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    @Suppress("UNUSED_PARAMETER")
    private fun open(file: File, name: String) {
        if (!file.isFile) return
        val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
        // The type of the file handed over, never of its label: a backup can
        // label any file, and "Holiday photo.jpg" over a page went out as a
        // picture, a name hiding ".apk" behind a bidi mark as a package.
        val type = MimeTypeMap.getSingleton()
            .getMimeTypeFromExtension(Normalize.fileTypeOf(file.name).removePrefix(".")) ?: "*/*"
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, type)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(view)
        } catch (e: ActivityNotFoundException) {
            android.widget.Toast.makeText(this, R.string.no_app_opens, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun versionName(): String =
        try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
        } catch (e: Exception) {
            "?"
        }
}

/**
 * The app: the note list or Settings, with the bar at the bottom; a note,
 * when one is open, over the whole screen; and the snackbar above it all.
 */
@Composable
fun AppRoot(state: AppState, version: String) {
    val palette = LocalPalette.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var importing by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    var backupPlan by remember { mutableStateOf<Triple<Importing.Plan, Backup.Contents, Importing.LookAlikes>?>(null) }
    var askBackup by remember { mutableStateOf<Backup.Contents?>(null) }

    val exportTo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = context.getString(R.string.exporting)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                // Opened for writing only once the backup is built and checked
                // (Backup.exportTo); "wt" only, never "w": over a longer backup
                // without emptying it, a zip keeps the old one's tail and index.
                Backup.exportTo(state.dir, context.cacheDir,
                    open = { context.contentResolver.openOutputStream(uri, "wt") },
                    emptyPlace = { isEmptyDocument(context, uri) },
                    discard = { DocumentsContract.deleteDocument(context.contentResolver, uri) })
            }
            busy = null
            when (result) {
                // Holding no notes as notes, it is not remembered as the notebook's
                // backup: the desktop's backup of a session alone, said so.
                is Backup.Export.Saved -> if (result.notesUnread || result.notesUnchecked) {
                    // ...and what the other words would have said, a file past what the phone reads back.
                    state.say(context.getString(if (result.notesUnread) R.string.export_done_notes_unread
                                                else R.string.export_done_notes_unchecked) +
                        (result.tooLarge?.let { " " + context.getString(R.string.export_also_too_large, it) } ?: ""),
                        long = true)
                } else {
                    state.putSetting(Settings.LAST_EXPORT_AT,
                        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date()))
                    result.tooLarge?.let { state.say(context.getString(R.string.export_done_too_large, it), long = true) }
                        ?: state.say(context.getString(R.string.export_done))
                }
                is Backup.Export.Failed -> state.say(context.getString(R.string.export_failed, Files.ended(result.reason)), long = true)
            }
        }
    }
    val importFrom = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = context.getString(R.string.importing)
        scope.launch {
            val read = withContext(Dispatchers.IO) { readBackup(context, uri) }
            busy = null
            when (read) {
                is Backup.Read.Failed -> state.say(read.reason)
                is Backup.Read.Ok -> askBackup = read.contents
            }
        }
    }
    val backup = BackupActions(
        export = { exportTo.launch("NotesBackup_" + SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) + ".zip") },
        import = { importFrom.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
        busy = { busy },
    )

    // A note's own pickers answered here with the backup's, where the answer
    // arrives even when Android ended the app behind the picker (ISSUES_LOG,
    // "Answers sent to"). "Allow notifications?" stays with its page: it only pauses.
    state.exporter = rememberExporter(state)
    var attachFor by rememberSaveable { mutableStateOf<Int?>(null) }
    val attachPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val id = attachFor ?: return@rememberLauncherForActivityResult
        attachFor = null
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        if (state.attachHere?.invoke(id, uris) != true) attachAfterReturn(state, context, id, uris)
    }
    state.pickAttachments = { id ->
        attachFor = id
        attachPicker.launch(arrayOf("*/*"))
    }

    // Back from Settings or the Calendar goes to the notes, as Back from any
    // second place in an app does; only from the notes does it leave the
    // app. From the History, it goes back to the month first.
    androidx.activity.compose.BackHandler(
        enabled = state.openId == null && state.tab != Tab.NOTES && state.settingsPage == null,
    ) {
        if (state.tab == Tab.CALENDAR && state.showHistory) state.showHistory = false else state.tab = Tab.NOTES
    }

    // Each tab keeps what it remembers while it is out of sight: on a phone
    // an open note takes the tab's place, and the list built again on Back
    // came back at its top, its search empty -- the History's too.
    val tabsKept = rememberSaveableStateHolder()

    BoxWithConstraints(Modifier.fillMaxSize().background(palette.bg)) {
        val open = state.openId
        // Material's window widths: from a medium window (a phone on its side) the
        // bar becomes a rail down the left; from an expanded one the note opens
        // beside the notes or the calendar. Settings has no note to sit beside.
        val wide = maxWidth >= RAIL_FROM
        val panesFit = maxWidth >= TWO_PANES_FROM
        val twoPanes = panesFit && state.tab != Tab.SETTINGS
        val listWidth = (maxWidth * 0.38f).coerceIn(320.dp, 420.dp)
        val tabContent: @Composable () -> Unit = {
            tabsKept.SaveableStateProvider(state.tab.name) {
                when (state.tab) {
                    Tab.NOTES -> NotesScreen(state, onImportCode = { importing = true }, plusInRail = wide)
                    Tab.CALENDAR -> CalendarScreen(state)
                    Tab.SETTINGS -> SettingsScreen(state, backup, version,
                        openPrivacy = { openInBrowser(context, state, Links.PRIVACY) },
                        openReview = Links.STORE?.let { page -> { openInBrowser(context, state, page) } })
                }
            }
        }
        val goTo = { tab: Tab ->
            val show = {
                state.tab = tab
                state.settingsPage = null
                // A tab asked for is a tab shown, beside the note again.
                state.listAside = false
            }
            // On two panes the note stays open beside the notes and the
            // calendar; anywhere else the rail leaves it, saved -- as Back
            // would, and staying, as Back does, when it cannot be saved.
            if (state.openId != null && !(panesFit && tab != Tab.SETTINGS)) state.saveAndCloseNote(show) else show()
        }
        // Today asked for -- the reminder's bar or its notification: the
        // calendar on the day, the way the rail would go there.
        LaunchedEffect(state.todayAsked) {
            if (state.todayAsked > 0) {
                goTo(Tab.CALENDAR)
                state.showToday(Recurrence.formatDate(LocalDate.now()))
            }
        }
        // One shape at every width, rail, panes and bar each there or not, so
        // turning the phone moves the list and the editor without rebuilding them:
        // rebuilt, they lose the find bar, the cursor, unsaved words, the selection.
        val tabShown = open == null || (twoPanes && !state.listAside)
        // The guide's box due here, if any; while it shows, a screen reader is
        // given the box alone, as the eye is, the window dimmed under it.
        val guide = guideBox(state, listShown = state.tab == Tab.NOTES && tabShown, noteShown = open != null,
                             calendarShown = state.tab == Tab.CALENDAR && tabShown && open == null)
        Column(Modifier.fillMaxSize().then(
            if (guide != null) Modifier.clearAndSetSemantics { } else Modifier)) {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                if (wide) {
                    NavigationRail(
                        containerColor = palette.sidebar,
                        windowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
                            .only(WindowInsetsSides.Vertical + WindowInsetsSides.Start),
                        // The list's + at the rail's head, as the desktop's "+ New Note" heads
                        // its sidebar: over the list's foot it covered a card, the chosen one too.
                        // Its place kept while it steps aside, or the tabs below it jumped.
                        header = {
                            Box(Modifier.size(56.dp)) {
                                if (state.tab == Tab.NOTES && tabShown && !state.listSelecting) NewNoteButton(state)
                            }
                        },
                    ) {
                        for ((tab, label, mark) in TABS) {
                            NavigationRailItem(
                                selected = state.tab == tab,
                                onClick = { goTo(tab) },
                                modifier = tabTarget(state, tab),
                                icon = { TabMark(tab, mark) },
                                label = { OneLine(stringResource(label)) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = palette.text,
                                    selectedTextColor = palette.text,
                                    unselectedIconColor = palette.subtext,
                                    unselectedTextColor = palette.subtext,
                                    indicatorColor = palette.calendarHasNotes,
                                ),
                            )
                        }
                    }
                }
                // Beside the rail, the edges are kept here, once, for whatever is
                // drawn inside, and the editor's paddings find nothing to add; on a
                // phone each screen keeps its own.
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .then(if (!wide) Modifier else Modifier
                            .consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(
                                WindowInsetsSides.Top + WindowInsetsSides.End + WindowInsetsSides.Bottom))),
                ) {
                    Row(Modifier.fillMaxSize()) {
                        if (tabShown) {
                            Box(
                                (if (twoPanes) Modifier.width(listWidth) else Modifier.weight(1f))
                                    .fillMaxHeight()
                                    .then(if (wide) Modifier else Modifier.statusBarsPadding()),
                            ) { tabContent() }
                        }
                        if (twoPanes && tabShown) VerticalDivider(color = palette.hairline)
                        if (open != null) {
                            Box(Modifier.weight(1f).fillMaxHeight()) {
                                key(state.opening) { NoteEditor(state, open, beside = twoPanes) }
                            }
                        } else if (twoPanes) {
                            Box(Modifier.weight(1f).fillMaxHeight()) { NothingOpen(calendar = state.tab == Tab.CALENDAR) }
                        }
                    }
                }
            }
            // On a phone the note covers the bar, as it always has.
            if (!wide && open == null) {
                NavigationBar(containerColor = palette.sidebar) {
                    for ((tab, label, mark) in TABS) {
                        NavigationBarItem(
                            selected = state.tab == tab,
                            onClick = { goTo(tab) },
                            modifier = tabTarget(state, tab),
                            icon = { TabMark(tab, mark) },
                            // One line: at the largest letters on a 320 dp phone
                            // "Calendar" broke as "Calenda" / "r" ([OneLine]).
                            label = { OneLine(stringResource(label)) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = palette.text,
                                selectedTextColor = palette.text,
                                unselectedIconColor = palette.subtext,
                                unselectedTextColor = palette.subtext,
                                indicatorColor = palette.calendarHasNotes,
                            ),
                        )
                    }
                }
            }
        }
        // Above the bar at the bottom, and on a phone's list above the + too (half
        // over a button it reads as a mistake), and above the keyboard, which covers
        // both: under it, a word said while typing was drawn behind the keys.
        val listShown = state.tab == Tab.NOTES && tabShown
        val density = LocalDensity.current
        val keys = WindowInsets.ime.getBottom(density)
        val typing = keys > 0
        // And above the editor's foot on the keyboard -- its bar, "A new item…"
        // -- or a message covered them and took their taps for its four seconds;
        // kept below the status bar however tall that foot is.
        val footClear = (state.editorFootTop?.takeIf { open != null } ?: state.pageFootTop?.takeIf { open == null })?.let { top ->
            val below = maxOf(keys, WindowInsets.navigationBars.getBottom(density))
            with(density) { (constraints.maxHeight - below - top).coerceAtLeast(0f).toDp() }
                .coerceAtMost((maxHeight - with(density) { below.toDp() } - 160.dp).coerceAtLeast(0.dp))
        }
        // One host for a message: while a sheet or the template editor draws
        // the app's messages over the window, this one draws none, so each is
        // read out once ([MessagesShown]).
        if (!MessagesShown.elsewhere(state.snackbar)) SnackbarHost(
            state.snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = when {
                    typing || open != null && !twoPanes -> 8.dp
                    !wide -> if (listShown) 160.dp else 80.dp
                    else -> 16.dp
                }.let { rule -> if (footClear == null) rule else maxOf(rule, footClear + 8.dp) }),
        )
        guide?.let { GuideLayer(state, it) }
    }

    val code = state.incomingCode
    if (importing || code != null) {
        CodeImportDialog(state, code ?: "", onClose = { importing = false; state.incomingCode = null })
    }
    // Share -> PDF, for a note the PDF would leave part of: asked before anything is handed over.
    state.pdfQuestion?.let { PdfQuestionDialog(it, onAnswer = state::answerPdf) }
    // Files picked that the note already holds: asked before they are attached again.
    state.attachAgainQuestion?.let { question ->
        Ask(
            title = stringResource(R.string.attach_again_title),
            text = if (question.names.size == 1) stringResource(R.string.attach_again_one, quotedFile(question.names[0]))
                   else stringResource(R.string.attach_again_many,
                       question.names.take(10).joinToString("\n") { "• " + quotedFile(it) } +
                           if (question.names.size > 10) "\n… and ${question.names.size - 10} more" else ""),
            confirm = stringResource(R.string.attach_again_yes),
            onConfirm = { state.answerAttachAgain(true) },
            onDismiss = { state.answerAttachAgain(false) },
            dismiss = stringResource(R.string.attach_again_no),
        )
    }
    askBackup?.let { contents ->
        Ask(
            title = stringResource(R.string.import_notes_title),
            text = stringResource(R.string.import_notes_text),
            confirm = stringResource(R.string.continue_label),
            onConfirm = {
                askBackup = null
                // The list as it is now, taken here: a save made meanwhile
                // puts a new object in the live list rather than change one.
                val notebook = org.json.JSONArray().also { copy ->
                    state.load.raw?.let { raw -> for (i in 0 until raw.length()) copy.put(raw.opt(i)) }
                }
                val load = state.load
                val trashNow = load.trashRaw?.let { raw -> org.json.JSONArray().also { copy ->
                    for (i in 0 until raw.length()) copy.put(raw.opt(i)) } }
                val settingsNow = load.settings?.raw?.let { org.json.JSONObject(it.toString()) }
                // The names apply files by, adopted ones included (Importing.merged).
                val categories = Importing.merged(state.load.categories, contents.extras().categories,
                    contents.notes).map.keys
                // Worked out away from the screen: the plan, and how many look like
                // notes here, which normalizes every note of both notebooks -- 1.3 s
                // with the screen held still, a thousand notes each side.
                busy = context.getString(R.string.importing)
                scope.launch {
                    val ready = withContext(Dispatchers.Default) {
                        val fileOf = Importing.filesIn(state.attachments, contents.attachments)
                        val plan = Importing.plan(notebook, contents.notes, Importing.Source.BACKUP, categories, fileOf)
                        Triple(plan, contents, Importing.LookAlikes(notebook, plan) { update ->
                            Importing.bringsMore(notebook, plan, update, load, trashNow, settingsNow, contents.extras(), fileOf)
                        }.warm(plan))
                    }
                    busy = null
                    backupPlan = ready
                }
            },
            onDismiss = {
                askBackup = null
                contents.folder?.deleteRecursively()
            },
        )
    }
    backupPlan?.let { (plan, contents, alikes) ->
        // The unpacked backup leaves the cache however the questions end:
        // nothing of an import that was not taken is kept.
        ImportQuestions(state, plan, alikes, onCancel = {
            backupPlan = null
            contents.folder?.deleteRecursively()
        }) { answers ->
            finishImport(state, plan, answers, state.attachments, contents.extras())
            backupPlan = null
            contents.folder?.deleteRecursively()
        }
    }
}

/** A tab the guide points at -- Settings -- in the bar or the rail alike. */
@Composable
private fun tabTarget(state: AppState, tab: Tab): Modifier = when (tab) {
    Tab.SETTINGS -> Modifier.guideTarget(state, GuidePlace.SETTINGS)
    else -> Modifier
}

/** The three places, in the bar's order and the rail's; the calendar's mark is drawn ([TabMark]). */
private val TABS = listOf(
    Triple(Tab.NOTES, R.string.nav_notes, "≣"),
    Triple(Tab.CALENDAR, R.string.nav_calendar, ""),
    Triple(Tab.SETTINGS, R.string.nav_settings, "⚙"),
)

/**
 * A tab's mark, in the tab's colour. The calendar's is drawn in lines: its
 * glyph, 📅, is a coloured emoji that reads "July 17" beside two plain marks.
 * All three in one box: a glyph's line is taller than the drawing, and the
 * Calendar label sat higher than the other two.
 */
@Composable
private fun TabMark(tab: Tab, glyph: String) {
    Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
        if (tab == Tab.CALENDAR) Icon(CALENDAR_MARK, contentDescription = null, modifier = Modifier.size(24.dp))
        else Mark(glyph, 20.dp)
    }
}

/** A calendar page in lines: its frame, the band at its top, two rings. */
private val CALENDAR_MARK: ImageVector by lazy {
    ImageVector.Builder("calendar", 24.dp, 24.dp, 24f, 24f).path(
        stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f,
        strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
    ) {
        moveTo(4f, 6f); lineTo(20f, 6f); lineTo(20f, 20f); lineTo(4f, 20f); close()
        moveTo(4f, 10.5f); lineTo(20f, 10.5f)
        moveTo(8.5f, 3.5f); lineTo(8.5f, 7.5f)
        moveTo(15.5f, 3.5f); lineTo(15.5f, 7.5f)
    }.build()
}

/** Material's medium window: the rail. */
private val RAIL_FROM = 600.dp

/** Material's expanded window: the note beside the list. */
private val TWO_PANES_FROM = 840.dp

/**
 * The second pane before a note is picked: what it is for. Beside the
 * calendar it offered a + that is only on the list's tab, and a tap on the
 * words did nothing (the owner's phone, 2026-10-23).
 */
@Composable
private fun NothingOpen(calendar: Boolean) {
    val palette = LocalPalette.current
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(stringResource(if (calendar) R.string.pick_a_day_note else R.string.pick_a_note),
             color = palette.subtext, fontSize = 15.sp,
             textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** Whether the document at [uri] holds nothing -- a file the picker has just made. */
private fun isEmptyDocument(context: android.content.Context, uri: Uri): Boolean = try {
    context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)
        ?.use { c -> c.moveToFirst() && !c.isNull(0) && c.getLong(0) == 0L } ?: false
} catch (e: Exception) {
    false
}

/**
 * A backup the person picked, copied into the app's cache first -- a
 * document from a file picker can only be streamed, and the guards read
 * the archive's directory before unpacking anything -- then read.
 */
private fun readBackup(context: android.content.Context, uri: Uri): Backup.Read {
    val work = File(context.cacheDir, "import_" + System.currentTimeMillis())
    work.mkdirs()
    val zip = File(context.cacheDir, "import_" + System.currentTimeMillis() + ".zip")
    return try {
        context.contentResolver.openInputStream(uri)?.use { input ->
            zip.outputStream().use { input.copyTo(it, 1 shl 20) }
        } ?: return Backup.Read.Failed("That file couldn't be opened.")
        Backup.read(zip, work, free = context.cacheDir.usableSpace).also {
            if (it is Backup.Read.Failed) work.deleteRecursively()
        }
    } catch (e: Exception) {
        work.deleteRecursively()
        // A backup bigger than the room left fails here, while it is copied in.
        Backup.Read.Failed(Backup.unreadable(e, work))
    } catch (e: OutOfMemoryError) {
        // An Error, which the catch above lets through: a backup too big for
        // the phone ended the app. Its guard (Backup.memoryProblem) should
        // stop one first; this is the boundary for whatever gets past.
        work.deleteRecursively()
        Backup.Read.Failed("That file couldn't be read as a backup:\n${Files.TOO_LARGE}")
    } finally {
        zip.delete()
    }
}

/**
 * A page the app opens -- the privacy policy, or its Google Play page for a
 * review -- in the phone's browser or the store's app; a phone with neither
 * is told so. The app itself connects to nothing.
 */
private fun openInBrowser(context: android.content.Context, state: AppState, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: ActivityNotFoundException) {
        state.say(context.getString(R.string.no_browser))
    }
}
