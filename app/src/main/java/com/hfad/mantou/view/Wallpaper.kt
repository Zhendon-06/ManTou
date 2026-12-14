package com.hfad.mantou.view

import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.widget.ImageView
import androidx.core.content.ContextCompat
import com.hfad.mantou.R

/** Displays the custom wallpaper or the default warm gray canvas. */
internal fun ImageView.showWallpaper(customUri: Uri?): Boolean {
    if (customUri != null && runCatching {
            setImageURI(customUri)
            drawable != null
        }.getOrDefault(false)
    ) {
        return true
    }
    setImageDrawable(ColorDrawable(ContextCompat.getColor(context, R.color.mt_background)))
    return false
}
