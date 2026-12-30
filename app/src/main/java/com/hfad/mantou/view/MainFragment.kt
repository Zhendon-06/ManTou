package com.hfad.mantou.view

import android.Manifest
import android.app.Dialog
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.Intent
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.provider.OpenableColumns
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.webkit.WebView
import android.webkit.MimeTypeMap
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.app.ActivityOptions
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.GridLayoutManager
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.doOnTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.bumptech.glide.Glide
import com.google.android.material.slider.Slider
import com.hfad.mantou.R
import com.hfad.mantou.adapter.ChatAdapter
import com.hfad.mantou.adapter.DesktopAppAdapter
import com.hfad.mantou.adapter.SessionAdapter
import com.hfad.mantou.adapter.WorkspaceFileAdapter
import com.hfad.mantou.adapter.WorkspaceFileOpenMode
import com.hfad.mantou.adapter.WorkspaceFileOpenPolicy
import com.hfad.mantou.data.ChatMessage
import com.hfad.mantou.data.ChatMode
import com.hfad.mantou.data.GenerateTaskState
import com.hfad.mantou.data.api.VoiceInputConfig
import com.hfad.mantou.data.api.VoiceTranscriptionApiService
import com.hfad.mantou.data.api.WavAudioRecorder
import com.hfad.mantou.data.database.AppDatabase
import com.hfad.mantou.data.database.ChatSessionEntity
import com.hfad.mantou.data.preferences.AppearanceSettingsStore
import com.hfad.mantou.data.preferences.ActiveModelStore
import com.hfad.mantou.data.preferences.ContextLimitStore
import com.hfad.mantou.data.preferences.HarnessSettingsStore
import com.hfad.mantou.data.preferences.VoiceInputModelStore
import com.hfad.mantou.data.preferences.WallpaperStore
import com.hfad.mantou.databinding.FragmentMainBinding
import com.hfad.mantou.databinding.LayoutChatComposerEditorBinding
import com.hfad.mantou.databinding.LayoutChatPageBinding
import com.hfad.mantou.databinding.LayoutDesktopPageBinding
import com.hfad.mantou.databinding.LayoutDrawerMenuBinding
import com.hfad.mantou.databinding.LayoutWorkspacePageBinding
import com.hfad.mantou.databinding.SheetWorkspacePickerBinding
import com.hfad.mantou.data.repository.ProviderRepository
import com.hfad.mantou.tool.impl.CameraPhotoBridge
import com.hfad.mantou.tool.impl.WebAppDeviceHost
import com.hfad.mantou.tool.impl.CameraPhotoHost
import com.hfad.mantou.utils.AgentWorkspace
import com.hfad.mantou.utils.AutoContrastColor
import com.hfad.mantou.utils.ChatContextFormatter
import com.hfad.mantou.utils.ChatInputAttachment
import com.hfad.mantou.utils.ChatWorkspaceAttachments
import com.hfad.mantou.utils.ContextTokenCounter
import com.hfad.mantou.utils.DesktopAppScanner
import com.hfad.mantou.utils.WorkspaceNode
import com.hfad.mantou.utils.linux.AndroidLinuxWorkspace
import com.hfad.mantou.utils.linux.LinuxProjectProjection
import com.hfad.mantou.utils.linux.LinuxWorkspaceAttachment
import com.hfad.mantou.utils.linux.LinuxWorkspaceDisk
import com.hfad.mantou.utils.linux.requireSuccess
import com.hfad.mantou.utils.harness.HarnessValidationProfile
import com.hfad.mantou.utils.project.ConversationWorkspace
import com.hfad.mantou.utils.project.WorkspaceResourceDocuments
import com.hfad.mantou.view.dialog.ManTouDialog
import com.hfad.mantou.view.dialog.ManTouDialog.Action
import com.hfad.mantou.view.dialog.ManTouDialog.Option
import com.hfad.mantou.view.dialog.ManTouSheet
import com.hfad.mantou.view.dialog.dialogField
import com.hfad.mantou.view.dialog.dialogRipple
import com.hfad.mantou.view.dialog.dialogShape
import com.hfad.mantou.view.markdown.MarkdownTextView
import com.hfad.mantou.viewmodel.ChatViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.compareTo
import kotlin.math.roundToInt

class MainFragment : Fragment(), CameraPhotoBridge.Host {

    private companion object {
        const val PAGE_DESKTOP = 0
        const val PAGE_CHAT = 1
        const val PAGE_WORKSPACE = 2
        const val PENDING_RESOURCE_WORKSPACE = "pending_resource_workspace"
    }

    private var _binding: FragmentMainBinding? = null
    private val binding get() = _binding!!
    private var _chatBinding: LayoutChatPageBinding? = null
    private val chatBinding get() = _chatBinding!!
    private var _editorBinding: LayoutChatComposerEditorBinding? = null
    private val editorBinding get() = _editorBinding!!
    private var _workspaceBinding: LayoutWorkspacePageBinding? = null
    private val workspaceBinding get() = _workspaceBinding!!
    private var _desktopBinding: LayoutDesktopPageBinding? = null
    private val desktopBinding get() = _desktopBinding!!
    private var isInputActive = false
    private lateinit var composerState: ChatComposerState
    private var composerInMotion = false
    private var openKeyboardAfterExpansion = false
    private var currentPagerPage = PAGE_CHAT
    private var pagerCallback: ViewPager2.OnPageChangeCallback? = null
    private lateinit var mainPager: ViewPager2
    private var topBarBaseHeight = 0
    private var inputContainerBasePaddingBottom = 0
    private var lastImeVisible = false
    private var lastAppliedBottomInset = Int.MIN_VALUE
    private var currentContextTokens = 0
    private var currentConsumedTokens = 0L
    private var currentTokenUsageIncludesEstimate = false
    private var cachedChatSystemPrompt: String? = null
    private var forceScrollToLatestMessage = false
    private var isChatScrollActive = false
    private var pendingMessagesWhileScrolling: List<ChatMessage>? = null
    private var latestChatMessages: List<ChatMessage> = emptyList()
    private var latestChatMessagesSessionId: Long? = null
    private var isTaskRunning = false
    private val selectedAttachments = mutableListOf<ChatInputAttachment>()
    private var activeAppWebView: WebView? = null
    private lateinit var cameraPhotoHost: CameraPhotoHost
    private lateinit var webAppDeviceHost: WebAppDeviceHost
    private var voiceRecorder: WavAudioRecorder? = null
    private var voiceInputFile: File? = null
    private var voiceRecordingConfig: VoiceInputConfig? = null
    private var isVoiceRecording = false
    private var isVoiceTranscribing = false
    private var pendingVoiceStartAfterPermission = false
    private var notificationPermissionRequestInFlight = false
    private val providerRepository by lazy {
        ProviderRepository(AppDatabase.getDatabase(requireContext().applicationContext).providerDao())
    }

    // ViewModel
    private val viewModel: ChatViewModel by viewModels()

    // 聊天消息适配器
    private lateinit var chatAdapter: ChatAdapter

    // 会话列表适配器
    private lateinit var sessionAdapter: SessionAdapter

    // workspace 文件树适配器
    private lateinit var workspaceFileAdapter: WorkspaceFileAdapter

    // 桌面应用适配器
    private lateinit var desktopAppAdapter: DesktopAppAdapter

    private var activeSessions: List<ChatSessionEntity> = emptyList()
    private var archivedSessions: List<ChatSessionEntity> = emptyList()
    private var runningSessionIds: Set<Long> = emptySet()
    private var generateTaskStates: Map<Long, GenerateTaskState> = emptyMap()
    private var currentGenerateTaskState: GenerateTaskState? = null
    private var codeEditorDialog: CodeViewerDialog? = null
    private var actionMenuDialog: Dialog? = null
    private var modelPickerDialog: ManTouSheet? = null
    private var chatModeMenu: PopupWindow? = null
    private var drawerMenu: LayoutDrawerMenuBinding? = null
    private var drawerSearchWatcher: TextWatcher? = null
    private var showArchivedSessions: Boolean = false
    private var pendingResourceWorkspace: String? = null
    private var pendingWorkspaceExport: String? = null

    private val workspaceExportPicker = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val path = pendingWorkspaceExport
        pendingWorkspaceExport = null
        val uri = result.data?.data
        if (result.resultCode == android.app.Activity.RESULT_OK && path != null && uri != null) {
            val context = requireContext().applicationContext
            lifecycleScope.launch {
                val exported = withContext(Dispatchers.IO) {
                    runCatching {
                        val source = if (LinuxWorkspaceDisk.isPath(path)) {
                            LinuxWorkspaceDisk.read(context, path).inputStream()
                        } else {
                            (exportableWorkspaceFile(context, path) ?: error("文件已移走或删除")).inputStream()
                        }
                        source.use { input ->
                            checkNotNull(context.contentResolver.openOutputStream(uri, "w")).use { output ->
                                input.copyTo(output)
                            }
                        }
                    }
                }
                Toast.makeText(
                    context,
                    if (exported.isSuccess) "文件已导出" else "导出失败：${exported.exceptionOrNull()?.message.orEmpty()}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private val workspaceResourcePicker = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        val workspace = pendingResourceWorkspace
        pendingResourceWorkspace = null
        if (workspace != null && uris.isNotEmpty()) importWorkspaceResources(workspace, uris)
    }

    private val workspaceResourceFolderPicker = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        val workspace = pendingResourceWorkspace
        pendingResourceWorkspace = null
        if (workspace != null && uri != null) importWorkspaceResourceFolder(workspace, uri)
    }

    private val attachmentPicker = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        onAttachmentsSelected(uris)
    }

