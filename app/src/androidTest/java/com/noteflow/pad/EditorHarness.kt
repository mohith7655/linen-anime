package com.noteflow.pad

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Instrumentation
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Choreographer
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.test.platform.app.InstrumentationRegistry
import com.noteflow.pad.model.AppThemeMode
import com.noteflow.pad.model.NoteMeta
import com.noteflow.pad.model.NotebookChapters
import com.noteflow.pad.model.PageContent
import com.noteflow.pad.model.PageData
import com.noteflow.pad.model.UserPrefs
import com.noteflow.pad.ui.components.StylusCanvasView
import com.noteflow.pad.ui.screens.EditorScreen
import com.noteflow.pad.ui.theme.NoteFlowTheme
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Opens the real editor and sends it raw pen and finger events through the window. */
internal class EditorHarness : AutoCloseable {
    val inst: Instrumentation = InstrumentationRegistry.getInstrumentation()
    val app get() = inst.targetContext.applicationContext as NoteFlowApplication
    val density: Float get() = activity.resources.displayMetrics.density

    /** Every wait is this many times as long, for a slow emulator: `am instrument -e patience 3`. */
    val patience = InstrumentationRegistry.getArguments().getString("patience")?.toLongOrNull() ?: 1L
    lateinit var activity: MainActivity
        private set
    lateinit var canvas: StylusCanvasView
        private set
    private val notesBefore = app.localStore.loadNotes()
    private val prefsBefore = app.localStore.loadPrefs()
    var latestPrefs: UserPrefs = UserPrefs()
        private set

    init {
        // Menus and dialogs are separate windows; without this flag only the front one is listed.
        inst.uiAutomation.serviceInfo = inst.uiAutomation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
    }

