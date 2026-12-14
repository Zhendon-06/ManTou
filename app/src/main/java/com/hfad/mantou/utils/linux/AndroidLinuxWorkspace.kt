package com.hfad.mantou.utils.linux

import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.util.Base64
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebMessage
import android.webkit.WebMessagePort
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.hfad.mantou.utils.AgentWorkspace
import com.hfad.mantou.utils.ChatWorkspaceAttachments
import com.hfad.mantou.utils.project.WebProjectPaths
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.SecureRandom

internal data class LinuxWorkspaceResult(
    val exitCode: Int,
    val log: String,
    val output: ByteArray?,
    val commandExitCode: Int? = null,
    val directory: String? = null
)

internal object AndroidLinuxWorkspace {
    private val guestLock = Mutex()
    private val origin = Uri.parse("https://mantou-linux.invalid")
    private val assetTypes = mapOf(
        "/index.html" to "text/html",
        "/machine.js" to "application/javascript",
        "/workspace-disk.mjs" to "application/javascript",
        "/bin/libv86.js" to "application/javascript",
        "/bin/v86.wasm" to "application/wasm",
        "/bin/v86-fallback.wasm" to "application/wasm",
        "/bin/seabios.bin" to "application/octet-stream",
        "/bin/vgabios.bin" to "application/octet-stream",
        "/bin/state.bin" to "application/octet-stream"
    )
    private const val JOB_PATH = "/job.json"
    private const val TASK_TIMEOUT_MS = 90_000L
    private const val MAX_REPLY_CHARS = 48 * 1024 * 1024
    private const val MAX_CHANGED_PAGES = 16_384
    private val gson = Gson().newBuilder().serializeNulls().create()
    // The workspace WebView belongs to the application process and is owned by the main thread.
    private var diskGuest: Guest? = null

    fun isAvailable(context: Context): Boolean = runCatching {
        assetTypes.keys.all { path -> context.assets.open("linux-runtime$path").use { true } }
    }.getOrDefault(false)

    suspend fun start(context: Context, store: LinuxWorkspaceDisk.DiskStore) {
        guestLock.withLock {
            withContext(Dispatchers.Main.immediate) { workspaceGuest(context, store) }
        }
    }

    suspend fun run(context: Context, root: File, job: LinuxWorkspaceJob): LinuxWorkspaceResult {
        require(isAvailable(context)) { "此版本未安装 Linux 工作区运行环境" }
        return guestLock.withLock {
            val request = withContext(Dispatchers.IO) { encodeJob(root, job) }
            withGuest(context) { guest ->
                val raw = executeTask(guest, Request(request))
                    ?: return@withGuest LinuxWorkspaceResult(124, "Linux 启动或任务执行超时", null)
                parseResult(raw, LINUX_OUTPUT_BYTES)
            }
        }
    }

    suspend fun runDisk(
        context: Context,
        store: LinuxWorkspaceDisk.DiskStore,
        arguments: Map<String, Any>
    ): LinuxWorkspaceResult = guestLock.withLock {
        require(isAvailable(context)) { "此版本未安装 Linux 工作区运行环境" }
        if (withContext(Dispatchers.IO) { store.catalog() == null }) {
            performDiskAction(context, store, mapOf("action" to "format"), fresh = true).requireSuccess()
        }
        performDiskAction(context, store, arguments)
    }

    suspend fun initializeDefaults(context: Context, store: LinuxWorkspaceDisk.DiskStore, version: Int) =
        guestLock.withLock {
            val (previousVersion, fresh) = withContext(Dispatchers.IO) {
                store.defaultsVersion() to (store.catalog() == null)
            }
            if (previousVersion >= version) return@withLock
            val seedAll = fresh || previousVersion == 0
            val arguments = mapOf(
                "action" to if (fresh) "format" else "seed",
                "directories" to if (seedAll) AgentWorkspace.defaultDirectories else ChatWorkspaceAttachments.directories,
                "files" to if (seedAll) AgentWorkspace.defaultFiles() else emptyMap<String, String>()
            )
            performDiskAction(context, store, arguments, fresh, defaultsVersion = version).requireSuccess()
        }

