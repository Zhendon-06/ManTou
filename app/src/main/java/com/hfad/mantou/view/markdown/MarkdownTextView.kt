package com.hfad.mantou.view.markdown

import android.content.Context
import android.util.AttributeSet
import com.hfad.mantou.R
import com.hfad.mantou.markdown.SelectableMarkdownTextView
import com.hfad.mantou.utils.linux.LinuxWorkspaceAttachment
import com.hfad.mantou.view.LinuxWorkspaceFileActivity

class MarkdownTextView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.textViewStyle
) : SelectableMarkdownTextView(
    context,
    attrs,
    defStyleAttr,
    linkColor = R.color.mt_primary_dark,
    codeTextColor = R.color.mt_code_text,
    codeBackgroundColor = R.color.mt_code_bg
) {
    override fun resolveCustomLink(destination: String): ((Context) -> Unit)? {
        val path = LinuxWorkspaceAttachment.pathFromLink(destination) ?: return null
        return { context ->
            context.startActivity(LinuxWorkspaceFileActivity.intentFor(context, path))
        }
    }
}