    private fun start() {
        val intent = Intent(inst.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        activity = inst.startActivitySync(intent) as MainActivity
    }

    /** The whole app, starting in the library. */
    fun launch(prefs: UserPrefs): EditorHarness {
        app.localStore.savePrefs(prefs)
        start()
        standStill()
        return this
    }

    /** After opening a note in the library. */
    fun waitForPage(pages: Int = 1) {
        waitUntil("the page is on screen") {
            val found = find(activity.window.decorView)
            if (found != null && found.width > 0 && found.pages.size == pages) {
                canvas = found
                true
            } else false
        }
        settle(500)
    }

    /** Only the editor. Converting is on or off as [note] says, unless [prefs] are given. With a [width] it gets only a part of the screen. */
    fun open(
        note: NoteMeta,
        pages: List<PageData>,
        prefs: UserPrefs = UserPrefs(autoBeautify = note.autoBeautify),
        portrait: Boolean = true,
        theme: AppThemeMode = AppThemeMode.LIGHT,
        width: Dp? = null,
    ): EditorHarness {
        latestPrefs = prefs
        app.localStore.upsertNote(note)
        app.localStore.deleteNotePages(note.id)
        pages.forEach { app.localStore.savePage(note.id, it) }
        start()
        inst.runOnMainSync {
            activity.requestedOrientation =
                if (portrait) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            activity.setContent {
                var mode by remember { mutableStateOf(theme) }
                NoteFlowTheme(darkTheme = mode == AppThemeMode.DARK) {
                    val room = if (width == null) Modifier.fillMaxSize() else Modifier.fillMaxHeight().requiredWidth(width)
                    Box(room.windowInsetsPadding(WindowInsets.safeDrawing)) {
                        EditorScreen(
                            app = app,
                            initialNote = note,
                            initialPrefs = prefs,
                            themeMode = mode,
                            onThemeModeChange = { mode = it },
                            onHideSystemBars = activity::hideSystemBars,
                            onBack = {},
                            onPickImage = {},
                            onExportSharePdf = { _, _ -> },
                            onSaveDrivePdf = { _, _, _ -> },
                            onPrefsChanged = { latestPrefs = it },
                        )
                    }
                }
            }
        }
        // A notebook with chapters shows only the pages of the one that is open.
        val shown = NotebookChapters.visiblePagesFor(pages, 0).size
        waitUntil("the page is on screen") {
            val found = find(activity.window.decorView)
            val metrics = activity.resources.displayMetrics
            // The screen turns a moment before the page gets its new size.
            if (found != null && found.width > 0 && found.pages.size == shown && (width != null || (found.height > found.width) == portrait) &&
                (metrics.heightPixels > metrics.widthPixels) == portrait && activity.hasWindowFocus()
            ) {
                canvas = found
                true
            } else false
        }
        standStill()
        return this
    }

    /**
     * Waits until the screen has been seen at rest for a second. It turns before most tests, and the app gets its new size
     * long before that is over. Until then every control is reported where it is just then, so a tap would miss it.
     */
    private fun standStill() {
        // On a slow emulator the turn can begin late. Android takes a key only when no turn is waiting or playing, or after five seconds. This one does nothing.
        repeat(patience.toInt()) { inst.uiAutomation.injectInputEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_UNKNOWN), false) }
        val end = SystemClock.uptimeMillis() + 15_000 * patience
        var restsSince = 0L
        while (SystemClock.uptimeMillis() < end) {
            val metrics = activity.resources.displayMetrics
            val window = onMain { activity.window.decorView.run { Rect(0, 0, width, height) } }
            val reported = nodes().firstOrNull()?.let { n -> Rect().also(n::getBoundsInScreen) }
            val turned = (window.height() > window.width()) == (metrics.heightPixels > metrics.widthPixels)
            val now = SystemClock.uptimeMillis()
            when {
                !turned || reported != window -> restsSince = 0L
                restsSince == 0L -> restsSince = now
                now - restsSince >= 1000 * patience -> return
            }
            SystemClock.sleep(50)
        }
    }

    private fun find(view: View): StylusCanvasView? {
        if (view is StylusCanvasView) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) find(view.getChildAt(i))?.let { return it }
        return null
    }

    fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        inst.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    /** The toolbar icons never rest for long, so waiting for an idle main thread can hang. */
    fun settle(ms: Long = 250) {
        SystemClock.sleep(ms * patience)
        // What changed shows up in one of the next frames. A slow emulator can take seconds for one.
        if (patience > 1) repeat(3) { nextFrame() }
        inst.runOnMainSync {}
    }

    private fun nextFrame() {
        val begun = CountDownLatch(1)
        inst.runOnMainSync { Choreographer.getInstance().postFrameCallback { begun.countDown() } }
        begun.await(10, TimeUnit.SECONDS)
    }

    /** Draws the window once more, so that what has changed is really on the screen. A part that did not ask to be drawn again stays as it was. */
    private fun showNextFrame() {
        if (Build.VERSION.SDK_INT < 29) return
        val shown = CountDownLatch(1)
        inst.runOnMainSync {
            val window = activity.window.decorView
            window.viewTreeObserver.registerFrameCommitCallback { shown.countDown() }
            window.invalidate()
        }
        shown.await(5, TimeUnit.SECONDS)
    }

    fun waitUntil(what: String, timeoutMs: Long = 8000, test: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + timeoutMs * patience
        while (SystemClock.uptimeMillis() < end) {
            if (onMain(test)) return
            SystemClock.sleep(40)
        }
        throw AssertionError("Timed out waiting until $what")
    }

    fun content(page: Int = 0): PageContent = onMain { canvas.pages[page].content }

    /** Zoom the way the toolbar does, then return the scale reached. */
    fun zoomTo(target: Float): Float {
        onMain { canvas.stepZoom(target / canvas.zoom) }
        settle(300)
        return onMain { canvas.zoom }
    }

    /** Page units to screen pixels. */
    fun screen(x: Float, y: Float): Pair<Float, Float> = onMain {
        val at = IntArray(2)
        canvas.getLocationOnScreen(at)
        // Two probes inside the visible page give the exact mapping without reading private layout state.
        val cx = canvas.width * 0.5f
        val cy = canvas.height * 0.5f
        val probe = canvas.screenToPageCoords(cx, cy) ?: error("No page in the middle of the canvas")
        (at[0] + cx + (x - probe.second) * canvas.zoom) to (at[1] + cy + (y - probe.third) * canvas.zoom)
    }

    fun visibleCenter(): Pair<Float, Float> = onMain {
        canvas.screenToPageCoords(canvas.width * 0.5f, canvas.height * 0.5f)!!.let { it.second to it.third }
    }

    fun inject(
        action: Int, x: Float, y: Float, downTime: Long, tool: Int = MotionEvent.TOOL_TYPE_STYLUS, sync: Boolean = true, major: Float = 8f,
        at: Long = SystemClock.uptimeMillis(),
    ) {
        val stylus = tool == MotionEvent.TOOL_TYPE_STYLUS || tool == MotionEvent.TOOL_TYPE_ERASER
        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = tool })
        val coords = arrayOf(
            MotionEvent.PointerCoords().apply {
                this.x = x
                this.y = y
                pressure = if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) 0f else 0.6f
                size = 0.04f
                touchMajor = major
                touchMinor = major * 0.8f
            },
        )
        val event = MotionEvent.obtain(
            downTime, at, action, 1, props, coords, 0, 0, 1f, 1f, 0, 0,
            if (stylus) InputDevice.SOURCE_STYLUS or InputDevice.SOURCE_TOUCHSCREEN else InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        try {
            inst.uiAutomation.injectInputEvent(event, sync)
        } finally {
            event.recycle()
        }
    }

    /**
     * @param at when it is meant to come down. Android holds back what a test taps as long as anything on the screen moves.
     *   So taps that quickly follow each other need the times that a hand would have.
     */
    fun tap(x: Float, y: Float, tool: Int = MotionEvent.TOOL_TYPE_STYLUS, holdMs: Long = 45, sync: Boolean = true, at: Long? = null) {
        val t = at ?: SystemClock.uptimeMillis()
        inject(MotionEvent.ACTION_DOWN, x, y, t, tool, sync, at = t)
        SystemClock.sleep(holdMs)
        inject(MotionEvent.ACTION_UP, x, y, t, tool, sync, at = at?.plus(holdMs) ?: SystemClock.uptimeMillis())
    }

    /** A finger, a hand or the pen on the screen, when there is more than one of them. */
    class Contact(val id: Int, val tool: Int, var x: Float, var y: Float, val major: Float = 8f)

    /** Sends [action] for all [contacts] that are on the screen. [who] is the one that has just come or goes. */
    fun injectAll(action: Int, contacts: List<Contact>, who: Contact, downTime: Long) {
        val props = contacts.map { c -> MotionEvent.PointerProperties().apply { id = c.id; toolType = c.tool } }.toTypedArray()
        val coords = contacts.map { c ->
            MotionEvent.PointerCoords().apply {
                x = c.x
                y = c.y
                pressure = 0.6f
                size = 0.04f
                touchMajor = c.major
                touchMinor = c.major * 0.8f
            }
        }.toTypedArray()
        val which = if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP) {
            action or (contacts.indexOf(who) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        } else action
        val event = MotionEvent.obtain(
            downTime, SystemClock.uptimeMillis(), which, contacts.size, props, coords, 0, 0, 1f, 1f, 0, 0,
            InputDevice.SOURCE_STYLUS or InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        try {
            if (!inst.uiAutomation.injectInputEvent(event, true)) throw AssertionError("Android did not take $event")
        } finally {
            event.recycle()
        }
    }

    /** One pen stroke given in screen pixels. */
    fun drag(points: List<Pair<Float, Float>>, tool: Int = MotionEvent.TOOL_TYPE_STYLUS, stepMs: Long = 5) {
        val t = SystemClock.uptimeMillis()
        inject(MotionEvent.ACTION_DOWN, points.first().first, points.first().second, t, tool)
        for ((x, y) in points.drop(1)) {
            SystemClock.sleep(stepMs)
            inject(MotionEvent.ACTION_MOVE, x, y, t, tool)
        }
        SystemClock.sleep(stepMs)
        inject(MotionEvent.ACTION_UP, points.last().first, points.last().second, t, tool)
    }

    /** Write strokes given in page units, with a short lift between them. */
    fun write(strokes: List<List<Pair<Float, Float>>>, liftMs: Long = 60, stepMs: Long = 4) {
        for (s in strokes) {
            drag(s.map { (x, y) -> screen(x, y) }, stepMs = stepMs)
            SystemClock.sleep(liftMs)
        }
    }

    // --- Finding controls the way an accessibility service does ---

    private fun nodes(): List<AccessibilityNodeInfo> {
        val out = mutableListOf<AccessibilityNodeInfo>()
        // The cached tree can stay stale while the toolbar icons keep moving.
        if (Build.VERSION.SDK_INT >= 34) inst.uiAutomation.clearCache()
        fun walk(n: AccessibilityNodeInfo?) {
            n ?: return
            out += n
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        val windows = inst.uiAutomation.windows
        if (windows.isEmpty()) walk(inst.uiAutomation.rootInActiveWindow) else windows.forEach { w ->
            val root = w.root
            if (root != null && root.packageName == inst.targetContext.packageName) walk(root)
        }
        return out
    }

    fun labels(): List<Pair<String, Rect>> = nodes().mapNotNull { n ->
        val label = (n.contentDescription ?: n.text)?.toString()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        label to Rect().also(n::getBoundsInScreen)
    }

    fun boundsOf(label: String, partial: Boolean = false): Rect? =
        labels().firstOrNull { (l, r) -> !r.isEmpty && if (partial) l.contains(label, true) else l.equals(label, true) }?.second

    fun shows(label: String, partial: Boolean = true) = boundsOf(label, partial) != null

    /** Whether a switch is on. */
    @Suppress("DEPRECATION")
    fun isOn(label: String): Boolean {
        // The name of a switch can be on the switch itself or on something inside it.
        fun named(n: AccessibilityNodeInfo): Boolean = (n.contentDescription ?: n.text)?.toString().equals(label, true) ||
            (0 until n.childCount).any { i -> n.getChild(i)?.let(::named) == true }
        val node = nodes().firstOrNull { it.isCheckable && named(it) }
        return (node ?: throw AssertionError("No switch called \"$label\"")).isChecked
    }

    /** Reads something from the screen until it is as [expected], or for four seconds. A new panel is reported a little late when the computer is busy. */
    fun <T> soon(expected: (T) -> Boolean, read: () -> T): T {
        val end = SystemClock.uptimeMillis() + 4000 * patience
        var seen = read()
        while (!expected(seen) && SystemClock.uptimeMillis() < end) {
            SystemClock.sleep(100)
            seen = read()
        }
        return seen
    }

    /** Where a control is, as soon as it is on screen. */
    fun placeOf(label: String, partial: Boolean = false): Rect = soon({ it != null }) { boundsOf(label, partial) }
        ?: throw AssertionError("No control called \"$label\". On screen: ${labels().map { it.first }}")

    fun click(label: String, partial: Boolean = false, tool: Int = MotionEvent.TOOL_TYPE_FINGER) {
        val b = placeOf(label, partial)
        tap(b.exactCenterX(), b.exactCenterY(), tool)
        settle(350)
    }

    /** The bar with the pages, the wand and the zoom is hidden until it is asked for. */
    fun showSecondBar() {
        if (shows("Hide second bar", false)) return
        click("Show second bar")
        placeOf("Zoom in")
        settle(200)
    }

    /** Puts [text] into the field that is open for typing. */
    fun type(text: String) {
        val field = soon({ it != null }) { nodes().firstOrNull { it.isEditable } } ?: throw AssertionError("Nothing to type into")
        val words = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        if (!field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, words)) throw AssertionError("Could not type: $text")
        settle(350)
    }

    fun screenshot(name: String) {
        repeat(2) { showNextFrame() }
        val bmp = inst.uiAutomation.takeScreenshot() ?: return
        val dir = File(inst.targetContext.getExternalFilesDir(null), "shots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    override fun close() {
        if (::activity.isInitialized) {
            inst.runOnMainSync { activity.finish() }
            SystemClock.sleep(300)
        }
        val known = notesBefore.map { it.id }
        for (made in app.localStore.loadNotes().filterNot { it.id in known }) app.localStore.deleteNotePages(made.id)
        app.localStore.saveNotes(notesBefore)
        app.localStore.savePrefs(prefsBefore)
    }
}
