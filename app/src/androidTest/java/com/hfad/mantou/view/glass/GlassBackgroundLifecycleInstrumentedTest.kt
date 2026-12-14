package com.hfad.mantou.view.glass

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hfad.mantou.R
import com.hfad.mantou.view.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GlassBackgroundLifecycleInstrumentedTest {
    @Test
    fun temporaryWindowDetachKeepsDrawerAndWhiteCapsules() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            instrumentation.waitForIdleSync()
            lateinit var drawerBackground: GradientDrawable
            lateinit var capsuleBackground: GradientDrawable
            scenario.onActivity { activity ->
                val drawerMenu = activity.findViewById<View>(R.id.drawerMenu)
                val capsule = activity.findViewById<View>(R.id.appBarCapsule)
                drawerBackground = drawerMenu.background as GradientDrawable
                capsuleBackground = capsule.background as GradientDrawable
                for (id in listOf(R.id.appBarCapsule, R.id.ivMenu, R.id.newChat)) {
                    val control = activity.findViewById<View>(id)
                    assertEquals(Color.WHITE, (control.background as GradientDrawable).color?.defaultColor)
                    assertTrue(control.elevation > 0f)
                }
            }
            repeat(3) {
                scenario.onActivity { activity ->
                    val drawer = activity.drawerLayout
                    val parent = activity.findViewById<ViewGroup>(android.R.id.content)
                    assertSame(parent, drawer.parent)
                    val index = parent.indexOfChild(drawer)
                    val params = drawer.layoutParams
                    parent.removeView(drawer)
                    parent.addView(drawer, index, params)
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    val drawerMenu = activity.findViewById<View>(R.id.drawerMenu)
                    val capsule = activity.findViewById<View>(R.id.appBarCapsule)
                    assertSame(drawerBackground, drawerMenu.background)
                    assertSame(capsuleBackground, capsule.background)
                    assertEquals(1f, drawerMenu.alpha, 0f)
                    assertEquals(1f, capsule.alpha, 0f)
                    assertTrue(activity.drawerLayout.isAttachedToWindow)
                    assertTrue(activity.drawerLayout.width > 0)
                    assertTrue(activity.drawerLayout.height > 0)
                }
            }
        }
    }
}
