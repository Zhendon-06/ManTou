package com.hfad.mantou.utils.linux

import android.app.Instrumentation
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hfad.mantou.R
import com.hfad.mantou.data.database.AppDatabase
import com.hfad.mantou.data.repository.ChatRepository
import com.hfad.mantou.service.HarnessForegroundService
import com.hfad.mantou.view.MainActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class ChatArtifactCardInstrumentedTest {
    @Test
    fun savedArtifactsAppearUnderTheBodyAndUseTheFileChooser() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val repository = ChatRepository(AppDatabase.getDatabase(context).chatDao())
        val session = repository.createSession("Artifact card regression")
        val videoName = "示例-${UUID.randomUUID()}.mp4"
        val videoPath = "/linux/$videoName"
        val textName = "报告 [1](草稿).txt"
        val videoBytes = byteArrayOf(1, 2, 3, 4)
        val chooser = AtomicReference<Intent>()
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action != Intent.ACTION_CHOOSER) return null
                chooser.set(intent)
                return null
            }
        }
        instrumentation.addMonitor(monitor)
        try {
            LinuxWorkspaceDisk.put(context, videoPath, videoBytes)
            val body = "已生成两个文件，详见 [说明](https://example.com)。"
            val content = listOf(body, LinuxWorkspaceAttachment.markdown("/linux/$textName"),
                LinuxWorkspaceAttachment.markdown(videoPath)).joinToString("\n\n")
            repository.addAssistantMessage(session, content)
            val launch = Intent(context, MainActivity::class.java)
                .putExtra(HarnessForegroundService.EXTRA_SESSION_ID, session)
            ActivityScenario.launch<MainActivity>(launch).use { scenario ->
                var clicked = false
                withTimeout(25_000) {
                    while (!clicked) {
                        scenario.onActivity { activity ->
                            val chat = activity.findViewById<RecyclerView>(R.id.rvChat) ?: return@onActivity
                            val row = chat.getChildAt(0) ?: return@onActivity
                            val cards = row.findViewById<ViewGroup>(R.id.artifactCards) ?: return@onActivity
                            if (cards.childCount != 2) return@onActivity
                            val message = row.findViewById<TextView>(R.id.tvMessage)
                            val container = cards.parent as ViewGroup
                            assertTrue(container.indexOfChild(message) < container.indexOfChild(cards))
                            assertEquals("已生成两个文件，详见 说明。", message.text.toString())
                            assertEquals(textName, cards.getChildAt(0).findViewById<TextView>(R.id.artifactName).text.toString())
                            val videoCard = cards.getChildAt(1)
                            assertEquals(videoName, videoCard.findViewById<TextView>(R.id.artifactName).text.toString())
                            clicked = videoCard.performClick()
                        }
                        if (!clicked) delay(150)
                    }
                }
                val handlerProbe = Intent(Intent.ACTION_VIEW).setDataAndType(
                    Uri.parse("content://${context.packageName}.fileprovider/file"), "video/mp4"
                )
                val hasViewer = context.packageManager.queryIntentActivities(handlerProbe, PackageManager.MATCH_DEFAULT_ONLY)
                    .any { it.activityInfo.packageName != context.packageName }
                if (hasViewer && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val sent = withTimeout(45_000) {
                        while (chooser.get() == null) delay(150)
                        checkNotNull(chooser.get())
                    }
                    @Suppress("DEPRECATION")
                    val target = checkNotNull(sent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT))
                    assertTrue(!sent.getBooleanExtra(Intent.EXTRA_AUTO_LAUNCH_SINGLE_CHOICE, true))
                    assertEquals(Intent.ACTION_VIEW, target.action)
                    assertEquals("video/mp4", target.type)
                    assertTrue(target.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
                    val uri = checkNotNull(target.data)
                    assertEquals("content", uri.scheme)
                    assertEquals(videoName, uri.lastPathSegment)
                    assertArrayEquals(videoBytes, context.contentResolver.openInputStream(uri)?.use { it.readBytes() })

                    val resolverPackage = checkNotNull(sent.resolveActivity(context.packageManager)).packageName
                    withTimeout(15_000) {
                        while (instrumentation.uiAutomation.rootInActiveWindow?.packageName != resolverPackage) delay(150)
                    }
                    instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                }
            }
        } finally {
            instrumentation.removeMonitor(monitor)
            repository.deleteSession(session)
            if (LinuxWorkspaceDisk.entries(context).any { it.path == videoPath }) {
                LinuxWorkspaceDisk.request(context, "remove", videoPath).requireSuccess()
            }
        }
    }
}