    private suspend fun performDiskAction(
        context: Context,
        store: LinuxWorkspaceDisk.DiskStore,
        arguments: Map<String, Any>,
        fresh: Boolean = false,
        defaultsVersion: Int? = null
    ): LinuxWorkspaceResult {
        val documents = mapOf(
            "tracked_documents" to AgentWorkspace.Document.entries.map { it.path },
            "document_limit" to LinuxWorkspaceDisk.AGENT_DOCUMENT_MAX_BYTES
        )
        val payload = gson.toJson(arguments + documents + runtimeMetadata()).toByteArray(Charsets.UTF_8)
        val pages = linkedMapOf<Int, ByteArray>()
        // Scripts get a clean guest so their processes and temporary files stay task-local.
        val action = arguments["action"]
        val reusable = action !in setOf("run", "run_project", "shell")
        return withGuest(context, store, reusable = reusable) { guest ->
            val raw = executeTask(guest, Request(payload, pages, fresh))
                ?: return@withGuest LinuxWorkspaceResult(124, "Linux 工作区操作超时", null)
            val result = parseResult(raw, LinuxWorkspaceDisk.MAX_PROJECT_BYTES)
            if (result.exitCode == 0 && (pages.isNotEmpty() || defaultsVersion != null || fresh)) {
                val response = JsonParser.parseString(raw).asJsonObject
                val entries = checkNotNull(response.getAsJsonArray("entries")) { "Linux 磁盘目录未返回" }
                check(!fresh || pages.isNotEmpty()) { "Linux 磁盘初始化失败" }
                withContext(Dispatchers.IO) {
                    store.commit(pages, entries, response.getAsJsonObject("documents"), defaultsVersion)
                }
            }
            result
        }
    }

