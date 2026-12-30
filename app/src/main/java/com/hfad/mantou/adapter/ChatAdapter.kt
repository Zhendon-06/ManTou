package com.hfad.mantou.adapter

import android.animation.AnimatorInflater
import android.animation.AnimatorSet
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.ImageView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target
import com.hfad.mantou.R
import com.hfad.mantou.data.ChatMessage
import com.hfad.mantou.data.preferences.AppearanceSettingsStore
import com.hfad.mantou.databinding.ItemChatAssistantBinding
import com.hfad.mantou.databinding.ItemChatArtifactBinding
import com.hfad.mantou.databinding.ItemChatLoadingBinding
import com.hfad.mantou.databinding.ItemChatUserBinding
import com.hfad.mantou.tool.impl.WebAppDeviceHost
import com.hfad.mantou.utils.MantouWebViewRuntime
import com.hfad.mantou.utils.WebProjectContentServer
import com.hfad.mantou.utils.linux.LinuxWorkspaceAttachment
import com.hfad.mantou.utils.project.WebAppProjectResolver
import com.hfad.mantou.utils.project.WebAppProjectSnapshotKind
import com.hfad.mantou.view.dialog.ImagePreviewDialog
import com.hfad.mantou.view.LinuxWorkspaceFileActivity
import com.hfad.mantou.view.markdown.MarkdownTextView
import java.io.File

