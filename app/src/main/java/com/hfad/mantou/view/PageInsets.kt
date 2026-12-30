package com.hfad.mantou.view

import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/** Secondary pages always use a light surface, even with system dark mode on. */
internal fun AppCompatActivity.applyPageInsets(root: View, onKeyboardShrink: (() -> Unit)? = null) {
    WindowCompat.getInsetsController(window, root).apply {
        isAppearanceLightStatusBars = true
        isAppearanceLightNavigationBars = true
    }
    ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
        val safe = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or
                WindowInsetsCompat.Type.ime()
        )
        val keyboardShrankViewport = insets.isVisible(WindowInsetsCompat.Type.ime()) && safe.bottom > view.paddingBottom
        view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
        if (keyboardShrankViewport) onKeyboardShrink?.invoke()
        insets
    }
}