    private val takePictureLauncher = registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        cameraPhotoHost.onCameraPhotoResult(success)
    }

    private val requestCameraPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraPhotoHost.onCameraPermissionResult(granted)
    }

    private val requestAudioPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && pendingVoiceStartAfterPermission) {
            pendingVoiceStartAfterPermission = false
            startVoiceInputWithConfiguredModel()
        } else if (!granted) {
            pendingVoiceStartAfterPermission = false
            Toast.makeText(requireContext(), "需要麦克风权限才能语音输入", Toast.LENGTH_SHORT).show()
        }
    }

    private val requestNotificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        notificationPermissionRequestInFlight = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingResourceWorkspace = savedInstanceState?.getString(PENDING_RESOURCE_WORKSPACE)
        pendingWorkspaceExport = savedInstanceState?.getString("pending_workspace_export")
        webAppDeviceHost = WebAppDeviceHost(requireActivity(), this, this)
        cameraPhotoHost = CameraPhotoHost(
            activity = requireActivity(),
            takePictureLauncher = takePictureLauncher,
            requestPermissionLauncher = requestCameraPermissionLauncher,
            webViewProvider = { activeAppWebView }
        )
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(PENDING_RESOURCE_WORKSPACE, pendingResourceWorkspace)
        outState.putString("pending_workspace_export", pendingWorkspaceExport)
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentMainBinding.inflate(inflater, container, false)
        _chatBinding = LayoutChatPageBinding.inflate(inflater)
        _editorBinding = LayoutChatComposerEditorBinding.inflate(inflater)
        composerState = ChatComposerState()
        _workspaceBinding = LayoutWorkspacePageBinding.inflate(inflater)
        _desktopBinding = LayoutDesktopPageBinding.inflate(inflater)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        mainPager = obtainMainPager()
        setupChatComposer()
        binding.topBar.bringToFront()
        setupAppBar()
        setupMainPager()
        setupWorkspacePage()
        setupDesktopPage()
        
        // 初始化聊天 RecyclerView
        setupChatRecyclerView()
        CameraPhotoBridge.attach(this)
        
        initInsets()
        
        // 观察 ViewModel 数据
        observeViewModel()
        renderChatMode()

        // 初始化模型名称显示
        viewModel.refreshActiveModel()

        editorBinding.etInput.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                enterInputActiveState()
            } else if (isInputActive) {
                viewLifecycleOwner.lifecycleScope.launch {
                    delay(100)
                    val currentEditorBinding = _editorBinding ?: return@launch
                    if (!currentEditorBinding.etInput.hasFocus()) {
                        switchToIdleState()
                    }
                }
            }
        }

        editorBinding.ivAdd.setOnClickListener {
            attachmentPicker.launch(arrayOf(if (viewModel.chatMode == ChatMode.CHAT_ONLY) "image/*" else "*/*"))
        }

        editorBinding.ivContextLimit.setOnClickListener {
            showContextLimitDialog()
        }

        editorBinding.ivModelPicker.setOnClickListener {
            showModelPickerPanel()
        }

        editorBinding.ivVoiceInput.setOnClickListener {
            onVoiceInputClicked()
        }
        editorBinding.ivVoiceInput.setOnLongClickListener {
            if (isVoiceRecording || isVoiceTranscribing) {
                Toast.makeText(requireContext(), "请先结束当前语音输入", Toast.LENGTH_SHORT).show()
            } else {
                showMimoVoiceKeyDialog(startAfterActivation = false)
            }
            true
        }

        chatBinding.generateCodeCard.setOnClickListener {
            showGenerateCodeEditor()
        }

        chatBinding.chipStartTask.setOnClickListener {
            fillInputWithAppPrompt()
        }

        chatBinding.chipLongTermMemory.setOnClickListener {
            fillInputWithMemoryPrompt()
        }

        chatBinding.rvChat.setOnClickListener {
            editorBinding.etInput.clearFocus()
        }

        // 输入框点击：显示输入态
        editorBinding.etInput.setOnClickListener {
            switchToActiveState()
        }

        // 发送按钮点击：发送消息
        editorBinding.ivSend.setOnClickListener {
            sendMessage()
        }

        // 输入框回车键监听：发送消息
        editorBinding.etInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEND) {
                sendMessage()
                true
            } else {
                false
            }
        }

        editorBinding.etInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                updateCompactChatInput()
                updateCurrentContextTokens()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        renderSelectedAttachments()
        updateCurrentContextTokens()
        updateSendButtonState(false)
        updateVoiceInputButtonState()
        applyWallpaper()

        binding.root.post {
            if (_binding == null || !isAdded) return@post
            setupDrawerMenu()
        }
    }

    override fun requestCameraPhoto(callbackName: String?) {
        cameraPhotoHost.requestCameraPhoto(callbackName)
    }

    private fun obtainMainPager(): ViewPager2 {
        findMainPager(binding.root)?.let { return it }

        return ViewPager2(requireContext()).apply {
            id = View.generateViewId()
            overScrollMode = View.OVER_SCROLL_NEVER
            setBackgroundColor(ContextCompat.getColor(requireContext(), R.color.mt_background))
            layoutParams = ConstraintLayout.LayoutParams(0, 0).apply {
                startToStart = ConstraintLayout.LayoutParams.PARENT_ID
                endToEnd = ConstraintLayout.LayoutParams.PARENT_ID
                topToTop = ConstraintLayout.LayoutParams.PARENT_ID
                bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
            }
            binding.root.addView(this)
        }
    }

    private fun findMainPager(view: View): ViewPager2? {
        if (view is ViewPager2) return view
        if (view !is ViewGroup) return null
        for (index in 0 until view.childCount) {
            findMainPager(view.getChildAt(index))?.let { return it }
        }
        return null
    }

    private fun initInsets() {
        lastImeVisible = false
        topBarBaseHeight = binding.topBar.layoutParams.height.takeIf { it > 0 } ?: dp(72)
        inputContainerBasePaddingBottom = chatBinding.inputContainer.paddingBottom
        updatePageTopScrollBoundaries(topBarBaseHeight)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            applyAppBarInsets(insets)
            applyChatInsets(insets)
            insets
        }
        ViewCompat.setWindowInsetsAnimationCallback(
            binding.root,
            object : WindowInsetsAnimationCompat.Callback(
                WindowInsetsAnimationCompat.Callback.DISPATCH_MODE_CONTINUE_ON_SUBTREE
            ) {
                override fun onProgress(
                    insets: WindowInsetsCompat,
                    runningAnimations: MutableList<WindowInsetsAnimationCompat>
                ): WindowInsetsCompat {
                    applyAppBarInsets(insets)
                    applyChatInsets(insets)
                    return insets
                }
            }
        )
        ViewCompat.requestApplyInsets(binding.root)
    }

    private fun applyAppBarInsets(insets: WindowInsetsCompat) {
        val topInset = insets.getInsets(WindowInsetsCompat.Type.systemBars()).top
        val targetHeight = topBarBaseHeight + topInset
        val params = binding.topBar.layoutParams
        if (params.height != targetHeight) {
            params.height = targetHeight
            binding.topBar.layoutParams = params
        }
        if (binding.topBar.paddingTop != topInset) {
            binding.topBar.updatePadding(top = topInset)
        }
        updatePageTopScrollBoundaries(targetHeight)
    }

    private fun updatePageTopScrollBoundaries(topBarHeight: Int) {
        val chatPaddingTop = topBarHeight + dp(10)
        if (chatBinding.rvChat.paddingTop != chatPaddingTop) {
            chatBinding.rvChat.updatePadding(top = chatPaddingTop)
        }

        val desktopPaddingTop = topBarHeight + dp(16)
        if (desktopBinding.rvDesktopApps.paddingTop != desktopPaddingTop) {
            desktopBinding.rvDesktopApps.updatePadding(top = desktopPaddingTop)
        }

        val workspacePathParams = workspaceBinding.workspacePathBar.layoutParams as ConstraintLayout.LayoutParams
        val workspaceMarginTop = topBarHeight + dp(20)
        if (workspacePathParams.topMargin != workspaceMarginTop) {
            workspacePathParams.topMargin = workspaceMarginTop
            workspaceBinding.workspacePathBar.layoutParams = workspacePathParams
        }
    }

    private fun applyChatInsets(insets: WindowInsetsCompat) {
        val imeVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
        val bottomInset = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
        ).bottom
        val targetPaddingBottom = inputContainerBasePaddingBottom + bottomInset

        if (chatBinding.inputContainer.paddingBottom != targetPaddingBottom) {
            chatBinding.inputContainer.updatePadding(bottom = targetPaddingBottom)
        }
        updateChatListScrollBoundary()

        if (imeVisible && !composerState.compact && (!lastImeVisible || lastAppliedBottomInset != bottomInset)) {
            scrollChatToBottom()
        }

        if (lastImeVisible != imeVisible) {
            lastImeVisible = imeVisible
            updateGreetingVisibility()
        }
        lastAppliedBottomInset = bottomInset
    }

    private fun updateChatListScrollBoundary() {
        val generateCardInset = if (chatBinding.generateCodeCard.visibility == View.VISIBLE) {
            val layoutParams = chatBinding.generateCodeCard.layoutParams as? ViewGroup.MarginLayoutParams
            val cardHeight = layoutParams?.height?.takeIf { it > 0 }
                ?: chatBinding.generateCodeCard.height
            cardHeight + (layoutParams?.bottomMargin ?: 0)
        } else {
            0
        }
        val targetPaddingBottom = dp(8) + chatBinding.inputContainer.height + generateCardInset
        if (chatBinding.rvChat.paddingBottom != targetPaddingBottom) {
            chatBinding.rvChat.updatePadding(bottom = targetPaddingBottom)
        }
    }

    private fun scrollChatToBottom() {
        val list = _chatBinding?.rvChat ?: return
        if (!isChatScrollActive && !isSelectingChatText()) {
            (list.layoutManager as? ChatLayoutManager)?.followNextLayout()
        }
    }

    private fun shouldFollowNewMessages(): Boolean {
        val layout = chatBinding.rvChat.layoutManager as? ChatLayoutManager ?: return true
        return layout.isNearBottom(dp(8))
    }

    private fun renderChatMessages(messages: List<ChatMessage>) {
        updateGreetingVisibility()
        if (forceScrollToLatestMessage) {
            pendingMessagesWhileScrolling = null
        }
        if (isChatScrollActive && !forceScrollToLatestMessage) {
            pendingMessagesWhileScrolling = messages
            updateCurrentContextTokens(messages)
            return
        }

        val list = chatBinding.rvChat
        val layout = list.layoutManager as ChatLayoutManager
        val scrollVersion = layout.dragVersion
        val followNewMessages = forceScrollToLatestMessage || shouldFollowNewMessages()
        forceScrollToLatestMessage = false
        val anchor = if (followNewMessages) null else captureChatViewportAnchor()
        val displayMessages = buildDisplayMessages(messages)
        chatAdapter.submitList(displayMessages) {
            if (_chatBinding?.rvChat !== list) return@submitList
            if (isChatScrollActive) {
                if (pendingMessagesWhileScrolling == null) pendingMessagesWhileScrolling = messages
                return@submitList
            }
            if (scrollVersion != layout.dragVersion || isSelectingChatText()) return@submitList
            when {
                messages.isNotEmpty() && followNewMessages -> scrollChatToBottom()
                anchor != null -> restoreChatViewportAnchor(anchor)
            }
        }
        updateCurrentContextTokens(messages)
    }

    private fun isSelectingChatText(): Boolean =
        (chatBinding.rvChat.findFocus() as? MarkdownTextView)?.isSelectingText == true

    private fun buildDisplayMessages(messages: List<ChatMessage>): List<ChatMessage> {
        val taskState = currentGenerateTaskState ?: return messages
        if (taskState.sessionId != viewModel.currentSessionId.value) return messages
        if (taskState.executionTurnId != null && messages.any { it.executionDetails?.turnId == taskState.executionTurnId }) {
            return messages
        }
        if (taskState.harnessEvents.isEmpty()) return messages

        val placeholderId = -taskState.sessionId.coerceAtLeast(1L)
        val visibleMessages = messages.filterNot { message ->
            message.messageId == placeholderId && message.isStreaming && message.content.isBlank()
        }.toMutableList()
        val harnessState = taskState.copy(
            phase = when (taskState.phase) {
                GenerateTaskState.Phase.COMPLETED,
                GenerateTaskState.Phase.PAUSED,
                GenerateTaskState.Phase.ERROR -> taskState.phase
                else -> GenerateTaskState.Phase.REQUESTING_MODEL
            },
            code = "",
            filePath = null,
            status = if (!taskState.isRunning) taskState.status else "",
            diagnostics = emptyList(),
            updatedAt = taskState.harnessEvents.last().timestamp
        )
        val harnessMessage = ChatMessage(
            messageId = harnessMessageId(taskState.sessionId),
            role = ChatMessage.ROLE_HARNESS,
            content = "",
            timestamp = harnessState.updatedAt,
            isStreaming = harnessState.isRunning,
            generateTaskState = harnessState
        )
        val taskFilePath = taskState.filePath?.takeIf(String::isNotBlank)
        val previewIndex = visibleMessages.lastIndex.takeIf { index ->
            index >= 0 && taskFilePath != null &&
                visibleMessages[index].appHtmlPath == taskFilePath
        } ?: -1
        if (previewIndex >= 0) {
            visibleMessages.add(previewIndex, harnessMessage)
        } else {
            visibleMessages.add(harnessMessage)
        }
        return visibleMessages
    }

    private fun harnessMessageId(sessionId: Long): Long {
        return Long.MIN_VALUE + sessionId.coerceAtLeast(1L)
    }

    private fun captureChatViewportAnchor(): ChatViewportAnchor? {
        val layoutManager = chatBinding.rvChat.layoutManager as? LinearLayoutManager ?: return null
        val position = layoutManager.findFirstVisibleItemPosition()
        if (position == RecyclerView.NO_POSITION) return null
        val view = layoutManager.findViewByPosition(position) ?: return null
        val messageId = chatAdapter.currentList.getOrNull(position)?.messageId
        return ChatViewportAnchor(messageId, position, view.top - chatBinding.rvChat.paddingTop)
    }

    private fun restoreChatViewportAnchor(anchor: ChatViewportAnchor) {
        val layoutManager = chatBinding.rvChat.layoutManager as? LinearLayoutManager ?: return
        val lastPosition = (chatAdapter.itemCount - 1).coerceAtLeast(0)
        val anchoredPosition = anchor.messageId
            ?.let { messageId -> chatAdapter.currentList.indexOfFirst { it.messageId == messageId } }
            ?.takeIf { it != -1 }
            ?: anchor.position
        // A change below the visible rows needs no new scroll target.
        if (anchoredPosition == anchor.position && anchoredPosition < lastPosition &&
            layoutManager.findLastVisibleItemPosition() < lastPosition) return
        layoutManager.scrollToPositionWithOffset(
            anchoredPosition.coerceIn(0, lastPosition),
            anchor.topOffset
        )
    }

    private fun renderChatMode() {
        val mode = viewModel.chatMode
        val chatOnly = mode == ChatMode.CHAT_ONLY
        binding.ivChatTab.setImageResource(mode.icon)
        chatBinding.greetingActionChipGroup.isVisible = !chatOnly
        composerState.showWorkspace = !chatOnly
        editorBinding.ivAdd.contentDescription = if (chatOnly) "添加图片" else "添加图片或文件"
        updateChatInputHint(viewModel.activeModelName.value)
        cachedChatSystemPrompt = null
        updateCurrentContextTokens()
        val appContext = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val prompt = readWorkspace { AgentWorkspace.buildSystemPrompt(appContext, mode) } ?: return@launch
            if (viewModel.chatMode != mode) return@launch
            cachedChatSystemPrompt = prompt
            updateCurrentContextTokens()
        }
    }

    private fun updateChatInputHint(modelName: String?) {
        val mode = viewModel.chatMode
        binding.chatTab.contentDescription = "切换聊天模式，当前${mode.label}，" +
            if (modelName.isNullOrBlank()) "请配置模型" else "当前模型 $modelName"
        editorBinding.etInput.hint = when {
            modelName.isNullOrBlank() -> "请先配置模型"
            mode == ChatMode.CHAT_ONLY -> "纯聊天，输入消息"
            else -> "输入消息"
        }
        updateCompactChatInput()
    }

    private fun setupAppBar() {
        binding.ivMenu.setOnClickListener {
            (activity as? MainActivity)?.openDrawer()
        }
        binding.desktopTab.setOnClickListener {
            mainPager.setCurrentItem(PAGE_DESKTOP, true)
        }
        binding.chatTab.setOnClickListener {
            mainPager.setCurrentItem(PAGE_CHAT, true)
            if (chatModeMenu?.isShowing == true) return@setOnClickListener
            chatModeMenu = showChatModeMenu(binding.appBarCapsule, viewModel.chatMode) { mode ->
                viewModel.chatMode = mode
                renderChatMode()
            }.apply { setOnDismissListener { chatModeMenu = null } }
        }
        binding.workspaceTab.setOnClickListener {
            mainPager.setCurrentItem(PAGE_WORKSPACE, true)
        }
        binding.newChat.setOnClickListener {
            if (currentPagerPage == PAGE_CHAT) {
                createNewSession()
            } else {
                mainPager.setCurrentItem(PAGE_CHAT, true)
            }
        }
        updateAppBarAction(PAGE_CHAT)
        binding.appBarCapsule.post {
            updateAppBarTitleSlide(PAGE_CHAT, 0f)
        }
    }

    private fun setupMainPager() {
        mainPager.adapter = StaticPagerAdapter(
            listOf(desktopBinding.root, chatBinding.root, workspaceBinding.root)
        )
        mainPager.offscreenPageLimit = 3
        // 初始页保持 chat（index = 1），桌面在左、workspace 在右
        mainPager.setCurrentItem(PAGE_CHAT, false)
        currentPagerPage = PAGE_CHAT

        pagerCallback = object : ViewPager2.OnPageChangeCallback() {
            override fun onPageScrolled(
                position: Int,
                positionOffset: Float,
                positionOffsetPixels: Int
            ) {
                updateAppBarTitleSlide(position, positionOffset)
            }

            override fun onPageSelected(position: Int) {
                currentPagerPage = position
                _chatBinding?.ivGreeting?.isOnChatPage = position == PAGE_CHAT
                updateAppBarAction(position)
                if (position == PAGE_DESKTOP) {
                    refreshDesktopApps()
                } else if (position == PAGE_WORKSPACE && ::workspaceFileAdapter.isInitialized) {
                    refreshWorkspaceTree()
                }
            }
        }
        mainPager.registerOnPageChangeCallback(pagerCallback!!)
        binding.appBarCapsule.post {
            currentPagerPage = mainPager.currentItem
            _chatBinding?.ivGreeting?.isOnChatPage = currentPagerPage == PAGE_CHAT
            updateAppBarAction(currentPagerPage)
            updateAppBarTitleSlide(currentPagerPage, 0f)
        }
    }

    private fun setupDesktopPage() {
        desktopAppAdapter = DesktopAppAdapter { item, sourceView ->
            openWebAppWithAnimation(item.htmlPath, sourceView)
        }
        desktopBinding.rvDesktopApps.apply {
            layoutManager = GridLayoutManager(requireContext(), 4)
            adapter = desktopAppAdapter
            itemAnimator = null
            setHasFixedSize(false)
        }
        refreshDesktopApps()
    }

    private fun refreshDesktopApps() {
        if (!::desktopAppAdapter.isInitialized) return
        val context = requireContext()
        viewLifecycleOwner.lifecycleScope.launch {
            val items = readWorkspace {
                if (AndroidLinuxWorkspace.isAvailable(context)) DesktopAppScanner.loadLinuxApps(context)
                else withContext(Dispatchers.IO) { DesktopAppScanner.loadDesktopApps(context) }
            }
            if (items != null) desktopAppAdapter.submit(items)
            _desktopBinding?.tvDesktopEmpty?.apply {
                isVisible = desktopAppAdapter.itemCount == 0
                setText(if (items == null) R.string.desktop_load_failed else R.string.desktop_empty)
            }
        }
    }

    private fun openWebAppWithAnimation(htmlPath: String, sourceView: View) {
        val file = File(htmlPath)
        val context = requireContext()
        val path = LinuxProjectProjection.toDiskPath(context, file) ?: htmlPath
        if (!LinuxWorkspaceDisk.isPath(path) && !file.exists()) {
            Toast.makeText(requireContext(), "文件不存在", Toast.LENGTH_SHORT).show()
            refreshDesktopApps()
            return
        }

        val intent = Intent(context, VirtualAppActivity::class.java).apply {
            putExtra(VirtualAppActivity.EXTRA_HTML_PATH, path)
        }
        val options = ActivityOptions.makeScaleUpAnimation(
            sourceView,
            0,
            0,
            sourceView.width,
            sourceView.height
        )
        startActivity(intent, options.toBundle())
    }

    private fun setupWorkspacePage() {
        workspaceFileAdapter = WorkspaceFileAdapter(
            onFileClick = { node -> handleWorkspaceFileClick(node) },
            onFileLongClick = { node -> handleWorkspaceFileLongClick(node) },
            onLinuxActions = { node -> linuxWorkspaceActions().show(node) }
        )
        workspaceBinding.rvWorkspaceTree.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = workspaceFileAdapter
            itemAnimator = null
        }
        refreshWorkspaceTree()
    }

    private fun showWorkspaceDirectoryPicker() {
        val context = requireContext()
        val workspaces = ConversationWorkspace(context.filesDir)
        val picker = SheetWorkspacePickerBinding.inflate(layoutInflater)
        val dialog = ManTouSheet(context, picker.root, expandedHeightFraction = 0.82f)
        val running = viewModel.currentSessionId.value in runningSessionIds
        var path = viewModel.selectedWorkspace.value ?: defaultWorkspacePath()
        lateinit var adapter: WorkspaceFileAdapter
        fun focusDirectory() {
            var position = adapter.expandDirectory(path)
            while (position < 0 && LinuxWorkspaceDisk.isPath(path) && path != LinuxWorkspaceDisk.ROOT) {
                path = path.substringBeforeLast('/')
                position = adapter.expandDirectory(path)
            }
            picker.tvDirectoryPath.text = path
            adapter.selectFile(path)
            if (position >= 0) picker.rvDirectoryTree.scrollToPosition(position)
        }
        fun reloadTree() {
            viewLifecycleOwner.lifecycleScope.launch {
                if (adapter.itemCount == 0 && LinuxWorkspaceDisk.isPath(path)) {
                    picker.tvDirectoryPath.text = "正在准备 Linux 工作区…"
                }
                val nodes = readWorkspace { loadWorkspaceNodes(context) }
                if (nodes == null) {
                    picker.tvDirectoryPath.text = "无法打开工作区"
                    return@launch
                }
                adapter.submitNodes(nodes)
                focusDirectory()
            }
        }
        adapter = WorkspaceFileAdapter(
            onFileClick = ::handleWorkspaceFileClick,
            onFileLongClick = ::handleWorkspaceFileLongClick,
            onDirectoryClick = { node ->
                path = node.displayPath
                picker.tvDirectoryPath.text = path
                adapter.selectFile(path)
            },
            onLinuxActions = { node ->
                linuxWorkspaceActions { relocation ->
                    path = relocatedWorkspacePath(path, relocation)
                    if (dialog.isShowing) reloadTree()
                }.show(node)
            }
        )
        picker.rvDirectoryTree.layoutManager = LinearLayoutManager(context)
        picker.rvDirectoryTree.adapter = adapter
        adapter.updateTextColor(ContextCompat.getColor(context, R.color.mt_text_primary))
        picker.btnUseDirectory.isEnabled = !running
        picker.btnUseDirectory.setOnClickListener {
            if (LinuxWorkspaceDisk.isPath(path) || runCatching { workspaces.directory(path) }.isSuccess) {
                viewModel.selectWorkspace(path)
                dialog.dismiss()
            } else {
                Toast.makeText(context, "该目录由应用管理", Toast.LENGTH_SHORT).show()
            }
        }
        picker.btnNewDirectory.setOnClickListener {
            showCreateWorkspaceDialog(workspaces, path) { created ->
                path = created
                reloadTree()
                refreshWorkspaceTree()
            }
        }
        picker.btnAddResource.setOnClickListener {
            ManTouDialog(
                context,
                title = "导入资源",
                message = "选择要添加到当前工作区的内容",
                options = listOf(
                    Option("选择文件", "可一次选择多个文件", R.drawable.ic_file_outline) {
                        pendingResourceWorkspace = path
                        dialog.dismiss()
                        workspaceResourcePicker.launch(arrayOf("*/*"))
                    },
                    Option("选择文件夹", "导入整个文件夹及其中的文件", R.drawable.ic_folder_outline) {
                        pendingResourceWorkspace = path
                        dialog.dismiss()
                        workspaceResourceFolderPicker.launch(null)
                    }
                ),
                secondary = Action("取消")
            ).show()
        }
        actionMenuDialog?.dismiss()
        actionMenuDialog = dialog
        dialog.setOnDismissListener { if (actionMenuDialog === dialog) actionMenuDialog = null }
        dialog.show()
        picker.tvDirectoryPath.text = path
        reloadTree()
    }

    private fun showCreateWorkspaceDialog(
        workspaces: ConversationWorkspace,
        parentPath: String,
        onCreated: (String) -> Unit
    ) {
        val context = requireContext()
        val nameInput = context.dialogField("目录名称")
        ManTouDialog(
            context,
            title = "新建文件夹",
            message = parentPath,
            content = nameInput,
            secondary = Action("取消"),
            primary = Action("创建", dismissOnClick = false) { dialog ->
                val name = nameInput.text.toString().trim()
                viewLifecycleOwner.lifecycleScope.launch {
                    runCatching {
                        if (LinuxWorkspaceDisk.isPath(parentPath)) {
                            val path = LinuxWorkspaceDisk.childPath(parentPath, name)
                            LinuxWorkspaceDisk.request(context, "create", path, mapOf("directory" to true))
                                .requireSuccess()
                            path
                        } else {
                            withContext(Dispatchers.IO) { workspaces.create(parentPath, name) }
                        }
                    }.onSuccess { path ->
                        onCreated(path)
                        dialog.dismiss()
                    }.onFailure { dialog.showFieldError(it.message ?: "无法创建工作区") }
                }
            }
        ).show()
    }

    private fun importWorkspaceResources(workspace: String, uris: List<Uri>) {
        val context = requireContext().applicationContext
        val resolver = context.contentResolver
        val workspaces = ConversationWorkspace(context.filesDir)
        viewLifecycleOwner.lifecycleScope.launch {
            val results = withContext(Dispatchers.IO) {
                uris.map { uri ->
                    runCatching {
                        val name = queryDisplayName(uri, context)
                        val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(resolver.getType(uri))
                        val fileName = if ('.' !in name && extension != null) "$name.$extension" else name
                        if (LinuxWorkspaceDisk.isPath(workspace)) {
                            val path = LinuxWorkspaceDisk.resolve(workspace, "assets/workspace/$fileName")
                            val bytes = checkNotNull(resolver.openInputStream(uri)).use(LinuxWorkspaceDisk::readBounded)
                            LinuxWorkspaceDisk.put(context, path, bytes)
                        } else {
                            workspaces.importResource(workspace, fileName) {
                                resolver.openInputStream(uri) ?: error("无法读取“$fileName”")
                            }
                        }
                    }
                }
            }
            refreshWorkspaceTree()
            val imported = results.count { it.isSuccess }
            val failures = results.size - imported
            val message = if (failures == 0) {
                "已导入 $imported 个资源到 $workspace"
            } else {
                "已导入 $imported 个资源，$failures 个失败。 " +
                    results.firstNotNullOfOrNull { it.exceptionOrNull()?.message }.orEmpty()
            }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }

    private fun importWorkspaceResourceFolder(workspace: String, uri: Uri) {
        val context = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val folder = WorkspaceResourceDocuments(context.contentResolver, uri).readFolder()
                    if (LinuxWorkspaceDisk.isPath(workspace)) {
                        LinuxWorkspaceDisk.importFolder(context, workspace, folder)
                    } else ConversationWorkspace(context.filesDir).importResourceFolder(workspace, folder)
                }
            }
            val message = result.fold(
                onSuccess = { imported ->
                    refreshWorkspaceTree()
                    val name = imported.path.substringAfterLast('/')
                    val summary = "已导入「$name」，共 ${imported.importedCount} 个资源"
                    if (imported.skippedCount == 0) summary
                    else "$summary，跳过 ${imported.skippedCount} 个不支持或隐藏的条目"
                },
                onFailure = { "文件夹导入失败：${it.message ?: "无法读取文件夹"}" }
            )
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }

    private fun handleWorkspaceFileClick(node: WorkspaceNode) {
        if (LinuxWorkspaceDisk.isPath(node.displayPath)) {
            startActivity(LinuxWorkspaceFileActivity.intentFor(requireContext(), node.displayPath))
            return
        }
        val file = node.absolutePath?.let(::File) ?: return
        if (!file.exists()) {
            Toast.makeText(requireContext(), "文件不存在", Toast.LENGTH_SHORT).show()
            refreshWorkspaceTree()
            return
        }

        when (WorkspaceFileOpenPolicy.modeForWorkspacePath(node.displayPath, file.name)) {
            WorkspaceFileOpenMode.CODE_VIEWER -> openWorkspaceCodeViewer(file)
            WorkspaceFileOpenMode.WEB_APP -> {
                val intent = Intent(requireContext(), VirtualAppActivity::class.java).apply {
                    putExtra(VirtualAppActivity.EXTRA_HTML_PATH, file.absolutePath)
                }
                startActivity(intent)
            }
            WorkspaceFileOpenMode.JSON -> {
                val intent = Intent(requireContext(), JsonViewerActivity::class.java).apply {
                    putExtra(JsonViewerActivity.EXTRA_JSON_PATH, file.absolutePath)
                }
                startActivity(intent)
            }
            WorkspaceFileOpenMode.TEXT -> openTextFileEditor(file)
            WorkspaceFileOpenMode.IMAGE -> showWorkspaceImage(file)
            WorkspaceFileOpenMode.PDF, WorkspaceFileOpenMode.UNSUPPORTED -> openExternalWorkspaceFile(file)
        }
    }

    private fun showWorkspaceImage(file: File) = showImagePreview(file, file.name)

    private fun showImagePreview(source: Any, title: String) {
        val image = ImageView(requireContext()).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = title
        }
        val preview = FrameLayout(requireContext()).apply {
            val height = (resources.configuration.screenHeightDp / 2).coerceAtMost(320)
            addView(image, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(height)))
        }
        val dialog = ManTouDialog(requireContext(), title = title, content = preview, primary = Action("关闭"))
        dialog.show()
        Glide.with(this).load(source).error(R.drawable.ic_input_image).into(image)
        dialog.setOnDismissListener { Glide.with(image).clear(image) }
    }

    private fun openWorkspaceCodeViewer(file: File) {
        viewLifecycleOwner.lifecycleScope.launch {
            val contentResult = withContext(Dispatchers.IO) {
                runCatching { file.readText() }
            }
            val content = contentResult.getOrElse {
                Toast.makeText(requireContext(), "读取失败: ${it.message}", Toast.LENGTH_SHORT).show()
                return@launch
            }
            createCodeViewer().apply {
                showFile(file.name, content)
                show()
            }
        }
    }

    private fun openExternalWorkspaceFile(file: File) {
        val activity = requireActivity()
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val opened = openWorkspaceFileExternally(activity, file.name) { target ->
                    withContext(Dispatchers.IO) { file.copyTo(target) }
                }
                if (!opened) Toast.makeText(activity, R.string.workspace_file_no_external_app, Toast.LENGTH_SHORT).show()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val message = activity.getString(R.string.workspace_file_external_error, error.message.orEmpty())
                Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun openTextFileEditor(file: File) {
        viewLifecycleOwner.lifecycleScope.launch {
            val content = withContext(Dispatchers.IO) { runCatching { file.readText() } }.getOrElse {
                Toast.makeText(requireContext(), "读取失败: ${it.message}", Toast.LENGTH_SHORT).show()
                return@launch
            }
            showWorkspaceTextEditor(file.name, content) { text ->
                withContext(Dispatchers.IO) { file.writeText(text) }
            }
        }
    }

    private fun showWorkspaceTextEditor(name: String, content: String, save: suspend (String) -> Unit) {
            val context = requireContext()
            val editor = context.dialogField(
                hint = "文件内容",
                value = content,
                input = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                    InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                multiline = true
            ).apply {
                typeface = Typeface.MONOSPACE
                maxHeight = dp((resources.configuration.screenHeightDp * 0.46f).toInt().coerceIn(120, 420))
                minLines = 4
            }
            ManTouDialog(
                context,
                title = name,
                content = editor,
                wide = true,
                secondary = Action("取消"),
                primary = Action("保存", dismissOnClick = false) { dialog ->
                    val button = checkNotNull(dialog.primaryButton)
                    val text = editor.text.toString()
                    button.isEnabled = false
                    viewLifecycleOwner.lifecycleScope.launch {
                        val saveResult = runCatching { save(text) }
                        button.isEnabled = true
                        saveResult.onSuccess {
                            Toast.makeText(context, "已保存", Toast.LENGTH_SHORT).show()
                            refreshWorkspaceTree()
                            dialog.dismiss()
                        }.onFailure {
                            Toast.makeText(context, "保存失败: ${it.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            ).show()
    }

    private fun linuxWorkspaceActions(onChanged: (Pair<String, String?>?) -> Unit = {}): LinuxWorkspaceActions =
        LinuxWorkspaceActions(requireContext(), viewLifecycleOwner.lifecycleScope, ::launchWorkspaceExport) { relocation ->
            viewModel.selectedWorkspace.value?.let { selected ->
                val path = relocatedWorkspacePath(selected, relocation)
                if (path != selected) viewModel.selectWorkspace(path)
            }
            refreshWorkspaceTree()
            onChanged(relocation)
        }

    private fun relocatedWorkspacePath(path: String, relocation: Pair<String, String?>?): String {
        val (source, target) = relocation ?: return path
        if (path != source && !path.startsWith("$source/")) return path
        return target?.plus(path.removePrefix(source)) ?: source.substringBeforeLast('/')
    }

    private fun handleWorkspaceFileLongClick(node: WorkspaceNode): Boolean {
        val resourceMarker = "/${ConversationWorkspace.IMPORTED_ASSET_PATH}/"
        val resourceWorkspace = node.displayPath.takeIf { resourceMarker in it }
            ?.substringBeforeLast(resourceMarker)
        if (resourceWorkspace == null && !WorkspaceFileOpenPolicy.isGeneratedAppPath(node.displayPath)) {
            val file = exportableWorkspaceFile(requireContext(), node.displayPath) ?: return false
            showActionMenu(listOf(Option("导出文件", icon = R.drawable.ic_file_outline) {
                launchWorkspaceExport(node.displayPath, file.name)
            }))
            return true
        }
        val file = node.absolutePath?.let(::File) ?: return false
        if (!file.exists()) {
            Toast.makeText(requireContext(), "文件不存在", Toast.LENGTH_SHORT).show()
            refreshWorkspaceTree()
            return true
        }

        if (resourceWorkspace != null) {
            val workspaces = ConversationWorkspace(requireContext().filesDir)
            confirmDeleteWorkspaceFile(file) { workspaces.deleteResource(resourceWorkspace, file) }
            return true
        }

        showActionMenu(
            listOf(
                Option("改名", icon = R.drawable.ic_edit_outline) {
                    showRenameWorkspaceFileDialog(file)
                },
                Option("删除", icon = R.drawable.ic_delete_outline, destructive = true) {
                    confirmDeleteWorkspaceFile(file)
                }
            )
        )
        return true
    }

    private fun launchWorkspaceExport(path: String, name: String) {
        pendingWorkspaceExport = path
        workspaceExportPicker.launch(workspaceFileExportIntent(name))
    }

    private fun exportableWorkspaceFile(context: Context, path: String): File? {
        val workspaces = ConversationWorkspace(context.filesDir)
        val root = workspaces.linuxDirectory(path.substringBeforeLast('/')) ?: return null
        return runCatching { workspaces.linuxFile(root, path.substringAfterLast('/')) }
            .getOrNull()?.takeIf(File::isFile)
    }

    private fun showRenameWorkspaceFileDialog(file: File) = showRenameWorkspaceFileDialog(file.name) { name ->
        withContext(Dispatchers.IO) {
            val target = File(file.parentFile, name)
            check(!target.exists()) { "已存在同名文件" }
            check(file.renameTo(target)) { "改名失败" }
        }
    }

    private fun showRenameWorkspaceFileDialog(fileName: String, rename: suspend (String) -> Unit) {
        val context = requireContext()
        val nameWithoutExtension = File(fileName).nameWithoutExtension
        val extension = File(fileName).extension
        val editor = context.dialogField(
            hint = "文件名",
            value = fileName,
            input = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        ).apply {
            setSelection(0, nameWithoutExtension.length)
        }
        ManTouDialog(
            context,
            title = "改名文件",
            content = editor,
            secondary = Action("取消"),
            primary = Action("保存", dismissOnClick = false) { dialog ->
                val newName = normalizeWorkspaceFileName(editor.text.toString(), extension)
                if (newName == null) {
                    dialog.showFieldError("文件名不能为空")
                    return@Action
                }
                if (newName == fileName) {
                    dialog.dismiss()
                    return@Action
                }
                viewLifecycleOwner.lifecycleScope.launch {
                    runCatching { rename(newName) }.onSuccess {
                        Toast.makeText(context, "已改名", Toast.LENGTH_SHORT).show()
                        refreshWorkspaceTree()
                        dialog.dismiss()
                    }.onFailure { dialog.showFieldError(it.message ?: "改名失败") }
                }
            }
        ).show()
    }

    private fun normalizeWorkspaceFileName(input: String, originalExtension: String): String? {
        val sanitized = input
            .trim()
            .replace(Regex("[\\\\/:*?\"<>|]+"), "_")
            .trim('_', '-', '.', ' ')

        if (sanitized.isBlank()) return null
        if (sanitized.contains('.')) return sanitized
        return originalExtension
            .takeIf { it.isNotBlank() }
            ?.let { "$sanitized.$it" }
            ?: sanitized
    }

    private fun confirmDeleteWorkspaceFile(file: File, delete: () -> Boolean = file::delete) =
        confirmDeleteWorkspaceFile(file.name) {
            withContext(Dispatchers.IO) { check(delete()) { "删除失败" } }
        }

    private fun confirmDeleteWorkspaceFile(fileName: String, delete: suspend () -> Unit) {
        val context = requireContext()
        ManTouDialog(
            context,
            title = "删除文件",
            message = "确定要删除「$fileName」吗？",
            secondary = Action("取消"),
            primary = Action("删除", destructive = true) {
                viewLifecycleOwner.lifecycleScope.launch {
                    val result = runCatching { delete() }
                    Toast.makeText(context, result.exceptionOrNull()?.message ?: "已删除", Toast.LENGTH_SHORT).show()
                    refreshWorkspaceTree()
                }
            }
        ).show()
    }

    private fun updateAppBarTitleSlide(position: Int, positionOffset: Float) {
        val globalProgress = (position + positionOffset).coerceIn(0f, 2f)
        val availableTitleWidth = binding.titleSwitcher.width
        if (availableTitleWidth <= 0) return

        val capsuleParams = binding.appBarCapsule.layoutParams as FrameLayout.LayoutParams
        val targetCapsuleWidth = dp(118).coerceAtMost(availableTitleWidth)
        if (capsuleParams.width != targetCapsuleWidth) {
            capsuleParams.width = targetCapsuleWidth
            binding.appBarCapsule.layoutParams = capsuleParams
            binding.appBarCapsule.post {
                updateAppBarSegmentIndicator(globalProgress)
            }
            return
        }

        updateAppBarSegmentIndicator(globalProgress)
    }

    private fun updateAppBarSegmentIndicator(globalProgress: Float) {
        val capsule = binding.appBarCapsule
        val availableWidth = capsule.width - capsule.paddingLeft - capsule.paddingRight
        val availableHeight = capsule.height - capsule.paddingTop - capsule.paddingBottom
        if (availableWidth <= 0 || availableHeight <= 0) return

        val segmentWidth = availableWidth / 3f
        val indicator = binding.appBarSegmentIndicator
        val indicatorParams = indicator.layoutParams as FrameLayout.LayoutParams
        val targetWidth = segmentWidth.roundToInt()
        if (indicatorParams.width != targetWidth || indicatorParams.height != availableHeight) {
            indicatorParams.width = targetWidth
            indicatorParams.height = availableHeight
            indicator.layoutParams = indicatorParams
        }

        indicator.translationX = segmentWidth * globalProgress
        updateAppBarTabTint(globalProgress.roundToInt().coerceIn(PAGE_DESKTOP, PAGE_WORKSPACE))
    }

    private fun updateAppBarTabTint(selectedPage: Int) {
        val selectedTint = ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.mt_primary_dark))
        val idleTint = ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.mt_dialog_secondary))

        binding.ivDesktopTab.imageTintList = if (selectedPage == PAGE_DESKTOP) selectedTint else idleTint
        binding.ivChatTab.imageTintList = if (selectedPage == PAGE_CHAT) selectedTint else idleTint
        binding.ivWorkspaceTab.imageTintList = if (selectedPage == PAGE_WORKSPACE) selectedTint else idleTint

        binding.desktopTab.isSelected = selectedPage == PAGE_DESKTOP
        binding.chatTab.isSelected = selectedPage == PAGE_CHAT
        binding.workspaceTab.isSelected = selectedPage == PAGE_WORKSPACE
    }

    private fun updateAppBarAction(position: Int) {
        binding.newChat.contentDescription = when (position) {
            PAGE_CHAT -> "新建会话"
            else -> "返回聊天"
        }
    }

    private fun refreshWorkspaceTree() {
        if (::workspaceFileAdapter.isInitialized) {
            val context = requireContext()
            viewLifecycleOwner.lifecycleScope.launch {
                if (workspaceFileAdapter.itemCount == 0 && AndroidLinuxWorkspace.isAvailable(context)) {
                    workspaceBinding.tvWorkspacePath.text = "正在准备 Linux 工作区…"
                }
                val nodes = readWorkspace { loadWorkspaceNodes(context) }
                workspaceBinding.tvWorkspacePath.text = if (nodes != null) defaultWorkspacePath() else "无法打开工作区"
                if (nodes != null) workspaceFileAdapter.submitNodes(nodes)
            }
        }
    }

    private suspend fun <T> readWorkspace(read: suspend () -> T): T? =
        try {
            read()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            android.util.Log.w("MainFragment", "Unable to read workspace", error)
            null
        }

    private fun defaultWorkspacePath(): String =
        if (AndroidLinuxWorkspace.isAvailable(requireContext())) LinuxWorkspaceDisk.ROOT
        else ConversationWorkspace.ROOT_PATH

    private suspend fun loadWorkspaceNodes(context: Context): List<WorkspaceNode> =
        if (AndroidLinuxWorkspace.isAvailable(context)) LinuxWorkspaceDisk.tree(context)
        else withContext(Dispatchers.IO) { AgentWorkspace.loadWorkspaceTree(context) }

    private fun applyWallpaper() {
        val wallpaperUri = WallpaperStore.getWallpaperUri(requireContext())
        val appearanceSettings = AppearanceSettingsStore.getSettings(requireContext())
        if (::chatAdapter.isInitialized) {
            chatAdapter.updateAppearance(appearanceSettings)
        }
        val wallpaperBackground = binding.wallpaperBackground
        wallpaperBackground.visibility = View.VISIBLE
        val usesCustomWallpaper = wallpaperBackground.showWallpaper(wallpaperUri)
        if (!usesCustomWallpaper && wallpaperUri != null) {
            WallpaperStore.clearWallpaper(requireContext())
            Toast.makeText(requireContext(), "壁纸读取失败，已恢复默认壁纸", Toast.LENGTH_SHORT).show()
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val blur = appearanceSettings.backgroundBlur
            wallpaperBackground.setRenderEffect(
                if (blur > 0f) {
                    RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)
                } else {
                    null
                }
            )
        }
        val analysis = AutoContrastColor.analyze(
            requireContext(),
            appearanceSettings,
            wallpaperBackground.drawable
        )
        binding.wallpaperMask.visibility =
            if (Color.alpha(analysis.maskColor) > 0) View.VISIBLE else View.GONE
        binding.wallpaperMask.setBackgroundColor(analysis.maskColor)
        mainPager.setBackgroundColor(Color.TRANSPARENT)
        chatBinding.root.setBackgroundColor(Color.TRANSPARENT)
        workspaceBinding.root.setBackgroundColor(Color.TRANSPARENT)
        val workspaceSurface = if (usesCustomWallpaper) R.color.mt_glass_card_fill else R.color.mt_surface
        workspaceBinding.workspaceCard.setCardBackgroundColor(requireContext().getColor(workspaceSurface))
        desktopBinding.root.setBackgroundColor(Color.TRANSPARENT)
        dispatchAutoTextColor(appearanceSettings, analysis)
    }

    private fun dispatchAutoTextColor(
        settings: AppearanceSettingsStore.Settings,
        analysis: AutoContrastColor.Analysis
    ) {
        val autoColor = analysis.textColor
        val effective = if (settings.hasFixedTextColor) settings.chatTextColor else autoColor
        if (::chatAdapter.isInitialized) {
            chatAdapter.updateAutoTextColor(autoColor)
        }
        if (::desktopAppAdapter.isInitialized) {
            desktopAppAdapter.updateTextColor(effective)
        }
        if (::workspaceFileAdapter.isInitialized) {
            workspaceFileAdapter.updateTextColor(effective)
        }
        applyAdaptiveForeground(effective)
        applySystemBarContrast(
            analysis.statusBarTextColor,
            analysis.navigationBarTextColor
        )
    }

    private fun applyAdaptiveForeground(color: Int) {
        val secondaryColor = ColorUtils.setAlphaComponent(color, 184)
        chatBinding.tvGreeting.setTextColor(color)
        desktopBinding.tvDesktopEmpty.setTextColor(secondaryColor)
    }

    private fun applySystemBarContrast(statusBarColor: Int, navigationBarColor: Int) {
        (activity as? MainActivity)?.updateSystemBarIconAppearance(
            darkStatusBarIcons = ColorUtils.calculateLuminance(statusBarColor) < 0.5,
            darkNavigationBarIcons = ColorUtils.calculateLuminance(navigationBarColor) < 0.5
        )
    }

    /**
     * 设置侧边栏菜单
     */
    private fun setupDrawerMenu() {
        val host = activity as? MainActivity ?: return
        val menu = LayoutDrawerMenuBinding.bind(host.findViewById(R.id.drawerMenu))
        drawerMenu = menu
        menu.btnNewConversation.setOnClickListener {
            menu.etSessionSearch.text.clear()
            showArchivedSessions = false
            refreshDrawerSessionList()
            mainPager.setCurrentItem(PAGE_CHAT, false)
            createNewSession()
            host.closeDrawer()
        }
        menu.btnHistoryMore.setOnClickListener {
            showActionMenu(listOf(
                Option(if (showArchivedSessions) "返回对话记录" else "查看归档", icon = R.drawable.ic_archive_outline) {
                    showArchivedSessions = !showArchivedSessions
                    menu.etSessionSearch.text.clear()
                    refreshDrawerSessionList()
                },
                Option("设置", icon = R.drawable.setting) {
                    host.closeDrawer()
                    startActivity(Intent(requireContext(), SettingsActivity::class.java))
                },
                Option("清空所有对话", icon = R.drawable.ic_delete_outline, destructive = true) {
                    showClearHistoryDialog()
                }
            ))
        }
        drawerSearchWatcher = menu.etSessionSearch.doOnTextChanged { _, _, _, _ ->
            refreshDrawerSessionList()
        }
        setupSessionRecyclerView(menu.rvSessions)
    }

    /**
     * 显示清空历史确认对话框
     */
    private fun showClearHistoryDialog() {
        ManTouDialog(
            requireContext(),
            title = "清空所有会话",
            message = "确定要删除所有历史会话吗？此操作不可恢复。",
            secondary = Action("取消"),
            primary = Action("清空", destructive = true) {
                viewModel.deleteAllSessions()
                Toast.makeText(requireContext(), "已清空所有会话", Toast.LENGTH_SHORT).show()
                (activity as? MainActivity)?.closeDrawer()
            }
        ).show()
    }

    /**
     * 创建新会话
     */
    private fun createNewSession() {
        viewLifecycleOwner.lifecycleScope.launch {
            if (!viewModel.createEmptySession()) return@launch
            editorBinding.etInput.text?.clear()
            clearSelectedAttachments()
            Toast.makeText(requireContext(), "已创建新会话", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 初始化会话列表 RecyclerView
     */
    private fun setupSessionRecyclerView(rvSessions: RecyclerView) {
        sessionAdapter = SessionAdapter(
            onSessionClick = { session ->
                mainPager.setCurrentItem(PAGE_CHAT, false)
                viewModel.switchToSession(session.sessionId)
                (activity as? MainActivity)?.closeDrawer()
                Toast.makeText(requireContext(), "已切换到: ${session.title}", Toast.LENGTH_SHORT).show()
            },
            onSessionLongClick = { session ->
                showSessionActions(session)
            }
        )

        rvSessions.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = sessionAdapter
            itemAnimator = null
        }
        refreshDrawerSessionList()
    }

    private fun refreshDrawerSessionList() {
        val menu = drawerMenu ?: return
        if (!::sessionAdapter.isInitialized) return
        val drawerSearchQuery = menu.etSessionSearch.text.toString().trim()
        val source = if (drawerSearchQuery.isNotBlank()) {
            (activeSessions + archivedSessions).distinctBy { it.sessionId }
        } else if (showArchivedSessions) {
            archivedSessions
        } else {
            activeSessions
        }
        val visibleSessions = if (drawerSearchQuery.isBlank()) {
            source
        } else {
            source.filter { it.title.contains(drawerSearchQuery, ignoreCase = true) }
        }

        menu.tvSessionSectionTitle.text = when {
            drawerSearchQuery.isNotBlank() -> "搜索结果"
            showArchivedSessions -> "归档对话"
            else -> "对话记录"
        }
        menu.tvEmptySessions.text = when {
            drawerSearchQuery.isNotBlank() -> "没有匹配的对话"
            showArchivedSessions -> "暂无归档对话"
            else -> "暂无记录"
        }
        menu.tvEmptySessions.isVisible = visibleSessions.isEmpty()
        menu.rvSessions.isVisible = visibleSessions.isNotEmpty()

        sessionAdapter.setRunningSessionIds(runningSessionIds)
        sessionAdapter.submitList(visibleSessions)
    }

    /**
     * 显示会话操作菜单
     */
    private fun showSessionActions(session: ChatSessionEntity) {
        val archiveLabel = if (session.isArchived) "取消归档" else "归档"
        showActionMenu(
            listOf(
                Option(archiveLabel, icon = R.drawable.ic_archive_outline) {
                    val nextArchived = !session.isArchived
                    viewModel.setSessionArchived(session.sessionId, nextArchived)
                    Toast.makeText(
                        requireContext(),
                        if (nextArchived) "已归档会话" else "已取消归档",
                        Toast.LENGTH_SHORT
                    ).show()
                },
                Option("删除", icon = R.drawable.ic_delete_outline, destructive = true) {
                    showDeleteSessionDialog(session)
                }
            )
        )
    }

    /**
     * 显示删除会话确认对话框
     */
    private fun showDeleteSessionDialog(session: ChatSessionEntity) {
        ManTouDialog(
            requireContext(),
            title = "删除会话",
            message = "确定要删除会话「${session.title}」吗？",
            secondary = Action("取消"),
            primary = Action("删除", destructive = true) {
                viewModel.deleteSession(session.sessionId)
                Toast.makeText(requireContext(), "已删除会话", Toast.LENGTH_SHORT).show()
            }
        ).show()
    }

    private fun showMessageActions(message: ChatMessage) {
        val items = mutableListOf<Option>()

        if (message.role != ChatMessage.ROLE_USER) {
            items += Option(getString(R.string.chat_markdown_select_source), icon = R.drawable.ic_select_text) {
                showSelectableMessageText(message)
            }
        }

        items += Option("删除", icon = R.drawable.ic_delete_outline, destructive = true) {
            confirmDeleteMessage(message)
        }

        if (message.role == ChatMessage.ROLE_USER) {
            items += Option("修改", icon = R.drawable.ic_edit_outline) {
                showEditMessageDialog(message)
            }
        }

        showActionMenu(items)
    }

    private fun showSelectableMessageText(message: ChatMessage) {
        val text = if (message.role == ChatMessage.ROLE_ASSISTANT) {
            LinuxWorkspaceAttachment.splitMessage(message.content).text
        } else message.content
        if (text.isEmpty()) {
            Toast.makeText(requireContext(), "没有可复制的文本", Toast.LENGTH_SHORT).show()
            return
        }

        val context = requireContext()
        val textView = TextView(context).apply {
            this.text = text
            setTextIsSelectable(true)
            textSize = 15f
            setTextColor(context.getColor(R.color.mt_text_primary))
            setLineSpacing(dp(3).toFloat(), 1f)
        }
        ManTouDialog(
            context,
            title = getString(R.string.chat_markdown_select_source),
            content = textView,
            primary = Action("关闭")
        ).show()
    }

    private fun confirmDeleteMessage(message: ChatMessage) {
        if (message.messageId <= 0) {
            Toast.makeText(requireContext(), "该消息无法删除", Toast.LENGTH_SHORT).show()
            return
        }
        ManTouDialog(
            requireContext(),
            title = "删除消息",
            message = "确定要删除这条消息吗？",
            secondary = Action("取消"),
            primary = Action("删除", destructive = true) {
                viewModel.deleteMessage(message.messageId)
                Toast.makeText(requireContext(), "已删除", Toast.LENGTH_SHORT).show()
            }
        ).show()
    }

    private fun showEditMessageDialog(message: ChatMessage) {
        if (message.messageId <= 0) {
            Toast.makeText(requireContext(), "该消息无法修改", Toast.LENGTH_SHORT).show()
            return
        }
        if (message.role != ChatMessage.ROLE_USER) {
            Toast.makeText(requireContext(), "只能修改用户请求", Toast.LENGTH_SHORT).show()
            return
        }

        val context = requireContext()
        val editor = context.dialogField(
            hint = "消息内容",
            value = if (viewModel.chatMode == ChatMode.CHAT_ONLY) {
                ChatContextFormatter.contentForContext(message, ChatMode.CHAT_ONLY)
            } else message.content,
            input = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            multiline = true
        ).apply {
            minLines = 4
            maxLines = 12
        }
        ManTouDialog(
            context,
            title = "修改消息",
            content = editor,
            secondary = Action("取消"),
            primary = Action("重新发送", dismissOnClick = false) { dialog ->
                val newContent = editor.text.toString().trim()
                if (newContent.isBlank()) {
                    dialog.showFieldError("消息不能为空")
                } else {
                    viewModel.editUserMessageAndRegenerate(message.messageId, newContent, viewModel.chatMode)
                    Toast.makeText(context, "已重新发送", Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                }
            }
        ).show()
    }

    private fun showActionMenu(items: List<Option>) {
        if (items.isEmpty()) return
        val hostActivity = activity?.takeUnless { it.isFinishing || it.isDestroyed } ?: return
        actionMenuDialog?.dismiss()
        val dialog = ManTouDialog(hostActivity, options = items)
        actionMenuDialog = dialog
        dialog.setOnDismissListener { if (actionMenuDialog === dialog) actionMenuDialog = null }
        dialog.show()
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    private fun dp(value: Float): Int {
        return (value * resources.displayMetrics.density).roundToInt()
    }

    /**
     * 初始化聊天 RecyclerView
     */
    private fun setupChatRecyclerView() {
        chatAdapter = ChatAdapter(
            deviceHost = webAppDeviceHost,
            onDataChanged = { updateGreetingVisibility() },
            onFullscreenClick = { htmlPath ->
                val intent = Intent(requireContext(), VirtualAppActivity::class.java).apply {
                    putExtra(VirtualAppActivity.EXTRA_HTML_PATH, htmlPath)
                }
                startActivity(intent)
            },
            onMessageLongClick = { message ->
                showMessageActions(message)
            },
            onActiveWebViewChanged = { webView ->
                activeAppWebView = webView
            },
            onWebViewReleased = { webView ->
                if (activeAppWebView === webView) {
                    activeAppWebView = null
                }
            }
        )

        val chatLayout = ChatLayoutManager(requireContext()) {
            !isChatScrollActive && _chatBinding != null && !isSelectingChatText()
        }
        chatBinding.rvChat.apply {
            layoutManager = chatLayout
            adapter = chatAdapter
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                    super.onScrollStateChanged(recyclerView, newState)
                    isChatScrollActive = newState != RecyclerView.SCROLL_STATE_IDLE
                    if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                        chatLayout.onUserDrag()
                        if (chatAdapter.itemCount > 0) setChatComposerCompact(true)
                    }
                    if (!isChatScrollActive) {
                        pendingMessagesWhileScrolling?.let { pendingMessages ->
                            pendingMessagesWhileScrolling = null
                            renderChatMessages(pendingMessages)
                        }
                    }
                }
            })
            // 设置 item 动画（可选）
            itemAnimator = null  // 禁用动画以避免闪烁，或使用自定义动画
        }
        chatBinding.inputContainer.addOnLayoutChangeListener {
            _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top == oldBottom - oldTop) return@addOnLayoutChangeListener
            val shouldKeepLatestMessageVisible = !composerInMotion && !isChatScrollActive && shouldFollowNewMessages()
            updateChatListScrollBoundary()
            if (shouldKeepLatestMessageVisible) scrollChatToBottom()
        }
        chatAdapter.updateAppearance(AppearanceSettingsStore.getSettings(requireContext()))
    }

    private fun updateGreetingVisibility() {
        val greeting = _chatBinding?.flGreeting ?: return
        val hasChatContent = latestChatMessages.isNotEmpty() ||
            currentGenerateTaskState?.harnessEvents?.isNotEmpty() == true ||
            (::chatAdapter.isInitialized && chatAdapter.itemCount > 0)
        val targetVisibility = if (lastImeVisible || isTaskRunning || hasChatContent) View.GONE else View.VISIBLE
        if (greeting.visibility != targetVisibility) {
            greeting.visibility = targetVisibility
        }
    }

    /**
     * 观察 ViewModel 数据变化
     */
    private fun observeViewModel() {
        // 观察消息列表
        viewModel.messages.observe(viewLifecycleOwner) { messages ->
            latestChatMessages = messages
            latestChatMessagesSessionId = viewModel.currentSessionId.value
            renderChatMessages(messages)
        }

        viewModel.currentSessionTokenUsage.observe(viewLifecycleOwner) { usage ->
            currentConsumedTokens = usage.totalTokens
            currentTokenUsageIncludesEstimate = usage.includesEstimate
            updateContextProgressIndicator()
        }

        // 观察所有会话列表
        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.allSessions.collect { sessions ->
                activeSessions = sessions
                refreshDrawerSessionList()
            }
        }

        // 观察已归档会话列表
        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.archivedSessions.collect { sessions ->
                archivedSessions = sessions
                refreshDrawerSessionList()
            }
        }

        // 观察加载状态
        viewModel.isLoading.observe(viewLifecycleOwner) { isLoading ->
            updateSendButtonState(isLoading)
        }

        viewModel.runningSessionIds.observe(viewLifecycleOwner) { sessionIds ->
            runningSessionIds = sessionIds
            if (::sessionAdapter.isInitialized) {
                sessionAdapter.setRunningSessionIds(sessionIds)
            }
        }

        viewModel.isGeneratingApp.observe(viewLifecycleOwner) { isGeneratingApp ->
            setKeepScreenOn(isGeneratingApp)
            if (isGeneratingApp) ensureHarnessNotificationPermission()
        }

        viewModel.generateTaskStates.observe(viewLifecycleOwner) { states ->
            generateTaskStates = states
            renderGenerateTaskState(states[viewModel.currentSessionId.value])
            if (::chatAdapter.isInitialized) {
                renderChatMessages(latestChatMessages)
            }
        }

        // 观察错误消息
        viewModel.errorMessage.observe(viewLifecycleOwner) { error ->
            error?.let {
                Toast.makeText(requireContext(), it, Toast.LENGTH_LONG).show()
                viewModel.clearError()
            }
        }

        viewModel.workspaceAttachmentsSaved.observe(viewLifecycleOwner) {
            refreshWorkspaceTree()
        }

        // 观察当前会话 ID
        viewModel.currentSessionId.observe(viewLifecycleOwner) { sessionId ->
            pendingMessagesWhileScrolling = null
            forceScrollToLatestMessage = true
            if (latestChatMessagesSessionId != sessionId) {
                latestChatMessages = emptyList()
                latestChatMessagesSessionId = sessionId
            }
            renderGenerateTaskState(sessionId?.let(generateTaskStates::get))
            if (::chatAdapter.isInitialized) {
                renderChatMessages(latestChatMessages)
            }
            // 可以在这里更新 UI，显示当前会话信息
        }

        viewModel.selectedWorkspace.observe(viewLifecycleOwner) { path ->
            val displayPath = path ?: defaultWorkspacePath()
            composerState.workspaceLabel =
                if (displayPath == LinuxWorkspaceDisk.ROOT) "Linux 工作区"
                else "工作区 · ${path?.substringAfterLast('/') ?: "根目录"}"
            composerState.workspacePath = displayPath
        }

        // 观察当前活跃模型名称
        viewModel.activeModelName.observe(viewLifecycleOwner) { modelName ->
            val name = modelName?.takeIf { it.isNotBlank() }
            updateChatInputHint(name)
            renderActiveModel(name)
            val providerId = ActiveModelStore.getActiveProviderId(requireContext())
            if (providerId != null && name != null) {
                viewLifecycleOwner.lifecycleScope.launch {
                    val provider = providerRepository.getProviderById(providerId)
                    if (ActiveModelStore.getActiveProviderId(requireContext()) == providerId &&
                        ActiveModelStore.getActiveModelName(requireContext()) == name
                    ) {
                        renderActiveModel(name, provider?.name.orEmpty())
                    }
                }
            }
        }

        // 观察未配置模型事件
        viewModel.noModelConfigured.observe(viewLifecycleOwner) { noModel ->
            if (noModel) {
                Toast.makeText(requireContext(), "请先配置模型后再使用", Toast.LENGTH_LONG).show()
                viewModel.clearNoModelConfigured()
            }
        }

        viewModel.appGenerated.observe(viewLifecycleOwner) { htmlPath ->
            if (htmlPath != null) {
                refreshWorkspaceTree()
                viewModel.clearAppGenerated()
            }
        }
    }

    private fun renderGenerateTaskState(taskState: GenerateTaskState?) {
        val wasCodePreviewVisible = chatBinding.generateCodeCard.visibility == View.VISIBLE
        val hasCodePreview = taskState != null &&
            (taskState.code.isNotBlank() || taskState.projectFiles.isNotEmpty())
        val visibilityChanged = wasCodePreviewVisible != hasCodePreview
        val shouldKeepLatestMessageVisible = visibilityChanged &&
            ::chatAdapter.isInitialized && shouldFollowNewMessages()
        currentGenerateTaskState = taskState
        codeEditorDialog?.takeIf { it.isShowing && it.sessionId != null }?.let { dialog ->
            if (taskState != null && taskState.sessionId == dialog.sessionId) {
                dialog.updateProject(taskState)
            } else {
                dialog.dismiss()
            }
        }
        if (!hasCodePreview) {
            chatBinding.generateCodeCard.visibility = View.GONE
            if (visibilityChanged) updateChatListScrollBoundary()
            if (shouldKeepLatestMessageVisible) scrollChatToBottom()
            return
        }

        chatBinding.generateCodeCard.visibility = View.VISIBLE
        val language = codePreviewLanguage(taskState)
        val metadata = codePreviewMetadata(taskState.activeFilePath, taskState.code)
        chatBinding.tvGenerateCodeLanguage.text = language
        chatBinding.tvGenerateCodeTitle.text = if (taskState.projectFiles.size > 1) {
            "项目源码 · ${taskState.projectFiles.size} 文件"
        } else {
            "源码预览"
        }
        chatBinding.tvGenerateCodeStatus.text = metadata
        chatBinding.tvGenerateCodePreview.text = buildGenerateCodePreview(taskState)
        chatBinding.generateCodeCard.contentDescription = "打开${chatBinding.tvGenerateCodeTitle.text}，$language，$metadata"
        if (visibilityChanged) updateChatListScrollBoundary()
        if (shouldKeepLatestMessageVisible) scrollChatToBottom()
    }

    private fun buildGenerateCodePreview(taskState: GenerateTaskState): String {
        if (taskState.code.isBlank()) {
            return taskState.status
        }
        return taskState.code
            .lineSequence()
            .filter { it.isNotBlank() }
            .takeLastLines(3)
            .joinToString("\n")
    }

    private fun Sequence<String>.takeLastLines(count: Int): List<String> {
        val lines = ArrayDeque<String>(count)
        forEach { line ->
            if (lines.size == count) lines.removeFirst()
            lines.addLast(line)
        }
        return lines.toList()
    }

    private fun showGenerateCodeEditor() {
        val taskState = currentGenerateTaskState ?: return
        createCodeViewer(taskState.sessionId).apply {
            updateProject(taskState)
            show()
        }
    }

    private fun createCodeViewer(sessionId: Long? = null): CodeViewerDialog {
        codeEditorDialog?.dismiss()
        val dialog = CodeViewerDialog(requireContext(), viewLifecycleOwner.lifecycleScope, sessionId)
        dialog.setOnDismissListener {
            if (codeEditorDialog === dialog) codeEditorDialog = null
        }
        codeEditorDialog = dialog
        return dialog
    }

    private fun fillInputWithAppPrompt() {
        val prompt = "生成一个应用："
        editorBinding.etInput.setText(prompt)
        editorBinding.etInput.setSelection(prompt.length)
        switchToActiveState()
    }

    private fun fillInputWithMemoryPrompt() {
        val prompt = "请记住："
        editorBinding.etInput.setText(prompt)
        editorBinding.etInput.setSelection(prompt.length)
        switchToActiveState()
    }

    private fun onAttachmentsSelected(uris: List<Uri>) {
        if (uris.isEmpty()) return

        val context = requireContext()
        uris.forEach(::persistReadPermission)
        viewLifecycleOwner.lifecycleScope.launch {
            val attachments = withContext(Dispatchers.IO) {
                uris.distinct().map { ChatWorkspaceAttachments.describe(context, it) }
            }
            selectedAttachments += attachments.filter { attachment ->
                selectedAttachments.none { it.uri == attachment.uri }
            }
            renderSelectedAttachments()
            updateCurrentContextTokens()
        }
    }

    private fun persistReadPermission(uri: Uri) {
        runCatching {
            requireContext().contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
    }

    private fun renderSelectedAttachments() {
        val strip = editorBinding.selectedImageStrip
        val loader = Glide.with(this)
        for (index in 0 until strip.childCount) {
            val thumbnail = (strip.getChildAt(index) as FrameLayout).getChildAt(0)
            if (thumbnail is ImageView) loader.clear(thumbnail)
        }
        strip.removeAllViews()
        editorBinding.selectedImageScroll.isVisible = selectedAttachments.isNotEmpty()

        val context = requireContext()
        selectedAttachments.forEachIndexed { index, attachment ->
            val card = FrameLayout(context).apply {
                background = context.dialogShape(R.color.mt_dialog_control, 14)
                clipToOutline = true
            }
            val preview = if (attachment.isImage) {
                ImageView(context).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    contentDescription = "预览 ${attachment.displayName}"
                    isFocusable = true
                    setOnClickListener { showImagePreview(attachment.uri, attachment.displayName) }
                    loader.load(attachment.uri).centerCrop().error(R.drawable.ic_input_image).into(this)
                }
            } else {
                TextView(context).apply {
                    text = attachment.displayName
                    textSize = 12f
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    gravity = Gravity.CENTER_VERTICAL
                    setTextColor(context.getColor(R.color.mt_text_primary))
                    setPaddingRelative(dp(10), 0, dp(28), 0)
                    setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_file_outline, 0, 0, 0)
                    compoundDrawablePadding = dp(6)
                }
            }
            card.addView(preview, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ))
            val remove = ImageButton(context).apply {
                background = context.dialogRipple(R.color.mt_surface, 50)
                elevation = dp(2).toFloat()
                setImageResource(R.drawable.ic_dialog_close)
                imageTintList = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.mt_text_primary))
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(dp(4), dp(4), dp(4), dp(4))
                contentDescription = "移除 ${attachment.displayName}"
                setOnClickListener {
                    selectedAttachments.remove(attachment)
                    renderSelectedAttachments()
                    updateCurrentContextTokens()
                }
            }
            card.addView(remove, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(4)
                marginEnd = dp(4)
            })
            strip.addView(card, LinearLayout.LayoutParams(dp(if (attachment.isImage) 64 else 144), dp(64)).apply {
                if (index < selectedAttachments.lastIndex) marginEnd = dp(8)
            })
        }
    }

    private fun clearSelectedAttachments() {
        selectedAttachments.clear()
        renderSelectedAttachments()
        updateCurrentContextTokens()
    }

    private fun renderActiveModel(modelName: String?, providerName: String = "") {
        editorBinding.tvActiveModel.text = modelName ?: "选择模型"
        editorBinding.ivActiveModelIcon.setImageResource(chatModelIcon(modelName.orEmpty(), providerName))
        editorBinding.ivModelPicker.contentDescription =
            modelName?.let { "选择模型，当前模型 $it" } ?: "选择模型"
    }

    private fun showModelPickerPanel() {
        if (modelPickerDialog?.isShowing == true) return
        hideKeyboard()
        editorBinding.etInput.clearFocus()

        val context = requireContext()
        val picker = ChatModelPicker(
            context,
            activeProviderId = ActiveModelStore.getActiveProviderId(context),
            activeModelName = ActiveModelStore.getActiveModelName(context),
            onConfigure = { startActivity(Intent(context, ModelSettingActivity::class.java)) },
            onSelected = { option ->
                ActiveModelStore.setActive(context, option.providerId, option.modelName)
                renderActiveModel(option.modelName, option.providerName)
                viewModel.refreshActiveModel()
            }
        )
        modelPickerDialog = picker.dialog
        picker.dialog.setOnDismissListener {
            if (modelPickerDialog === picker.dialog) modelPickerDialog = null
        }
        picker.dialog.show()

        viewLifecycleOwner.lifecycleScope.launch {
            val models = withContext(Dispatchers.IO) {
                providerRepository.getAllProvidersOnce().flatMap { provider ->
                    providerRepository.getModelsForProviderOnce(provider.providerId).map { model ->
                        ChatModelOption(provider.providerId, provider.name, model.modelName)
                    }
                }
            }
            if (picker.dialog.isShowing) picker.showModels(models)
        }
    }

    private fun showMimoVoiceKeyDialog(startAfterActivation: Boolean) {
        val context = requireContext()
        val apiKeyInput = context.dialogField(
            hint = "MiMo API Key",
            value = VoiceInputModelStore.getActiveApiKey(context),
            input = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        )
        ManTouDialog(
            context,
            title = "MiMo 语音输入",
            message = "输入可用的 MiMo API Key，校验通过后会激活 ${VoiceTranscriptionApiService.MIMO_ASR_MODEL}。",
            content = apiKeyInput,
            secondary = Action("取消"),
            primary = Action("激活", dismissOnClick = false) { dialog ->
                val apiKey = apiKeyInput.text?.toString().orEmpty()
                val button = checkNotNull(dialog.primaryButton)
                button.isEnabled = false
                button.text = "校验中…"
                viewLifecycleOwner.lifecycleScope.launch {
                    val result = VoiceTranscriptionApiService.activateMimoAsr(apiKey)
                    if (!dialog.isShowing) return@launch
                    button.isEnabled = true
                    button.text = "激活"
                    result.onSuccess { config ->
                        VoiceInputModelStore.setActive(context, config)
                        Toast.makeText(context, "MiMo 语音输入已激活", Toast.LENGTH_SHORT).show()
                        dialog.dismiss()
                        if (startAfterActivation) startVoiceInputWithConfiguredModel()
                    }.onFailure { error ->
                        Toast.makeText(context, error.message ?: "MiMo API Key 校验失败", Toast.LENGTH_LONG).show()
                    }
                }
            }
        ).show()
    }

    private fun onVoiceInputClicked() {
        when {
            isVoiceTranscribing -> {
                Toast.makeText(requireContext(), "正在识别语音，请稍等", Toast.LENGTH_SHORT).show()
            }
            isVoiceRecording -> {
                stopVoiceInputAndTranscribe()
            }
            VoiceInputModelStore.getActiveConfig(requireContext()) == null -> {
                showMimoVoiceKeyDialog(startAfterActivation = true)
            }
            else -> {
                startVoiceInputWithConfiguredModel()
            }
        }
    }

    private fun startVoiceInputWithConfiguredModel() {
        if (isVoiceRecording || isVoiceTranscribing) return

        if (ContextCompat.checkSelfPermission(
                requireContext(),
                Manifest.permission.RECORD_AUDIO
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingVoiceStartAfterPermission = true
            requestAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }

        viewLifecycleOwner.lifecycleScope.launch {
            val config = resolveVoiceInputConfig()
            if (config == null) {
                showMimoVoiceKeyDialog(startAfterActivation = true)
                return@launch
            }
            startVoiceRecording(config)
        }
    }

    private fun resolveVoiceInputConfig(): VoiceInputConfig? {
        return VoiceInputModelStore.getActiveConfig(requireContext())
    }

    private fun startVoiceRecording(config: VoiceInputConfig) {
        val outputFile = File(requireContext().cacheDir, "voice-input-${System.currentTimeMillis()}.wav")
        val recorder = WavAudioRecorder(outputFile)

        runCatching {
            recorder.start()
        }.onSuccess {
            voiceRecorder = recorder
            voiceInputFile = outputFile
            voiceRecordingConfig = config
            isVoiceRecording = true
            updateVoiceInputButtonState()
            hideKeyboard()
            Toast.makeText(requireContext(), "正在语音输入，再次点击结束", Toast.LENGTH_SHORT).show()
        }.onFailure { error ->
            runCatching { recorder.cancel() }
            outputFile.delete()
            voiceRecorder = null
            voiceInputFile = null
            voiceRecordingConfig = null
            isVoiceRecording = false
            updateVoiceInputButtonState()
            Toast.makeText(requireContext(), "无法开始录音: ${error.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun stopVoiceInputAndTranscribe() {
        val recorder = voiceRecorder ?: return
        val audioFile = voiceInputFile
        val config = voiceRecordingConfig

        isVoiceRecording = false
        isVoiceTranscribing = true
        voiceRecorder = null
        voiceInputFile = null
        voiceRecordingConfig = null
        updateVoiceInputButtonState()

        val pcmBytes = runCatching { recorder.stop() }.getOrDefault(-1L)

        if (pcmBytes <= 0L || audioFile == null || config == null || audioFile.length() <= 0L) {
            audioFile?.delete()
            isVoiceTranscribing = false
            updateVoiceInputButtonState()
            Toast.makeText(requireContext(), "录音时间太短，请重试", Toast.LENGTH_SHORT).show()
            return
        }

        Toast.makeText(requireContext(), "正在识别语音...", Toast.LENGTH_SHORT).show()
        viewLifecycleOwner.lifecycleScope.launch {
            val result = VoiceTranscriptionApiService.transcribe(config, audioFile)
            audioFile.delete()
            isVoiceTranscribing = false
            updateVoiceInputButtonState()
            result.onSuccess { text ->
                appendVoiceTextToInput(text)
            }.onFailure { error ->
                Toast.makeText(requireContext(), error.message ?: "语音识别失败", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun appendVoiceTextToInput(text: String) {
        val current = editorBinding.etInput.text?.toString().orEmpty()
        val separator = if (current.isBlank() || current.endsWith("\n") || current.endsWith(" ")) "" else " "
        val next = current + separator + text.trim()
        editorBinding.etInput.setText(next)
        editorBinding.etInput.setSelection(editorBinding.etInput.text?.length ?: 0)
        updateCurrentContextTokens()
    }

    private fun cancelVoiceInput(deleteFile: Boolean = true) {
        runCatching { voiceRecorder?.cancel() }
        if (deleteFile) {
            voiceInputFile?.delete()
        }
        voiceRecorder = null
        voiceInputFile = null
        voiceRecordingConfig = null
        isVoiceRecording = false
        isVoiceTranscribing = false
        pendingVoiceStartAfterPermission = false
        if (_chatBinding != null) {
            updateVoiceInputButtonState()
        }
    }

    private fun updateVoiceInputButtonState() {
        val button = editorBinding.ivVoiceInput
        when {
            isVoiceRecording -> {
                button.isEnabled = true
                button.alpha = 1f
                button.imageTintList = ColorStateList.valueOf(button.context.getColor(R.color.mt_error))
                button.contentDescription = "结束语音输入"
            }
            isVoiceTranscribing -> {
                button.isEnabled = false
                button.alpha = 0.55f
                button.imageTintList = ColorStateList.valueOf(button.context.getColor(R.color.mt_text_secondary))
                button.contentDescription = "正在识别语音"
            }
            else -> {
                button.isEnabled = true
                button.alpha = 1f
                button.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(button.context, R.color.mt_text_primary))
                button.contentDescription = "语音输入"
            }
        }
    }

    private fun showContextLimitDialog() {
        ManTouSheet(requireContext(), buildContextLimitSheet()).show()
    }

    private fun buildContextLimitSheet(): View {
        var syncing = false
        var currentLimit = ContextLimitStore.getTokenLimit(requireContext())
        lateinit var saveLimitAction: (Int, Boolean) -> Unit

        val sheet = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            isFocusableInTouchMode = true
        }
        val header = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), 0)
        }
        sheet.addView(header)

        val scroll = ScrollView(requireContext()).apply {
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val container = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(22))
        }
        scroll.addView(
            container,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        sheet.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))

        header.addView(
            TextView(requireContext()).apply {
                text = "上下文控制"
                textSize = 18f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(context.getColor(R.color.mt_text_primary))
                ViewCompat.setAccessibilityHeading(this, true)
            }
        )

        header.addView(
            TextView(requireContext()).apply {
                text = "当前上下文是下一次请求的预计占用；累计消耗会叠加本会话的每次模型请求。"
                textSize = 14f
                setTextColor(context.getColor(R.color.mt_dialog_secondary))
                setLineSpacing(dp(3).toFloat(), 1f)
            },
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(14)
            }
        )

        header.addView(divider(), LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(1)
        ).apply {
            topMargin = dp(18)
        })

        val statsCard = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            background = context.dialogShape(R.color.mt_dialog_control, 14)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        val currentValue = createStatValue(formatNumber(currentContextTokens), requireContext().getColor(R.color.mt_text_primary))
        val consumedValue = createStatValue(formatConsumedTokens(), requireContext().getColor(R.color.mt_text_primary))
        val targetValue = createStatValue(formatNumber(currentLimit), requireContext().getColor(R.color.mt_primary_dark))
        val percentValue = createStatValue(formatPercent(currentContextTokens, currentLimit), requireContext().getColor(R.color.mt_success))
        statsCard.addView(createStatRow(
            createStatColumn("当前上下文", currentValue),
            createStatColumn("累计消耗", consumedValue)
        ))
        statsCard.addView(divider(), LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(1)
        ).apply {
            topMargin = dp(8)
            bottomMargin = dp(8)
        })
        statsCard.addView(createStatRow(
            createStatColumn("目标阈值", targetValue),
            createStatColumn("占用比例", percentValue)
        ))
        container.addView(statsCard)
        container.addView(buildChatOutputLimitRow(), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(12)
        })
        container.addView(buildValidationStrategyRow(), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(12)
        })

        container.addView(divider(), LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(1)
        ).apply {
            topMargin = dp(22)
            bottomMargin = dp(28)
        })

        val slider = Slider(requireContext()).apply {
            valueFrom = ContextLimitStore.MIN_TOKEN_LIMIT.toFloat()
            valueTo = ContextLimitStore.MAX_TOKEN_LIMIT.toFloat()
            value = currentLimit.toFloat()
        }
        container.addView(slider)

        val optionsGrid = GridLayout(requireContext()).apply {
            columnCount = 4
            useDefaultMargins = false
        }
        val optionButtons = mutableMapOf<Int, TextView>()
        ContextLimitStore.TOKEN_OPTIONS.forEach { option ->
            val button = TextView(requireContext()).apply {
                text = formatCompactToken(option)
                gravity = Gravity.CENTER
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD
                includeFontPadding = false
                setOnClickListener {
                    saveLimitAction(option, true)
                }
            }
            optionButtons[option] = button
            optionsGrid.addView(
                button,
                GridLayout.LayoutParams().apply {
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    width = 0
                    height = dp(48)
                    setMargins(dp(3), 0, dp(3), dp(8))
                }
            )
        }
        container.addView(
            optionsGrid,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(18)
            }
        )

        container.addView(
            TextView(requireContext()).apply {
                text = "精确阈值"
                textSize = 15f
                setTextColor(context.getColor(R.color.mt_text_secondary))
            },
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
                leftMargin = dp(16)
            }
        )

        val exactInput = requireContext().dialogField(
            hint = "精确阈值",
            value = currentLimit.toString(),
            input = InputType.TYPE_CLASS_NUMBER
        )
        container.addView(
            exactInput,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(6)
            }
        )

        container.addView(
            TextView(requireContext()).apply {
                text = "默认 ${formatNumber(ContextLimitStore.DEFAULT_TOKEN_LIMIT)}，" +
                    "范围 ${formatNumber(ContextLimitStore.MIN_TOKEN_LIMIT)} - " +
                    "${formatNumber(ContextLimitStore.MAX_TOKEN_LIMIT)}；≈ 表示供应商未返回 usage 时的估算值"
                textSize = 14f
                setTextColor(context.getColor(R.color.mt_text_muted))
            },
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
                leftMargin = dp(16)
            }
        )

        val savedRow = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        savedRow.addView(
            TextView(requireContext()).apply {
                text = "✓"
                gravity = Gravity.CENTER
                textSize = 17f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(context.getColor(R.color.mt_text_secondary))
                background = context.dialogShape(R.color.mt_dialog_control, 13)
            },
            LinearLayout.LayoutParams(dp(27), dp(27))
        )
        savedRow.addView(
            TextView(requireContext()).apply {
                text = "已自动保存"
                textSize = 17f
                setTextColor(context.getColor(R.color.mt_text_secondary))
            },
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                leftMargin = dp(12)
            }
        )
        container.addView(
            savedRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(22)
            }
        )

        fun refreshSheet(limit: Int) {
            val clamped = limit.coerceIn(
                ContextLimitStore.MIN_TOKEN_LIMIT,
                ContextLimitStore.MAX_TOKEN_LIMIT
            )
            currentLimit = clamped
            currentValue.text = formatNumber(currentContextTokens)
            consumedValue.text = formatConsumedTokens()
            targetValue.text = formatNumber(clamped)
            percentValue.text = formatPercent(currentContextTokens, clamped)
            optionButtons.forEach { (option, button) ->
                val selected = option == clamped
                button.isSelected = selected
                button.setTextColor(requireContext().getColor(
                    if (selected) R.color.mt_on_primary else R.color.mt_dialog_secondary
                ))
                button.background = requireContext().dialogRipple(
                    if (selected) R.color.mt_primary_dark else R.color.mt_dialog_control,
                    24,
                    onDark = selected
                )
            }
            updateContextProgressIndicator()
        }

        saveLimitAction = { limit, updateInput ->
            if (!syncing) {
                val clamped = limit.coerceIn(
                    ContextLimitStore.MIN_TOKEN_LIMIT,
                    ContextLimitStore.MAX_TOKEN_LIMIT
                )
                ContextLimitStore.setTokenLimit(requireContext(), clamped)
                syncing = true
                if (slider.value.roundToInt() != clamped) {
                    slider.value = clamped.toFloat()
                }
                if (updateInput && exactInput.text?.toString() != clamped.toString()) {
                    exactInput.setText(clamped.toString())
                    exactInput.setSelection(exactInput.text?.length ?: 0)
                }
                syncing = false
                refreshSheet(clamped)
            }
        }

        slider.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                saveLimitAction(value.roundToInt(), true)
            }
        }
        exactInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (syncing) return
                val parsed = s?.toString()?.toIntOrNull() ?: return
                saveLimitAction(parsed, false)
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        refreshSheet(currentLimit)

        return sheet
    }

    private fun buildChatOutputLimitRow(): View {
        val context = requireContext()
        return buildContextControlRow({ "单次回复上限 · ${formatNumber(ContextLimitStore.getChatOutputLimit(context))} Token" }) { refresh ->
            val current = ContextLimitStore.getChatOutputLimit(context)
            ManTouDialog(
                context,
                title = "单次回复上限",
                message = "适用于普通聊天。常用 16,384，长文可选 32,768。模型或服务可能有更低的上限。",
                options = ContextLimitStore.CHAT_OUTPUT_OPTIONS.map { limit ->
                    Option("${formatNumber(limit)} Token", checked = current == limit) {
                        ContextLimitStore.setChatOutputLimit(context, limit)
                        refresh()
                    }
                }
            ).show()
        }
    }

    private fun buildValidationStrategyRow(): View {
        val context = requireContext()
        return buildContextControlRow({ "验收策略 · ${HarnessSettingsStore.validation(context).label}" }) { refresh ->
            val current = HarnessSettingsStore.validation(context)
            ManTouDialog(
                context,
                title = "验收策略",
                message = "设置新任务的验收设备范围和页面自测要求。",
                options = HarnessValidationProfile.entries.map { option ->
                    Option(option.label, option.description, checked = current == option) {
                        HarnessSettingsStore.setValidation(context, option)
                        refresh()
                    }
                }
            ).show()
        }
    }

    private fun buildContextControlRow(label: () -> String, open: (refresh: () -> Unit) -> Unit): View {
        val context = requireContext()
        return TextView(context).apply {
            fun updateLabel() {
                text = label()
            }

            updateLabel()
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(52)
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(context.getColor(R.color.mt_text_primary))
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_chevron_right, 0)
            compoundDrawablePadding = dp(8)
            background = context.dialogRipple(R.color.mt_dialog_control, 14)
            isFocusable = true
            setOnClickListener { open(::updateLabel) }
        }
    }

    private fun updateCurrentContextTokens(messages: List<ChatMessage>? = null) {
        val sourceMessages = messages ?: viewModel.messages.value.orEmpty()
        currentContextTokens = ContextTokenCounter.estimateChatMessages(
            messages = sourceMessages,
            draftText = editorBinding.etInput.text?.toString().orEmpty(),
            selectedImageCount = selectedAttachments.count { it.isImage },
            systemPrompt = cachedChatSystemPrompt,
            mode = viewModel.chatMode
        )
        updateContextProgressIndicator()
    }

    private fun updateContextProgressIndicator() {
        val limit = ContextLimitStore.getTokenLimit(requireContext())
        val fraction = if (limit <= 0) 0f else currentContextTokens.toFloat() / limit.toFloat()
        editorBinding.ivContextLimit.setProgressFraction(fraction)
        editorBinding.ivContextLimit.contentDescription =
            "上下文控制，预计占用 ${formatNumber(currentContextTokens)} / ${formatNumber(limit)}，" +
                "本会话累计消耗 ${formatConsumedTokens()} token"
    }

    private fun createStatRow(first: View, second: View): LinearLayout {
        return LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(first, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(verticalDivider())
            addView(second, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    private fun createStatColumn(label: String, valueView: TextView): LinearLayout {
        return LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(TextView(requireContext()).apply {
                text = label
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(context.getColor(R.color.mt_text_secondary))
                gravity = Gravity.CENTER
            })
            addView(valueView, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
            })
        }
    }

    private fun createStatValue(textValue: String, color: Int): TextView {
        return TextView(requireContext()).apply {
            text = textValue
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(color)
            includeFontPadding = false
            gravity = Gravity.CENTER
        }
    }

    private fun divider(): View {
        return View(requireContext()).apply {
            background = ColorDrawable(context.getColor(R.color.mt_outline))
        }
    }

    private fun verticalDivider(): View {
        return View(requireContext()).apply {
            background = ColorDrawable(context.getColor(R.color.mt_outline))
            layoutParams = LinearLayout.LayoutParams(dp(1), dp(58)).apply {
                leftMargin = dp(4)
                rightMargin = dp(4)
            }
        }
    }

    private fun formatNumber(value: Int): String {
        return String.format(Locale.US, "%,d", value)
    }

    private fun formatNumber(value: Long): String {
        return String.format(Locale.US, "%,d", value)
    }

    private fun formatConsumedTokens(): String {
        val prefix = if (currentTokenUsageIncludesEstimate) "≈" else ""
        return prefix + formatNumber(currentConsumedTokens)
    }

    private fun formatPercent(current: Int, limit: Int): String {
        if (limit <= 0) return "0%"
        return String.format(Locale.US, "%.1f%%", current * 100f / limit)
    }

    private fun formatCompactToken(value: Int): String {
        return if (value >= 1_000_000) {
            "${value / 1_000_000}M"
        } else {
            "${value / 1_000}k"
        }
    }

    private fun queryDisplayName(uri: Uri, context: Context = requireContext()): String {
        return runCatching {
            context.contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
                    } else {
                        null
                    }
                }
        }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "已选择图片"
    }

    private fun setupChatComposer() {
        val editor = editorBinding.root
        composerState.showShell = AndroidLinuxWorkspace.isAvailable(requireContext())
        updateCompactChatInput()
        chatBinding.inputContainer.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        chatBinding.inputContainer.setContent {
            ChatComposer(
                state = composerState,
                nativeEditor = editor,
                onWorkspace = ::showWorkspaceDirectoryPicker,
                onShell = {
                    val directory = viewModel.selectedWorkspace.value?.takeIf(LinuxWorkspaceDisk::isPath)
                        ?: LinuxWorkspaceDisk.ROOT
                    startActivity(LinuxShellActivity.intentFor(requireContext(), directory))
                },
                onEdit = ::switchToActiveState,
                onMotionFinished = ::onComposerMotionFinished
            )
        }
    }

    private fun setChatComposerCompact(compact: Boolean) {
        if (composerState.compact == compact) return
        composerInMotion = true
        composerState.compact = compact
        if (compact) {
            openKeyboardAfterExpansion = false
            switchToIdleState()
        }
        val editor = editorBinding.root
        editor.descendantFocusability = if (compact) ViewGroup.FOCUS_BLOCK_DESCENDANTS else ViewGroup.FOCUS_BEFORE_DESCENDANTS
        editor.importantForAccessibility = if (compact) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
    }

    private fun updateCompactChatInput() {
        val input = editorBinding.etInput
        val draft = input.text.toString()
        composerState.hasDraft = draft.isNotBlank()
        composerState.inputPreview = draft.takeIf { it.isNotBlank() } ?: input.hint.toString()
    }

    private fun onComposerMotionFinished(compact: Boolean) {
        if (composerState.compact != compact) return
        composerInMotion = false
        if (!compact && openKeyboardAfterExpansion) {
            openKeyboardAfterExpansion = false
            val input = _editorBinding?.etInput ?: return
            input.post {
                if (_editorBinding?.etInput === input && !composerState.compact &&
                    input.hasWindowFocus() && currentPagerPage == PAGE_CHAT
                ) focusComposerInput()
            }
        }
    }

    private fun switchToActiveState() {
        if (composerState.compact) {
            openKeyboardAfterExpansion = true
            setChatComposerCompact(false)
        } else if (!openKeyboardAfterExpansion) {
            focusComposerInput()
        }
    }

    private fun focusComposerInput() {
        isInputActive = true
        val input = editorBinding.etInput
        if (!input.hasFocus()) input.requestFocus()
        showKeyboard()
    }

    /**
     * 切换到搜索态
     */
    private fun enterInputActiveState() {
        isInputActive = true
    }

    private fun switchToIdleState() {
        if (!isInputActive) return
        isInputActive = false
        hideKeyboard()

        editorBinding.etInput.clearFocus()
    }

    /**
     * 显示键盘
     */
    private fun showKeyboard() {
        editorBinding.etInput.let {
            val imm = ContextCompat.getSystemService(
                requireContext(),
                InputMethodManager::class.java
            )
            imm?.showSoftInput(it, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    /**
     * 隐藏键盘
     */
    private fun hideKeyboard() {
        editorBinding.etInput.let {
            val imm = ContextCompat.getSystemService(
                requireContext(),
                InputMethodManager::class.java
            )
            imm?.hideSoftInputFromWindow(it.windowToken, 0)
        }
    }

    private fun updateSendButtonState(taskRunning: Boolean) {
        isTaskRunning = taskRunning
        val iconRes = if (taskRunning) R.drawable.ic_composer_stop else R.drawable.ic_send_up
        val iconColor = if (taskRunning) R.color.mt_dialog_danger else R.color.input_action_blue

        editorBinding.ivSend.isEnabled = true
        editorBinding.ivSend.isClickable = true
        editorBinding.ivSend.setImageResource(iconRes)
        editorBinding.ivSend.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(requireContext(), iconColor))
        editorBinding.ivSend.contentDescription = if (taskRunning) "停止请求" else "发送"
        updateGreetingVisibility()
    }

    /**
     * 发送消息
     */
    private fun sendMessage() {
        if (isTaskRunning) {
            viewModel.stopStreaming()
            return
        }
        val text = editorBinding.etInput.text?.toString()?.trim() ?: ""
        val attachments = selectedAttachments.toList()
        if (viewModel.chatMode == ChatMode.CHAT_ONLY && attachments.any { !it.isImage }) {
            Toast.makeText(requireContext(), "纯聊天只支持图片，请移除其他文件或切换到 Agent 模式。", Toast.LENGTH_SHORT).show()
            return
        }
        
        // 检查是否有内容
        if (text.isEmpty() && attachments.isEmpty()) {
            Toast.makeText(requireContext(), "请输入消息内容", Toast.LENGTH_SHORT).show()
            return
        }
        updateSendButtonState(true)
        forceScrollToLatestMessage = true

        editorBinding.etInput.text?.clear()
        clearSelectedAttachments()
        hideKeyboard()

        viewModel.sendMessage(
            content = text,
            attachments = attachments,
            mode = viewModel.chatMode
        )
    }

    override fun onResume() {
        super.onResume()
        (activity as? MainActivity)?.dispatchHarnessNotificationIntent()
        viewModel.refreshActiveModel()
        refreshWorkspaceTree()
        refreshDesktopApps()
        applyWallpaper()
    }

    internal fun openHarnessSessionFromNotification(sessionId: Long) {
        viewModel.switchToSession(sessionId)
        if (::mainPager.isInitialized) {
            mainPager.setCurrentItem(PAGE_CHAT, false)
        }
    }

    override fun onDestroyView() {
        isChatScrollActive = false
        pendingMessagesWhileScrolling = null
        isInputActive = false
        composerInMotion = false
        openKeyboardAfterExpansion = false
        modelPickerDialog?.dismiss()
        modelPickerDialog = null
        chatModeMenu?.dismiss()
        chatModeMenu = null
        actionMenuDialog?.dismiss()
        actionMenuDialog = null
        codeEditorDialog?.dismiss()
        codeEditorDialog = null
        drawerMenu?.let { menu ->
            menu.etSessionSearch.removeTextChangedListener(drawerSearchWatcher)
            menu.btnHistoryMore.setOnClickListener(null)
            menu.btnNewConversation.setOnClickListener(null)
            menu.rvSessions.adapter = null
        }
        drawerSearchWatcher = null
        drawerMenu = null
        super.onDestroyView()
        cancelVoiceInput()
        CameraPhotoBridge.detach(this)
        activeAppWebView = null
        setKeepScreenOn(false)
        if (::mainPager.isInitialized) {
            pagerCallback?.let { mainPager.unregisterOnPageChangeCallback(it) }
            mainPager.adapter = null
        }
        pagerCallback = null
        _workspaceBinding = null
        _chatBinding = null
        _editorBinding = null
        _desktopBinding = null
        _binding = null
    }

    private fun setKeepScreenOn(keepScreenOn: Boolean) {
        val window = activity?.window ?: return
        if (keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun ensureHarnessNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(
                requireContext(),
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        if (notificationPermissionRequestInFlight) return
        notificationPermissionRequestInFlight = true
        requestNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private data class ChatViewportAnchor(
        val messageId: Long?,
        val position: Int,
        val topOffset: Int
    )

    private class StaticPagerAdapter(
        private val pages: List<View>
    ) : RecyclerView.Adapter<StaticPagerAdapter.PageViewHolder>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageViewHolder {
            val container = FrameLayout(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT,
                    RecyclerView.LayoutParams.MATCH_PARENT
                )
            }
            return PageViewHolder(container)
        }

        override fun onBindViewHolder(holder: PageViewHolder, position: Int) {
            val page = pages[position]
            (page.parent as? ViewGroup)?.removeView(page)
            holder.container.removeAllViews()
            holder.container.addView(
                page,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }

        override fun getItemCount(): Int = pages.size

        class PageViewHolder(val container: FrameLayout) : RecyclerView.ViewHolder(container)
    }
}
