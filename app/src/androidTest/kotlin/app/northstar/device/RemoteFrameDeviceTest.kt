package app.northstar.device

import android.content.Context
import android.content.Intent
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.northstar.MainActivity
import app.northstar.core.remote.RemoteKeys
import app.northstar.modules.Modules
import app.northstar.settings.ScreenOrientation
import app.northstar.settings.Settings
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import app.northstar.gpx.GpxRepository
import app.northstar.ui.SettingsCategory
import app.northstar.ui.lastSettingsCategory
import java.io.File
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The handlebar remote's yellow frame on a 7" landscape screen, driven by the broadcasts of DMD's cable service: which
 * button is framed after each push of the joystick, on both dashboards, in the settings and in dialogs.
 */
@RunWith(AndroidJUnit4::class)
class RemoteFrameDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var app: ActivityScenario<MainActivity>

    @Before
    fun open() {
        shell("wm size 800x1280"); shell("wm density 213")
        shell("settings put secure immersive_mode_confirmations confirmed") // Android's "Viewing full screen" would take the keys
        shell("wm set-ignore-orientation-request false")
        Settings(context).apply { orientation = ScreenOrientation.LANDSCAPE; dashboard = true; appsDashboard = true }
        instrumentation.runOnMainSync { Modules.setEnabled(Modules.all.first { it.id == "remote" }, true) }
        lastSettingsCategory = SettingsCategory.DASHBOARD // stays while the app runs, from one test to the next
        app = ActivityScenario.launch(MainActivity::class.java)
        waitUntil("the dashboard") { shown("Exit") }
        // On a new device the menu can open by itself (no maps yet): start from the dashboard
        repeat(3) { if (shown("Back")) { shell("input keyevent 4"); pause(800) } }
    }

    @After
    fun close() { app.close(); shell("wm size reset"); shell("wm density reset") }

    @Test
    fun dashboardOneStepPerPush() {
        assertEquals(null, framed())
        push(RIGHT); assertFramed("GPX")                    // the first push only shows the frame
        push(RIGHT); assertFramed("SOS")
        // Held for 2 s: one step
        down(RIGHT); pause(2_000); up(RIGHT); assertFramed("Apps")
        // Rolled from right to down and up without the middle: one step
        down(RIGHT); down(DOWN); up(RIGHT); down(LEFT); up(DOWN); up(LEFT); assertFramed("Settings")
        push(RIGHT); push(RIGHT); assertFramed("Exit")      // stops at the edge
        push(UP); assertFramed("Reset")
        push(LEFT); push(RIGHT); assertFramed("Reset")       // the engine lamp and back
        push(UP); assertTrue(framed().orEmpty(), framed().orEmpty().contains("Trip 2"))
        push(B); assertEquals(null, framed())
    }

    @Test
    fun frameGoesAwayByItself() {
        push(RIGHT); assertFramed("GPX")
        pause(11_000)
        assertEquals(null, framed())
        push(LEFT); assertFramed("GPX")
    }

    @Test
    fun touchTakesTheFrameAway() {
        push(RIGHT); assertFramed("GPX")
        shell("input tap 640 200") // the speed, not a button
        waitUntil("the frame is gone") { framed() == null }
        push(RIGHT); assertFramed("GPX")
    }

    /** The same over Bluetooth: the remote is a keyboard. */
    @Test
    fun bluetoothKeys() {
        push(RIGHT); assertFramed("GPX")
        shell("input keyevent $RIGHT"); assertFramed("SOS")
        pause(300)
        shell("input keyevent $RIGHT"); assertFramed("Apps")
        shell("input keyevent $B"); waitUntil("the frame is gone") { framed() == null }
    }

    @Test
    fun resetKeepsTheFrame() {
        push(RIGHT); repeat(4) { push(RIGHT) }; push(UP); assertFramed("Reset")
        push(A); assertFramed("Cancel")
        push(A); assertFramed("Reset")
    }

    @Test
    fun exitAsksFirst() {
        push(RIGHT); repeat(4) { push(RIGHT) }; assertFramed("Exit")
        push(A)
        waitUntil("the question") { shown("Exit Northstar?") }
        pause(1_000) // the question's window takes the keys a moment after it is drawn
        push(RIGHT); push(DOWN)
        assertTrue(framed().orEmpty(), framed() in listOf("Close", "Cancel", "Exit"))
        push(B)
        waitUntil("the question is closed") { !shown("Exit Northstar?") }
        assertTrue(shown("Settings"))
    }

    @Test
    fun appsDashboard() {
        push(RIGHT); push(LEFT); push(LEFT); assertFramed("Home")
        push(A)
        waitUntil("the apps dashboard") { shown("Choose widget") }
        assertFramed("Home")
        push(UP); assertFramed("Add app")
        push(RIGHT); assertFramed("Choose widget")
        push(LEFT); assertFramed("Add app")
        push(DOWN); push(DOWN)
        assertTrue(framed().orEmpty(), framed() in listOf("Home", "Map", "GPX", "SOS", "Apps", "Settings", "Exit"))
    }

    @Test
    fun settingsAndTheirDialogs() {
        push(RIGHT); repeat(3) { push(RIGHT) }; assertFramed("Settings")
        push(A)
        waitUntil("the settings") { shown("Dashboard & screen") }
        pause(800)
        assertNotEquals("the frame moves into the menu", null, framed())
        // Down the rail; the dashboard behind never gets the frame
        val seen = (1..25).map { push(DOWN); framed() }
        assertTrue("$seen", seen.none { it == null || it == "Reset" || it == "GPX" || it == "Exit" })
        push(RIGHT)
        val before = framed()
        push(ROCKER_UP)
        assertNotEquals("the rocker pages through the list", before, framed())
        push(B)
        waitUntil("the dashboard again") { !shown("Dashboard & screen") }
    }

    /** Whatever the frame stops at has to show it: Material's own buttons don't by themselves. */
    @Test
    fun everySettingsPageShowsTheFrame() {
        push(RIGHT); repeat(3) { push(RIGHT) }; push(A)
        waitUntil("the settings") { shown("Dashboard & screen") }
        pause(800)
        val unseen = mutableListOf<String>()
        for (c in SettingsCategory.entries) {
            onMain { click(c.title) }; pause(500)
            for (i in 1..12) { push(if (i == 1) RIGHT else DOWN); if (!drawn()) unseen += "${c.title}: ${framed()}" }
        }
        assertEquals("focused, but no frame to see", emptyList<String>(), unseen.distinct())
    }

    @Test
    fun gpxPageShowsTheFrame() {
        app.close()
        // A made-up track in the Atlantic, followed
        val repo = GpxRepository(context)
        if (repo.loadAll().isEmpty()) repo.importFile(File(context.cacheDir, "Test track.gpx").apply { writeText(TRACK) })
        repo.activeKey = "Test track.gpx#0"
        app = ActivityScenario.launch(MainActivity::class.java)
        waitUntil("the dashboard") { shown("Exit") }
        pause(1_000)
        push(RIGHT); push(A)
        waitUntil("the track") { shown("Following") }
        pause(800)
        val seen = (1..8).map { push(DOWN); assertTrue("focused, but no frame to see: ${framed()}", drawn()); framed() }
        assertTrue("the frame gets down to the track: $seen", seen.any { it.orEmpty().contains("Test track") || it in listOf("Reverse or stop", "Track info", "Delete file") })
        for (button in listOf("Track info", "Delete file", "Back")) {
            onMain { nodes().first { button in words(it) }.config[SemanticsActions.RequestFocus].action!!.invoke() }
            assertTrue("focused, but no frame to see: $button", drawn())
        }
        // The question takes the frame along, first to the answer that keeps the file, and gives it back
        onMain { nodes().first { "Delete file" in words(it) }.config[SemanticsActions.RequestFocus].action!!.invoke() }
        assertFramed("Delete file")
        push(A); assertFramed("Cancel")
        push(A); assertFramed("Delete file"); assertTrue("the file is still there", shown("Following"))
    }

    /** Upright there is the map with a bar: the joystick moves the map. The menu is a window of its own. */
    @Test
    fun portrait() {
        app.close()
        Settings(context).orientation = ScreenOrientation.PORTRAIT
        app = ActivityScenario.launch(MainActivity::class.java)
        waitUntil("the dashboard") { shown("Settings") }
        pause(1_000)
        push(RIGHT)
        waitUntil("the crosshair: upright the joystick moves the map") { shown("Menu for this point") }
        onMain { click("Settings") }
        waitUntil("the settings") { shown("Dashboard & screen") }
        pause(1_000)
        push(DOWN); push(RIGHT); push(DOWN)
        assertNotEquals("the frame moves in the menu", null, framed()); assertTrue("no frame to see on ${framed()}", drawn())
        push(B)
        waitUntil("the dashboard again") { !shown("Dashboard & screen") }
    }

    @Test
    fun mapAloneStillMovesWithTheJoystick() {
        push(RIGHT); push(LEFT); assertFramed("Map")
        push(A)
        waitUntil("the map alone") { !shown("Exit") }
        push(RIGHT)
        waitUntil("the crosshair") { shown("Menu for this point") }
    }

    // ---- the remote ----

    private fun send(extra: String, key: Int) = context.sendBroadcast(Intent("com.thorkracing.wireddevices.keypress").putExtra(extra, key))
    private fun down(key: Int) { send("key_press", key); pause(120) }
    private fun up(key: Int) { send("key_release", key); pause(400) }
    private fun push(key: Int) { down(key); up(key) }

    // ---- the screen ----

    private fun assertFramed(label: String) {
        val end = SystemClock.elapsedRealtime() + 3_000
        while (framed() != label && SystemClock.elapsedRealtime() < end) pause(100)
        assertEquals(label, framed())
    }

    /** What the framed button says, null = no frame. */
    private fun framed(): String? = onMain {
        val node = nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.Focused) == true && it.config.getOrNull(SemanticsActions.OnClick) != null }
        node?.let { n -> words(n).ifEmpty { listOf("?") }.distinct().joinToString(" ") }.also { Log.i("RemoteFrameTest", "framed: $it") }
    }

    private fun click(label: String) = nodes().first { n -> label in words(n) && n.config.getOrNull(SemanticsActions.OnClick) != null }
        .config[SemanticsActions.OnClick].action!!.invoke()

    /** The yellow frame is on the screen at the framed button. */
    private fun drawn(): Boolean {
        repeat(5) {
            pause(150)
            val box = onMain {
                for (root in WindowInspector.getGlobalWindowViews().reversed().flatMap(::roots)) {
                    val n = root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).firstOrNull { it.config.getOrNull(SemanticsProperties.Focused) == true } ?: continue
                    val at = IntArray(2).also { (root as View).getLocationOnScreen(it) }
                    val b = n.boundsInRoot
                    return@onMain Rect(b.left.toInt() + at[0], b.top.toInt() + at[1], b.right.toInt() + at[0], b.bottom.toInt() + at[1])
                }
                null
            } ?: return false
            val shot = instrumentation.uiAutomation.takeScreenshot()?.copy(Bitmap.Config.ARGB_8888, false) ?: return@repeat
            box.inset(-12, -12)
            if (!box.intersect(0, 0, shot.width, shot.height)) return false
            val px = IntArray(box.width() * box.height()).also { shot.getPixels(it, 0, box.width(), box.left, box.top, box.width(), box.height()) }
            if (px.count { abs(Color.red(it) - 0xFF) < 12 && abs(Color.green(it) - 0xC9) < 12 && abs(Color.blue(it) - 0x4D) < 16 } > 150) return true
        }
        return false
    }

    private fun shown(label: String) = onMain { nodes().any { n -> label in words(n) } }

    private fun words(n: SemanticsNode): List<String> =
        n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
            listOfNotNull(n.config.getOrNull(SemanticsActions.OnClick)?.label)

    private fun nodes(): List<SemanticsNode> = WindowInspector.getGlobalWindowViews().reversed().flatMap(::roots)
        .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }

    private fun roots(v: View): List<RootForTest> = when {
        !v.isShown -> emptyList()
        v is RootForTest -> listOf(v)
        v is ViewGroup -> (0 until v.childCount).flatMap { roots(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun waitUntil(what: String, ok: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 20_000
        while (!ok()) { check(SystemClock.elapsedRealtime() < end) { "waited too long: $what" }; pause(200) }
    }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun pause(ms: Long) = SystemClock.sleep(ms)

    private fun shell(command: String) {
        val out = instrumentation.uiAutomation.executeShellCommand(command)
        ParcelFileDescriptor.AutoCloseInputStream(out).use { it.readBytes() }
    }

    private companion object {
        val TRACK = """<?xml version="1.0"?><gpx version="1.1" xmlns="http://www.topografix.com/GPX/1/1"><trk><name>Test track</name><trkseg>""" +
            (0..50).joinToString("") { """<trkpt lat="${40.0 + it * 0.001}" lon="-40.0"/>""" } + "</trkseg></trk></gpx>"
        const val UP = RemoteKeys.DPAD_UP
        const val DOWN = RemoteKeys.DPAD_DOWN
        const val LEFT = RemoteKeys.DPAD_LEFT
        const val RIGHT = RemoteKeys.DPAD_RIGHT
        const val A = RemoteKeys.ENTER
        const val B = RemoteKeys.ESCAPE
        const val ROCKER_UP = RemoteKeys.F6
    }
}
