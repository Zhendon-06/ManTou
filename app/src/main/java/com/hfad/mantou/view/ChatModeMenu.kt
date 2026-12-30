package com.hfad.mantou.view

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import com.hfad.mantou.R
import com.hfad.mantou.data.ChatMode
import com.hfad.mantou.view.dialog.dialogDp
import com.hfad.mantou.view.dialog.dialogRipple
import com.hfad.mantou.view.dialog.dialogShape

internal val ChatMode.label get() = if (this == ChatMode.AGENT) "Agent 模式" else "纯聊天"
internal val ChatMode.icon get() = if (this == ChatMode.AGENT) R.drawable.ic_appbar_bot else R.drawable.ic_appbar_chat

internal fun showChatModeMenu(anchor: View, current: ChatMode, select: (ChatMode) -> Unit): PopupWindow {
    val context = anchor.context
    val inset = context.dialogDp(6)
    val menu = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(inset, inset, inset, inset)
    }
    val width = context.dialogDp(172)
    val popup = PopupWindow(menu, width, ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
        setBackgroundDrawable(context.dialogShape(R.color.mt_surface, 18))
        elevation = context.dialogDp(10).toFloat()
        isOutsideTouchable = true
        inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
    }
    ChatMode.entries.forEach { mode ->
        val selected = current == mode
        menu.addView(TextView(context).apply {
            text = mode.label
            textSize = 15f
            gravity = Gravity.CENTER_VERTICAL
            isSelected = selected
            isFocusable = true
            minimumHeight = context.dialogDp(46)
            setPadding(inset, inset, inset, inset)
            background = context.dialogRipple(if (selected) R.color.mt_surface_blue else R.color.mt_surface, 12)
            setTextColor(context.getColor(if (selected) R.color.mt_primary_dark else R.color.mt_text_primary))
            setCompoundDrawablesRelativeWithIntrinsicBounds(mode.icon, 0, if (selected) R.drawable.ic_check_blue else 0, 0)
            compoundDrawablePadding = inset
            setOnClickListener {
                popup.dismiss()
                if (!selected) select(mode)
            }
        })
    }
    popup.showAsDropDown(anchor, (anchor.width - width) / 2, context.dialogDp(8))
    return popup
}