internal class ChatAdapter(
    private val deviceHost: WebAppDeviceHost,
    private val onDataChanged: ((itemCount: Int) -> Unit)? = null,
    private val onFullscreenClick: ((htmlPath: String) -> Unit)? = null,
    private val onMessageLongClick: ((ChatMessage) -> Unit)? = null,
    private val onActiveWebViewChanged: ((WebView) -> Unit)? = null,
    private val onWebViewReleased: ((WebView) -> Unit)? = null
) : ListAdapter<ChatMessage, RecyclerView.ViewHolder>(ChatMessageDiffCallback()) {

    companion object {
        private const val VIEW_TYPE_USER = 1
        private const val VIEW_TYPE_ASSISTANT = 2
        private const val VIEW_TYPE_LOADING = 3
        private const val VIEW_TYPE_HARNESS = 4
        private const val PAYLOAD_APPEARANCE_CHANGED = "appearance_changed"
    }

    private var appearanceSettings = AppearanceSettingsStore.Settings()
    private var autoTextColor: Int = Color.BLACK
    private val harnessActivityRenderer = HarnessActivityRenderer()
    private val executionRowOverrides = mutableMapOf<Pair<Long, Long>, Boolean>()
    private val collapsedExecutionGroups = mutableMapOf<Long, MutableSet<Long>>()

    init {
        setHasStableIds(true)
        stateRestorationPolicy = RecyclerView.Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY
    }

    fun updateAppearance(settings: AppearanceSettingsStore.Settings) {
        if (appearanceSettings == settings) return
        appearanceSettings = settings
        notifyItemRangeChanged(0, itemCount, PAYLOAD_APPEARANCE_CHANGED)
    }

    fun updateAutoTextColor(color: Int) {
        if (autoTextColor == color) return
        autoTextColor = color
        if (!appearanceSettings.hasFixedTextColor) {
            notifyItemRangeChanged(0, itemCount, PAYLOAD_APPEARANCE_CHANGED)
        }
    }

    override fun getItemViewType(position: Int): Int {
        val message = getItem(position)
        return when {
            message.generateTaskState != null -> VIEW_TYPE_HARNESS
            message.isStreaming && message.content.isBlank() && message.executionDetails == null -> VIEW_TYPE_LOADING
            message.role == ChatMessage.ROLE_USER -> VIEW_TYPE_USER
            else -> VIEW_TYPE_ASSISTANT
        }
    }

    override fun getItemId(position: Int): Long {
        val id = getItem(position).messageId
        return if (id == RecyclerView.NO_ID) Long.MIN_VALUE else id
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        return when (viewType) {
            VIEW_TYPE_USER -> UserMessageViewHolder(
                ItemChatUserBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            )
            VIEW_TYPE_ASSISTANT -> AssistantMessageViewHolder(
                ItemChatAssistantBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            )
            VIEW_TYPE_LOADING -> LoadingViewHolder(
                ItemChatLoadingBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            )
            VIEW_TYPE_HARNESS -> harnessActivityRenderer.createViewHolder(parent)
            else -> throw IllegalArgumentException("未知的视图类型: $viewType")
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val message = getItem(position)
        when (holder) {
            is UserMessageViewHolder -> holder.bind(message)
            is AssistantMessageViewHolder -> holder.bind(message)
            is LoadingViewHolder -> holder.bind(message)
            is HarnessActivityRenderer.HarnessActivityViewHolder -> {
                message.generateTaskState?.let { state ->
                    holder.bind(
                        state,
                        effectiveTextColor,
                        effectiveSecondaryColor,
                        effectiveMutedColor,
                        appearanceSettings.chatTextSizeSp
                    )
                }
            }
        }
    }

    override fun onBindViewHolder(
        holder: RecyclerView.ViewHolder,
        position: Int,
        payloads: MutableList<Any>
    ) {
        if (payloads.isNotEmpty()) {
            val message = getItem(position)
            when (holder) {
                is UserMessageViewHolder -> {
                    if (payloads.contains(PAYLOAD_APPEARANCE_CHANGED)) holder.bind(message)
                    else super.onBindViewHolder(holder, position, payloads)
                }
                is AssistantMessageViewHolder -> {
                    if (payloads.contains(PAYLOAD_APPEARANCE_CHANGED)) holder.bind(message)
                    else holder.updateContent(message)
                }
                is LoadingViewHolder -> {
                    if (payloads.contains(PAYLOAD_APPEARANCE_CHANGED)) holder.bind(message)
                    else holder.updateThinking(message.thinking)
                }
                is HarnessActivityRenderer.HarnessActivityViewHolder -> {
                    message.generateTaskState?.let { state ->
                        holder.bind(
                            state,
                            effectiveTextColor,
                            effectiveSecondaryColor,
                            effectiveMutedColor,
                            appearanceSettings.chatTextSizeSp
                        )
                    }
                }
                else -> super.onBindViewHolder(holder, position, payloads)
            }
        } else {
            super.onBindViewHolder(holder, position, payloads)
        }
    }

    override fun onCurrentListChanged(
        previousList: MutableList<ChatMessage>,
        currentList: MutableList<ChatMessage>
    ) {
        super.onCurrentListChanged(previousList, currentList)
        onDataChanged?.invoke(currentList.size)
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        super.onViewRecycled(holder)
        when (holder) {
            is UserMessageViewHolder -> holder.unbind()
            is AssistantMessageViewHolder -> holder.unbind()
            is LoadingViewHolder -> holder.unbind()
        }
    }

    override fun onViewDetachedFromWindow(holder: RecyclerView.ViewHolder) {
        super.onViewDetachedFromWindow(holder)
        (holder as? AssistantMessageViewHolder)?.pauseWebViewAudio()
    }

    inner class UserMessageViewHolder(
        private val binding: ItemChatUserBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        init {
            binding.rvSentImages.setOnLongClickListener { binding.root.performLongClick() }
            binding.ivImage.setOnLongClickListener { binding.root.performLongClick() }
            binding.root.setOnLongClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    onMessageLongClick?.invoke(getItem(pos))
                    true
                } else false
            }
        }

        fun bind(message: ChatMessage) {
            val images = message.imagePaths
            bindImage(binding.ivImage, images.singleOrNull())
            binding.rvSentImages.showImages(if (images.size > 1) images else emptyList())

            val color = if (appearanceSettings.hasFixedTextColor) effectiveTextColor
                else binding.root.context.getColor(R.color.mt_text_primary)
            binding.messageContainer.backgroundTintList = if (ColorUtils.calculateLuminance(color) > 0.4) {
                ColorStateList.valueOf(binding.root.context.getColor(R.color.mt_chat_dark_bubble))
            } else null
            val text = if (images.isEmpty()) message.content else message.captionForImages()
            binding.tvMessage.isVisible = text.isNotBlank()
            binding.tvMessage.setPadding(0, if (images.isEmpty()) 0 else dp(binding.root, 8), 0, 0)
            if (text.isNotBlank()) bindMarkdown(binding.tvMessage, text, color)
            else binding.tvMessage.clearMarkdown()
        }

        fun unbind() {
            binding.tvMessage.clearMarkdown()
            binding.rvSentImages.showImages(emptyList())
            Glide.with(binding.ivImage).clear(binding.ivImage)
        }
    }

    private fun ChatMessage.captionForImages(): String {
        val marker = "\n\n工作区附件\n"
        val paths = content.substringAfterLast(marker, "").lines()
        // Keep file attachments and legacy image paths that have no matching thumbnail.
        val caption = if (paths.size == imagePaths.size && paths.all {
            it.startsWith("- `/linux/image/") || it.startsWith("- `/workspace/image/")
        }) content.substringBeforeLast(marker) else content
        return if (caption == "[图片]") "" else caption
    }

    inner class AssistantMessageViewHolder(
        private val binding: ItemChatAssistantBinding
    ) : RecyclerView.ViewHolder(binding.root) {
        private var appWebView: WebView? = null
        private var statusAnimatorSet: AnimatorSet? = null
        private var artifactPaths = emptyList<String>()
        private val executionRenderer = ChatExecutionRenderer(binding, executionRowOverrides, collapsedExecutionGroups)

        init {
            binding.root.setOnLongClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    onMessageLongClick?.invoke(getItem(pos))
                    true
                } else false
            }
        }

        fun bind(message: ChatMessage) {
            binding.tvAssistantStatus.setTextColor(effectiveMutedColor)
            bindResponse(message.content)
            bindImage(binding.ivImage, message.imagePath)
            bindStatus(message)
            bindExecution(message)

            val previewReady = message.appHtmlPath
                ?.takeIf(String::isNotBlank)
                ?.let(::setupWebView) == true
            binding.webViewContainer.visibility = if (previewReady) View.VISIBLE else View.GONE
            if (!previewReady) {
                clearWebViewOnly()
            }
        }

        private fun setupWebView(htmlPath: String): Boolean {
            val snapshot = runCatching {
                WebAppProjectResolver.resolve(File(htmlPath))
            }.getOrElse {
                return false
            }
            val isManagedProject = snapshot.kind != WebAppProjectSnapshotKind.LEGACY
            val contentServer = if (isManagedProject) {
                runCatching {
                    WebProjectContentServer.create(
                        projectRoot = snapshot.contentRoot,
                        entryFile = snapshot.entryFile,
                        projectId = snapshot.manifest.projectId,
                        strictScripts = snapshot.manifest.strictScripts,
                        revision = snapshot.version?.let { version ->
                            val prefix = if (snapshot.kind == WebAppProjectSnapshotKind.DRAFT) {
                                "d"
                            } else {
                                "r"
                            }
                            "$prefix-$version"
                        }
                    )
                }.getOrElse {
                    return false
                }
            } else {
                null
            }

            ensureWebView().apply {
                webChromeClient = WebChromeClient()
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    allowFileAccess = !isManagedProject
                    allowContentAccess = !isManagedProject
                    cacheMode = WebSettings.LOAD_DEFAULT
                    useWideViewPort = true
                    loadWithOverviewMode = true
                }
                val entryUrl = MantouWebViewRuntime.install(this, snapshot, contentServer, deviceHost)
                setOnTouchListener { view, event ->
                    if (event.action == MotionEvent.ACTION_DOWN) {
                        (view as? WebView)?.let { onActiveWebViewChanged?.invoke(it) }
                    }
                    false
                }
                loadUrl(entryUrl)
                onActiveWebViewChanged?.invoke(this)
            }

            binding.btnFullscreen.setOnClickListener {
                onFullscreenClick?.invoke(htmlPath)
            }
            return true
        }

        private fun ensureWebView(): WebView {
            return appWebView ?: WebView(binding.appWebViewHost.context).also { webView ->
                binding.appWebViewHost.addView(
                    webView,
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
                appWebView = webView
            }
        }

        fun unbind() {
            binding.tvMessage.clearMarkdown()
            bindArtifacts(emptyList())
            executionRenderer.bind(null, 0, 0, 0f)
            statusAnimatorSet?.cancel()
            statusAnimatorSet = null
            clearWebViewOnly()
        }

        fun pauseWebViewAudio() {
            appWebView?.let(MantouWebViewRuntime::pauseAudio)
        }

        private fun clearWebViewOnly() {
            appWebView?.let { webView ->
                onWebViewReleased?.invoke(webView)
                MantouWebViewRuntime.release(webView)
                webView.loadUrl("about:blank")
            }
        }

        fun updateContent(message: ChatMessage) {
            bindResponse(message.content)
            bindStatus(message)
            bindExecution(message)
        }

        private fun bindResponse(content: String) {
            val response = LinuxWorkspaceAttachment.splitMessage(content)
            bindMarkdown(binding.tvMessage, response.text, effectiveTextColor)
            binding.tvMessage.isVisible = response.text.isNotBlank() && response.text != "\u200B"
            bindArtifacts(response.paths)
        }

        private fun bindArtifacts(paths: List<String>) {
            if (paths == artifactPaths) return
            artifactPaths = paths
            binding.artifactCards.removeAllViews()
            binding.artifactCards.isVisible = paths.isNotEmpty()
            val context = binding.root.context
            val inflater = LayoutInflater.from(context)
            for (path in paths) {
                val card = ItemChatArtifactBinding.inflate(inflater, binding.artifactCards, false)
                card.artifactName.text = path.substringAfterLast('/')
                card.root.setOnClickListener {
                    context.startActivity(LinuxWorkspaceFileActivity.intentFor(context, path))
                }
                binding.artifactCards.addView(card.root)
            }
        }

        private fun bindExecution(message: ChatMessage) {
            binding.tvAssistantStatus.text = if (message.isStreaming) "执行中" else "已处理"
            executionRenderer.bind(
                message.executionDetails,
                effectiveTextColor,
                effectiveMutedColor,
                appearanceSettings.chatTextSizeSp
            )
        }

        private fun bindStatus(message: ChatMessage) {
            val statusText = message.statusText
            if (statusText.isNullOrBlank()) {
                binding.statusContainer.visibility = View.GONE
                statusAnimatorSet?.cancel()
                statusAnimatorSet = null
                return
            }

            binding.statusContainer.visibility = View.VISIBLE
            binding.tvStatus.text = statusText
            binding.tvStatus.textSize = (appearanceSettings.chatTextSizeSp - 3f).coerceAtLeast(12f)
            binding.tvStatus.setTextColor(effectiveSecondaryColor)

            val dotVisibility = if (message.showStatusLoader) View.VISIBLE else View.GONE
            binding.dot1.visibility = dotVisibility
            binding.dot2.visibility = dotVisibility
            binding.dot3.visibility = dotVisibility

            if (message.showStatusLoader) {
                if (statusAnimatorSet == null) {
                    val animator = AnimatorInflater.loadAnimator(binding.root.context, R.animator.loading_animation)
                    if (animator is AnimatorSet) {
                        statusAnimatorSet = animator
                        animator.setTarget(binding.statusContainer)
                        animator.start()
                    }
                }
            } else {
                statusAnimatorSet?.cancel()
                statusAnimatorSet = null
            }
        }
    }

    inner class LoadingViewHolder(
        private val binding: ItemChatLoadingBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private var animatorSet: AnimatorSet? = null

        fun bind(message: ChatMessage) {
            val context = binding.root.context
            binding.tvLoadingStatus.setTextColor(effectiveMutedColor)
            binding.tvThinkingTitle.text = message.statusText ?: message.content.ifBlank { "正在处理" }
            binding.tvThinkingTitle.textSize = appearanceSettings.chatTextSizeSp
            binding.tvThinkingTitle.setTextColor(
                ContextCompat.getColor(context, R.color.mt_text_primary)
            )
            updateThinking(message.thinking)
            val animator = AnimatorInflater.loadAnimator(context, R.animator.loading_animation)
            if (animator is AnimatorSet) {
                animatorSet = animator
                animatorSet?.setTarget(binding.loadingContainer)
                animatorSet?.start()
            }
        }

        fun updateThinking(thinking: String?) {
            if (thinking.isNullOrEmpty()) {
                binding.thinkingPanel.visibility = View.GONE
                binding.tvThinking.clearMarkdown()
                return
            }
            binding.thinkingPanel.visibility = View.VISIBLE
            val textColor = binding.root.context.getColor(R.color.mt_text_secondary)
            bindMarkdown(binding.tvThinking, thinking, textColor)
            binding.svThinking.post {
                if (!binding.tvThinking.isSelectingText) binding.svThinking.fullScroll(View.FOCUS_DOWN)
            }
        }

        fun unbind() {
            binding.tvThinking.clearMarkdown()
            animatorSet?.cancel()
            animatorSet = null
        }
    }

    private fun bindMarkdown(view: MarkdownTextView, content: String, textColor: Int) {
        view.textSize = appearanceSettings.chatTextSizeSp
        view.setTextColor(textColor)
        view.renderMarkdown(content)
    }

    private fun bindImage(imageView: ImageView, imagePath: String?) {
        if (imagePath.isNullOrEmpty()) {
            Glide.with(imageView).clear(imageView)
            imageView.visibility = View.GONE
            imageView.setOnClickListener(null)
            return
        }

        imageView.visibility = View.VISIBLE
        imageView.scaleType = ImageView.ScaleType.FIT_CENTER
        imageView.layoutParams = imageView.layoutParams.apply {
            width = ViewGroup.LayoutParams.WRAP_CONTENT
            height = ViewGroup.LayoutParams.WRAP_CONTENT
        }
        imageView.setOnClickListener { showImagePreview(imageView, imagePath) }
        Glide.with(imageView.context)
            .load(imagePath)
            .fitCenter()
            .placeholder(R.drawable.ic_launcher_background)
            .listener(object : RequestListener<Drawable> {
                override fun onLoadFailed(
                    e: GlideException?,
                    model: Any?,
                    target: Target<Drawable>,
                    isFirstResource: Boolean
                ): Boolean = false

                override fun onResourceReady(
                    resource: Drawable,
                    model: Any,
                    target: Target<Drawable>?,
                    dataSource: DataSource,
                    isFirstResource: Boolean
                ): Boolean {
                    resizeImageView(imageView, resource.intrinsicWidth, resource.intrinsicHeight)
                    return false
                }
            })
            .into(imageView)
    }

    private fun resizeImageView(imageView: ImageView, intrinsicWidth: Int, intrinsicHeight: Int) {
        if (intrinsicWidth <= 0 || intrinsicHeight <= 0) return

        val metrics = imageView.resources.displayMetrics
        val maxWidth = (metrics.widthPixels * 0.68f).toInt().coerceAtMost(dp(imageView, 280))
        val maxHeight = (metrics.heightPixels * 0.45f).toInt().coerceAtMost(dp(imageView, 420))
        val scale = minOf(
            1f,
            maxWidth.toFloat() / intrinsicWidth.toFloat(),
            maxHeight.toFloat() / intrinsicHeight.toFloat()
        )
        val targetWidth = (intrinsicWidth * scale).toInt().coerceAtLeast(1)
        val targetHeight = (intrinsicHeight * scale).toInt().coerceAtLeast(1)

        imageView.layoutParams = imageView.layoutParams.apply {
            width = targetWidth
            height = targetHeight
        }
    }

    private fun showImagePreview(anchor: ImageView, imagePath: String) {
        ImagePreviewDialog(anchor.context, imagePath).show()
    }

    private fun dp(view: View, value: Int): Int {
        return (value * view.resources.displayMetrics.density).toInt()
    }

    private val effectiveTextColor: Int
        get() = if (appearanceSettings.hasFixedTextColor) {
            appearanceSettings.chatTextColor
        } else {
            autoTextColor
        }

    private val effectiveSecondaryColor: Int
        get() = ColorUtils.setAlphaComponent(effectiveTextColor, 184)

    private val effectiveMutedColor: Int
        get() = ColorUtils.setAlphaComponent(effectiveTextColor, 145)
}

