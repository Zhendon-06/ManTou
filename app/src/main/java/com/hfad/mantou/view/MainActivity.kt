package com.hfad.mantou.view

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.GravityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.drawerlayout.widget.DrawerLayout
import androidx.lifecycle.lifecycleScope
import com.hfad.mantou.R
import com.hfad.mantou.databinding.LayoutDrawerMenuBinding
import com.hfad.mantou.service.HarnessForegroundService
import com.hfad.mantou.utils.linux.LinuxWorkspaceDisk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    lateinit var drawerLayout: DrawerLayout
        private set
    private var useDarkStatusBarIcons = true
    private var useDarkNavigationBarIcons = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            try {
                LinuxWorkspaceDisk.start(applicationContext)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("MainActivity", "Could not start the Linux workspace", error)
            }
        }
        enableEdgeToEdge()
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        setContentView(R.layout.activity_main)

        drawerLayout = findViewById(R.id.drawerLayout)

        // 主内容保持 edge-to-edge，顶部状态栏 inset 由各页面自己的浮层处理。
        val mainView = findViewById<View>(R.id.main)
        ViewCompat.setOnApplyWindowInsetsListener(mainView) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, 0, systemBars.right, 0)
            insets
        }
        mainView.post(::dispatchHarnessNotificationIntent)

        val menu = LayoutDrawerMenuBinding.bind(findViewById(R.id.drawerMenu))
        val drawerMenu = menu.root
        val controller = WindowCompat.getInsetsController(window, drawerLayout)
        fun dismissKeyboard(view: View) {
            controller.hide(WindowInsetsCompat.Type.ime())
            view.clearFocus()
        }
        menu.etSessionSearch.setOnEditorActionListener { _, action, _ ->
            if (action != EditorInfo.IME_ACTION_SEARCH) return@setOnEditorActionListener false
            dismissKeyboard(menu.etSessionSearch)
            true
        }
        drawerLayout.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
            override fun onDrawerSlide(drawerView: View, slideOffset: Float) {
                // 抽屉完全关闭时搜索框可能已经失焦，趁它还可见就收起输入法。
                when {
                    slideOffset < 1f && menu.etSessionSearch.hasFocus() -> dismissKeyboard(menu.etSessionSearch)
                    slideOffset > 0f && mainView.hasFocus() -> dismissKeyboard(mainView)
                }
            }

            override fun onDrawerOpened(drawerView: View) {
                applySystemBarIconAppearance()
            }

            override fun onDrawerClosed(drawerView: View) {
                applySystemBarIconAppearance()
            }
        })

        // 处理侧边菜单的状态栏 padding
        val drawerMenuBasePaddingTop = drawerMenu.paddingTop
        val drawerMenuBasePaddingBottom = drawerMenu.paddingBottom
        val horizontalPadding = drawerMenu.paddingStart
        ViewCompat.setOnApplyWindowInsetsListener(drawerMenu) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val imeBottom = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            menu.btnNewConversation.isVisible = imeBottom <= systemBars.bottom
            v.setPadding(
                horizontalPadding + systemBars.left,
                systemBars.top + drawerMenuBasePaddingTop,
                horizontalPadding + systemBars.right,
                maxOf(imeBottom, systemBars.bottom + drawerMenuBasePaddingBottom)
            )
            insets
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        ViewCompat.requestApplyInsets(findViewById(R.id.main))
        ViewCompat.requestApplyInsets(findViewById(R.id.drawerMenu))
        drawerLayout.requestLayout()
        drawerLayout.post(::applySystemBarIconAppearance)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        findViewById<View>(R.id.main).post(::dispatchHarnessNotificationIntent)
    }

    internal fun dispatchHarnessNotificationIntent() {
        val sessionId = intent.getLongExtra(
            HarnessForegroundService.EXTRA_SESSION_ID,
            Long.MIN_VALUE
        ).takeUnless { it == Long.MIN_VALUE } ?: return
        val navHost = supportFragmentManager.findFragmentById(R.id.nav_host_fragment)
        val mainFragment = navHost?.childFragmentManager?.primaryNavigationFragment as? MainFragment
            ?: return
        intent.removeExtra(HarnessForegroundService.EXTRA_SESSION_ID)
        intent.removeExtra(HarnessForegroundService.EXTRA_RUN_ID)
        mainFragment.openHarnessSessionFromNotification(sessionId)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applySystemBarIconAppearance()
    }

    fun updateSystemBarIconAppearance(
        darkStatusBarIcons: Boolean,
        darkNavigationBarIcons: Boolean
    ) {
        useDarkStatusBarIcons = darkStatusBarIcons
        useDarkNavigationBarIcons = darkNavigationBarIcons
        applySystemBarIconAppearance()
    }

    private fun applySystemBarIconAppearance() {
        val historyOpen = ::drawerLayout.isInitialized && drawerLayout.isDrawerOpen(GravityCompat.START)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = historyOpen || useDarkStatusBarIcons
            isAppearanceLightNavigationBars = historyOpen || useDarkNavigationBarIcons
        }
    }

    fun openDrawer() = drawerLayout.openDrawer(GravityCompat.START)
    fun closeDrawer() = drawerLayout.closeDrawer(GravityCompat.START)
}
