package com.hfad.mantou.utils.linux

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.EditText
import android.widget.ProgressBar
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hfad.mantou.R
import com.hfad.mantou.view.LinuxWorkspaceFileActivity
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class LinuxWorkspaceFileActivityTest {
    @Test
    fun filePageStartsWithProgressAndThenShowsContentOrRetry() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val application = context.applicationContext as Application
        val startedWithProgress = AtomicBoolean()
        val callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (activity is LinuxWorkspaceFileActivity) {
                    val progress = activity.findViewById<ProgressBar>(R.id.fileProgress)
                    val editor = activity.findViewById<View>(R.id.fileEditor)
                    startedWithProgress.set(
                        progress.isIndeterminate && progress.visibility == View.VISIBLE && editor.visibility == View.GONE
                    )
                }
            }

            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        }
        application.registerActivityLifecycleCallbacks(callbacks)
        try {
            val existing = LinuxWorkspaceFileActivity.intentFor(context, "/linux/agent/CHAT.md")
            ActivityScenario.launch<LinuxWorkspaceFileActivity>(existing).use { scenario ->
                assertTrue("The second-level page should start in its loading state", startedWithProgress.get())
                assertTrue("The page should display the Linux text", scenario.await {
                    it.findViewById<EditText>(R.id.fileEditor).isShown &&
                        !it.findViewById<View>(R.id.fileProgress).isShown
                })
            }

            val missing = LinuxWorkspaceFileActivity.intentFor(context, "/linux/missing-${UUID.randomUUID()}.txt")
            ActivityScenario.launch<LinuxWorkspaceFileActivity>(missing).use { scenario ->
                assertTrue("A read error should offer retry on the file page", scenario.await {
                    it.findViewById<View>(R.id.fileRetry).isShown &&
                        !it.findViewById<View>(R.id.fileProgress).isShown
                })
                scenario.onActivity {
                    it.findViewById<View>(R.id.fileRetry).performClick()
                    assertTrue(it.findViewById<View>(R.id.fileProgress).isShown)
                    it.finish()
                }
            }
        } finally {
            application.unregisterActivityLifecycleCallbacks(callbacks)
        }
    }

    private fun ActivityScenario<LinuxWorkspaceFileActivity>.await(
        condition: (LinuxWorkspaceFileActivity) -> Boolean
    ): Boolean {
        val deadline = SystemClock.elapsedRealtime() + 30_000
        do {
            var found = false
            onActivity { found = condition(it) }
            if (found) return true
            SystemClock.sleep(200)
        } while (SystemClock.elapsedRealtime() < deadline)
        return false
    }
}