    private suspend fun withGuest(
        context: Context,
        disk: LinuxWorkspaceDisk.DiskStore? = null,
        reusable: Boolean = false,
        operation: suspend (Guest) -> LinuxWorkspaceResult
    ): LinuxWorkspaceResult {
        var guest: Guest? = null
        var keep = false
        try {
            val active = withContext(Dispatchers.Main.immediate) {
                val selected = if (reusable) {
                    workspaceGuest(context, checkNotNull(disk))
                } else {
                    Guest(context.applicationContext, disk)
                }
                guest = selected
                selected
            }
            return operation(active).also { keep = reusable && it.exitCode == 0 }
        } finally {
            guest?.let { active ->
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    if (!keep) releaseGuest(active)
                }
            }
        }
    }

    private fun workspaceGuest(context: Context, store: LinuxWorkspaceDisk.DiskStore): Guest {
        val current = diskGuest
        if (current?.disk === store) return current
        current?.let(::releaseGuest)
        return Guest(context.applicationContext, store).also { diskGuest = it }
    }

    private fun releaseGuest(guest: Guest) {
        if (diskGuest === guest) diskGuest = null
        guest.destroy()
    }

    private suspend fun executeTask(guest: Guest, request: Request): String? =
        withTimeoutOrNull(TASK_TIMEOUT_MS) {
            withContext(Dispatchers.Main.immediate) { guest.execute(request) }
        }

    private suspend fun parseResult(raw: String, maxOutput: Int): LinuxWorkspaceResult {
        return withContext(Dispatchers.Default) {
            val response = JsonParser.parseString(raw).asJsonObject
            val exitCode = response["exitCode"].asInt
            val isShell = response.has("commandExitCode")
            val log = response["log"].asString.take(if (isShell) 8208 else 8192).ifBlank {
                if (exitCode == 124) "脚本执行超时" else ""
            }
            val output = response["output"].takeUnless { it.isJsonNull }?.asString?.let {
                Base64.decode(it, Base64.NO_WRAP).also { bytes ->
                    require(bytes.size <= maxOutput) { "Linux 输出文件超出大小限制" }
                }
            }
            LinuxWorkspaceResult(
                exitCode, log, output,
                commandExitCode = response["commandExitCode"]?.takeUnless { it.isJsonNull }?.asInt,
                directory = response["directory"]?.asString
            )
        }
    }

    private fun encodeJob(root: File, job: LinuxWorkspaceJob): ByteArray {
        var remaining = LINUX_OUTPUT_BYTES
        val inputs = job.inputs.map { path ->
            val file = WebProjectPaths.resolve(root, path).toPath()
            require(Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) { "找不到输入文件：$path" }
            require(Files.size(file) <= remaining) { "Linux 单次执行的输入总计不能超过 8 MiB" }
            val data = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS).use {
                val buffer = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                while (true) {
                    val count = it.read(chunk)
                    if (count < 0) break
                    remaining -= count
                    require(remaining >= 0) { "Linux 单次执行的输入总计不能超过 8 MiB" }
                    buffer.write(chunk, 0, count)
                }
                buffer.toByteArray()
            }
            mapOf("path" to path, "data" to Base64.encodeToString(data, Base64.NO_WRAP))
        }
        return gson.toJson(
            mapOf(
                "language" to job.language, "script" to job.script, "inputs" to inputs,
                "output" to job.output
            ) + runtimeMetadata()
        ).toByteArray(Charsets.UTF_8)
    }

    private fun runtimeMetadata() = mapOf(
        "now" to System.currentTimeMillis() / 1000,
        "entropy" to Base64.encodeToString(ByteArray(32).also(SecureRandom()::nextBytes), Base64.NO_WRAP)
    )

    private class Request(
        val payload: ByteArray,
        private val changedPages: MutableMap<Int, ByteArray>? = null,
        val fresh: Boolean = false
    ) {
        val result = CompletableDeferred<String>()
        private val received = StringBuilder()

        fun receive(data: String) {
            if (result.isCompleted) return
            val pages = changedPages
            when {
                data == "done" -> result.complete(received.toString())
                data.startsWith("!") -> result.completeExceptionally(
                    IllegalStateException(data.drop(1).take(400))
                )
                data.startsWith("+") && received.length + data.length <= MAX_REPLY_CHARS ->
                    received.append(data, 1, data.length)
                data.startsWith("@") && pages != null -> {
                    runCatching {
                        val delimiter = data.indexOf(':')
                        val page = data.substring(1, delimiter).toInt()
                        val bytes = Base64.decode(data.substring(delimiter + 1), Base64.NO_WRAP)
                        require(page in 0 until LinuxWorkspaceDisk.PAGE_COUNT &&
                            bytes.size == LinuxWorkspaceDisk.PAGE_SIZE && pages.size < MAX_CHANGED_PAGES)
                        pages[page] = bytes
                    }.onFailure { result.completeExceptionally(it) }
                }
                else -> result.completeExceptionally(IllegalStateException("Linux 返回数据无效"))
            }
        }
    }

    @Suppress("SetJavaScriptEnabled")
    private class Guest(context: Context, val disk: LinuxWorkspaceDisk.DiskStore?) {
        private val entry = "$origin/index.html"
        private val browser = WebView(context)
        private val transport = CompletableDeferred<WebMessagePort>()
        private var port: WebMessagePort? = null
        private var destroyed = false
        @Volatile private var pending: Request? = null

        init {
            browser.settings.apply {
                javaScriptEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                domStorageEnabled = false
                blockNetworkLoads = true
            }
            browser.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                    val url = request.url
                    if (request.method == "GET" && url.scheme == origin.scheme &&
                        url.encodedAuthority == origin.encodedAuthority && url.query == null
                    ) {
                        val path = url.encodedPath
                        val task = pending
                        if (task != null && path == JOB_PATH && !request.isForMainFrame) {
                            return WebResourceResponse(
                                "application/json", "UTF-8", 200, "OK",
                                mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(task.payload)
                            )
                        }
                        if (disk != null && path?.startsWith("/disk/") == true &&
                            !request.isForMainFrame
                        ) {
                            val page = path.removePrefix("/disk/").toIntOrNull()
                            if (page != null && page in 0 until LinuxWorkspaceDisk.PAGE_COUNT) {
                                val bytes = if (task?.fresh == true) ByteArray(LinuxWorkspaceDisk.PAGE_SIZE) else disk.page(page)
                                return WebResourceResponse(
                                    "application/octet-stream", null, 200, "OK",
                                    mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(bytes)
                                )
                            }
                        }
                        assetTypes[path]?.let { type ->
                            return WebResourceResponse(type, null, context.assets.open("linux-runtime$path"))
                        }
                    }
                    return WebResourceResponse(
                        "text/plain", "UTF-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(byteArrayOf())
                    )
                }

                override fun onPageFinished(view: WebView, url: String) {
                    if (url != entry || port != null || destroyed) return
                    val ports = view.createWebMessageChannel()
                    port = ports[0]
                    ports[0].setWebMessageCallback(object : WebMessagePort.WebMessageCallback() {
                        override fun onMessage(port: WebMessagePort, message: WebMessage) {
                            val data = message.data.orEmpty()
                            when {
                                data == "ready" -> transport.complete(port)
                                data.startsWith("!") && !transport.isCompleted -> {
                                    transport.completeExceptionally(IllegalStateException(data.drop(1).take(400)))
                                    releaseGuest(this@Guest)
                                }
                                else -> pending?.receive(data)
                            }
                        }
                    })
                    val debug = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
                    val mode = when {
                        disk != null -> "disk"
                        debug -> "run-debug"
                        else -> "run"
                    }
                    view.postWebMessage(WebMessage(mode, arrayOf(ports[1])), origin)
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    releaseGuest(this@Guest)
                    return true
                }
            }
            browser.loadUrl(entry)
        }

        suspend fun execute(task: Request): String {
            check(!destroyed && pending == null)
            pending = task
            try {
                transport.await().postMessage(WebMessage("run"))
                return task.result.await()
            } finally {
                pending = null
            }
        }

        fun destroy() {
            if (destroyed) return
            destroyed = true
            val failure = IllegalStateException("Linux 运行进程退出")
            transport.completeExceptionally(failure)
            pending?.result?.completeExceptionally(failure)
            runCatching { port?.close() }
            browser.destroy()
        }
    }
}
