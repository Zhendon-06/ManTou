package com.hfad.mantou.view

import android.app.UiAutomation
import android.content.Intent
import android.graphics.Color
import android.graphics.Point
import android.graphics.Rect
import android.view.InputDevice
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.GeneralClickAction
import androidx.test.espresso.action.GeneralSwipeAction
import androidx.test.espresso.action.Press
import androidx.test.espresso.action.Swipe
import androidx.test.espresso.action.Tap
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hfad.mantou.R
import com.hfad.mantou.data.database.AppDatabase
import com.hfad.mantou.data.repository.ChatRepository
import com.hfad.mantou.service.HarnessForegroundService
import com.hfad.mantou.utils.linux.AndroidLinuxWorkspace
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class ChatComposerInstrumentedTest {
    @Test
    fun expandedAndCompactComposerSurfacesStayWhiteAboveASoftShadow(): Unit = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val hasShell = AndroidLinuxWorkspace.isAvailable(context)
        val repository = ChatRepository(AppDatabase.getDatabase(context).chatDao())
        val session = repository.createSession("Composer surface color test")
        val launch = Intent(context, MainActivity::class.java)
            .putExtra(HarnessForegroundService.EXTRA_SESSION_ID, session)
        try {
            repeat(20) { repository.addAssistantMessage(session, "用于验证底部颜色的消息 ${it + 1}") }
            ActivityScenario.launch<MainActivity>(launch).use { scenario ->
                scenario.await {
                    findViewById<RecyclerView>(R.id.rvChat)?.adapter?.itemCount == 20 &&
                        findViewById<EditText>(R.id.etInput)?.isLaidOut == true
                }
                val inputSample = Point()
                val inputEdge = Point()
                val outside = Point()
                val canvasColor = context.getColor(R.color.mt_background)
                val density = context.resources.displayMetrics.density
                scenario.onActivity { activity ->
                    val chat = activity.findViewById<RecyclerView>(R.id.rvChat)
                    val editor = activity.findViewById<EditText>(R.id.etInput)
                    val origin = IntArray(2)
                    chat.getLocationOnScreen(origin)
                    outside.set(origin[0] + (density * 3).roundToInt(), origin[1] + chat.height * 3 / 4)
                    editor.getLocationOnScreen(origin)
                    inputSample.set(origin[0] + editor.width * 3 / 4, origin[1] + editor.height / 2)
                    val editorContent = editor.parent as View
                    editorContent.getLocationOnScreen(origin)
                    inputEdge.set(inputSample.x, origin[1] + editorContent.height)
                    chat.setBackgroundColor(canvasColor)
                }
                val workspace = automation.awaitCapsuleBounds(COMPOSER_WORKSPACE_TAG)
                val shell = if (hasShell) automation.awaitCapsuleBounds(COMPOSER_SHELL_TAG) else null
                automation.assertSurfaceDepth(
                    canvasColor, density, outside, inputEdge,
                    listOfNotNull(inputSample, workspace.surfaceSample(), shell?.surfaceSample())
                )

                swipeMessages(from = 0.49f, to = 0.24f)
                val compact = automation.awaitCompactRow(hasShell)
                automation.assertSurfaceDepth(
                    canvasColor, density, outside, Point(compact.editor.centerX(), compact.editor.bottom),
                    listOfNotNull(compact.editor.surfaceSample(), compact.workspace.surfaceSample(), compact.shell?.surfaceSample())
                )
            }
        } finally {
            repository.deleteSession(session)
        }
    }

    @Test
    fun draggingInEitherDirectionCollapsesComposerAndOneTapRestoresDraftAndKeyboard(): Unit = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val hasShell = AndroidLinuxWorkspace.isAvailable(context)
        val repository = ChatRepository(AppDatabase.getDatabase(context).chatDao())
        val session = repository.createSession("Chat composer test")
        try {
            repeat(20) { repository.addAssistantMessage(session, "用于验证上下滚动的消息 ${it + 1}") }
            val launch = Intent(context, MainActivity::class.java)
                .putExtra(HarnessForegroundService.EXTRA_SESSION_ID, session)
            ActivityScenario.launch<MainActivity>(launch).use { scenario ->
                scenario.await {
                    findViewById<RecyclerView>(R.id.rvChat)?.adapter?.itemCount == 20 &&
                        findViewById<EditText>(R.id.etInput)?.isLaidOut == true
                }
                tapCapsule(automation.awaitCapsuleBounds(COMPOSER_WORKSPACE_TAG))
                scenario.assertWorkspacePickerOnChat()
                val draft = "未发送的草稿"
                onView(withId(R.id.etInput)).perform(replaceText(draft))
                var expandedHeight = 0
                scenario.onActivity { activity ->
                    expandedHeight = activity.findViewById<View>(R.id.inputContainer).height
                }
                swipeMessages(from = 0.49f, to = 0.24f)
                val firstRow = automation.awaitCompactRow(hasShell)
                scenario.await { findViewById<View>(R.id.inputContainer).height < expandedHeight }

                tapCapsule(firstRow.editor)
                scenario.await { findViewById<EditText>(R.id.etInput)?.hasFocus() == true && isKeyboardVisible() }
                scenario.onActivity { activity ->
                    assertEquals(draft, activity.findViewById<EditText>(R.id.etInput).text.toString())
                }

                swipeMessages(from = 0.24f, to = 0.49f)
                scenario.await { !isKeyboardVisible() }
                val secondRow = automation.awaitCompactRow(hasShell)
                if (secondRow.shell != null) {
                    val monitor = instrumentation.addMonitor(LinuxShellActivity::class.java.name, null, false)
                    try {
                        tapCapsule(secondRow.shell)
                        val shell = monitor.waitForActivityWithTimeout(8_000)
                        assertNotNull(shell)
                        instrumentation.runOnMainSync { shell?.finish() }
                    } finally {
                        instrumentation.removeMonitor(monitor)
                    }
                    scenario.await { window.decorView.hasWindowFocus() }
                }
                tapCapsule(secondRow.workspace)
                scenario.assertWorkspacePickerOnChat()
                automation.awaitCompactRow(hasShell)
            }
        } finally {
            repository.deleteSession(session)
        }
    }

    private data class CompactRow(val workspace: Rect, val editor: Rect, val shell: Rect?)

    private fun Rect.surfaceSample(): Point = Point(centerX(), top + height() / 5)

    private suspend fun UiAutomation.assertSurfaceDepth(
        canvasColor: Int,
        density: Float,
        outside: Point,
        editorEdge: Point,
        surfaces: List<Point>
    ): Unit = withTimeout(12_000) {
        while (true) {
            val frame = takeScreenshot()
            if (frame != null) {
                try {
                    if (frame.getPixel(outside.x, outside.y) == canvasColor) {
                        for (point in surfaces) assertEquals(Color.WHITE, frame.getPixel(point.x, point.y))
                        val near = Color.red(frame.getPixel(editorEdge.x, editorEdge.y + (3 * density).roundToInt()))
                        val far = Color.red(frame.getPixel(editorEdge.x, editorEdge.y + (10 * density).roundToInt()))
                        val canvas = Color.red(canvasColor)
                        assertTrue("Expected a subtle shadow on the gray canvas, got $near over $canvas", near in (canvas - 29)..(canvas - 5))
                        assertTrue("Expected the shadow to fade below the editor, got $near then $far", far >= near + 3 && far <= canvas)
                        break
                    }
                } finally {
                    frame.recycle()
                }
            }
            delay(75)
        }
    }

    private suspend fun ActivityScenario<MainActivity>.assertWorkspacePickerOnChat() {
        onView(withId(R.id.tvPickerTitle)).check(matches(isDisplayed()))
        onView(withId(R.id.btnUseDirectory)).check(matches(isDisplayed()))
        pressBack()
        await { window.decorView.hasWindowFocus() && findViewById<View>(R.id.chatTab).isSelected }
    }

    private suspend fun UiAutomation.awaitCapsuleBounds(tag: String): Rect = withTimeout(12_000) {
        var bounds = composerNode(tag)?.bounds()
        while (bounds == null || bounds.isEmpty) {
            delay(50)
            bounds = composerNode(tag)?.bounds()
        }
        bounds
    }

    private suspend fun UiAutomation.awaitCompactRow(hasShell: Boolean): CompactRow = withTimeout(12_000) {
        var row: CompactRow? = null
        while (row == null) {
            val workspace = composerNode(COMPOSER_WORKSPACE_TAG)?.bounds()
            val shell = composerNode(COMPOSER_SHELL_TAG)?.bounds()
            val editor = composerNode(COMPOSER_PREVIEW_TAG)?.bounds()
            if (workspace != null && editor != null && workspace.width() == workspace.height() &&
                workspace.top == editor.top && workspace.right < editor.left &&
                (!hasShell || (shell != null && shell.width() == shell.height() &&
                    shell.top == editor.top && editor.right < shell.left))
            ) row = CompactRow(workspace, editor, shell)
            else delay(50)
        }
        row
    }

    private fun tapCapsule(target: Rect) {
        onView(withId(R.id.inputContainer)).perform(GeneralClickAction(
            Tap.SINGLE, { floatArrayOf(target.exactCenterX(), target.exactCenterY()) }, Press.FINGER,
            InputDevice.SOURCE_TOUCHSCREEN, 0
        ))
    }

    private fun UiAutomation.composerNode(tag: String): AccessibilityNodeInfo? =
        rootInActiveWindow?.findComposerNode(tag)

    private fun AccessibilityNodeInfo.findComposerNode(tag: String): AccessibilityNodeInfo? {
        if (viewIdResourceName == tag) return this
        for (index in 0 until childCount) getChild(index)?.findComposerNode(tag)?.let { return it }
        return null
    }

    private fun AccessibilityNodeInfo.bounds(): Rect = Rect().also { getBoundsInScreen(it) }

    private fun swipeMessages(from: Float, to: Float) {
        onView(withId(R.id.rvChat)).perform(GeneralSwipeAction(
            Swipe.FAST,
            { view -> swipePoint(view, from) },
            { view -> swipePoint(view, to) },
            Press.FINGER
        ))
    }

    private fun swipePoint(view: View, heightFraction: Float): FloatArray {
        val position = IntArray(2)
        view.getLocationOnScreen(position)
        return floatArrayOf(position[0] + view.width / 2f, position[1] + view.height * heightFraction)
    }

    private fun MainActivity.isKeyboardVisible(): Boolean =
        ViewCompat.getRootWindowInsets(window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true

    private suspend fun ActivityScenario<MainActivity>.await(condition: MainActivity.() -> Boolean) {
        withTimeout(12_000) {
            var ready = false
            while (!ready) {
                onActivity { ready = it.condition() }
                if (!ready) delay(50)
            }
        }
    }
}
