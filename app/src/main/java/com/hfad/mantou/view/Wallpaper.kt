package com.hfad.mantou.view

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.widget.ImageView

/** Displays the custom wallpaper, with a solid white fallback. */
internal fun ImageView.showWallpaper(customUri: Uri?): Boolean {
    if (customUri != null && runCatching {
            setImageURI(customUri)
            drawable != null
        }.getOrDefault(false)
    ) {
        return true
    }
    setImageDrawable(ColorDrawable(Color.WHITE))
    return false
}