class ChatMessageDiffCallback : DiffUtil.ItemCallback<ChatMessage>() {

    override fun areItemsTheSame(oldItem: ChatMessage, newItem: ChatMessage): Boolean {
        return oldItem.messageId == newItem.messageId
    }

    override fun areContentsTheSame(oldItem: ChatMessage, newItem: ChatMessage): Boolean {
        return oldItem == newItem
    }

    override fun getChangePayload(oldItem: ChatMessage, newItem: ChatMessage): Any? {
        if (oldItem.messageId == newItem.messageId &&
            oldItem.role == newItem.role &&
            oldItem.appHtmlPath == newItem.appHtmlPath &&
            oldItem.isStreaming == newItem.isStreaming &&
            (oldItem.executionDetails == null) == (newItem.executionDetails == null) &&
            (oldItem.content != newItem.content ||
                oldItem.statusText != newItem.statusText ||
                oldItem.showStatusLoader != newItem.showStatusLoader ||
                oldItem.executionDetails != newItem.executionDetails) &&
            oldItem.role == ChatMessage.ROLE_ASSISTANT) {
            return "content_changed"
        }

        if (oldItem.messageId == newItem.messageId &&
            oldItem.isStreaming && newItem.isStreaming &&
            oldItem.thinking != newItem.thinking) {
            return "thinking_changed"
        }

        if (oldItem.isStreaming != newItem.isStreaming) {
            return null
        }

        return null
    }
}
