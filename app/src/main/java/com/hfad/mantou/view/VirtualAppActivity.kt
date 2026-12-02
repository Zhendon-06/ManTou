package com.hfad.mantou.view

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.hfad.mantou.R
import com.hfad.mantou.databinding.VirtualappBinding
import com.hfad.mantou.tool.impl.CameraPhotoBridge
import com.hfad.mantou.tool.impl.CameraPhotoHost
import com.hfad.mantou.tool.impl.WebAppDeviceHost
import com.hfad.mantou.utils.AgentWorkspace
import com.hfad.mantou.utils.AppGenerator
import com.hfad.mantou.utils.MantouWebViewRuntime
import com.hfad.mantou.utils.WebProjectContentServer
import com.hfad.mantou.utils.project.WebAppProjectExporter
import com.hfad.mantou.utils.linux.AndroidLinuxWorkspace
import com.hfad.mantou.utils.linux.LinuxProjectProjection
import com.hfad.mantou.utils.linux.LinuxWorkspaceDisk
import com.hfad.mantou.utils.project.WebAppProjectFile
import com.hfad.mantou.utils.project.WebAppProjectFileRole
import com.hfad.mantou.utils.project.WebAppProjectManifest
import com.hfad.mantou.utils.project.WebAppProjectResolver
import com.hfad.mantou.utils.project.WebAppProjectSnapshot
import com.hfad.mantou.utils.project.WebAppProjectSnapshotKind
import com.hfad.mantou.utils.project.WebAppProjectWorkspace
import com.hfad.mantou.utils.project.WebProjectPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

open class VirtualAppActivity : AppCompatActivity(), CameraPhotoBridge.Host {

    protected open val acceptsWorkspacePaths = true

    private lateinit var binding: VirtualappBinding
    private lateinit var webView: WebView
    private lateinit var cameraPhotoHost: CameraPhotoHost
    private lateinit var webAppDeviceHost: WebAppDeviceHost
    private var currentHtmlPath: String? = null
    private var currentSnapshot: WebAppProjectSnapshot? = null
    private var linuxPreview: File? = null

    private val takePictureLauncher = registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        cameraPhotoHost.onCameraPhotoResult(success)
    }

    private val requestCameraPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraPhotoHost.onCameraPermissionResult(granted)
    }

    companion object {
        const val EXTRA_HTML_PATH = "html_path"
        private const val SHARED_PROJECTS_CACHE_DIR = "shared_web_apps"
        private const val MAX_ARCHIVE_NAME_CHARS = 80
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        webAppDeviceHost = WebAppDeviceHost(this, this, this)

        binding = VirtualappBinding.inflate(layoutInflater)
        setContentView(binding.root)
        CameraPhotoBridge.attach(this)
        cameraPhotoHost = CameraPhotoHost(
            activity = this,
            takePictureLauncher = takePictureLauncher,
            requestPermissionLauncher = requestCameraPermissionLauncher,
            webViewProvider = { if (::webView.isInitialized) webView else null }
        )
        webView = WebView(this).also { view ->
            binding.webViewHost.addView(
                view,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }

        val decorView = window.decorView
        val flags = (View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
        decorView.systemUiVisibility = flags

        val htmlPath = if (acceptsWorkspacePaths) intent.getStringExtra(EXTRA_HTML_PATH) else null

        webView.apply {
            webChromeClient = WebChromeClient()
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = true
                allowContentAccess = true
                cacheMode = WebSettings.LOAD_DEFAULT
                useWideViewPort = true
                loadWithOverviewMode = true
            }
        }

        if (htmlPath == null && AndroidLinuxWorkspace.isAvailable(this)) {
            lifecycleScope.launch {
                try {
                    val uri = sharedHtmlUri(intent) ?: error("没有可打开的网页应用")
                    openLinuxApp(importSharedHtmlToLinux(uri))
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Toast.makeText(this@VirtualAppActivity, error.message ?: "无法导入网页应用", Toast.LENGTH_SHORT).show()
                }
            }
        } else if (htmlPath != null && LinuxWorkspaceDisk.isPath(htmlPath)) {
            lifecycleScope.launch { openLinuxApp(htmlPath) }
        } else {
            val path = htmlPath ?: sharedHtmlUri(intent)?.let(::copySharedHtmlToLocal)
            if (path.isNullOrEmpty()) {
                Toast.makeText(this, "没有可打开的网页应用", Toast.LENGTH_SHORT).show()
            } else {
                loadWebApp(path)
            }
        }

        binding.btnSmallscreen.setOnClickListener {
            finish()
        }

        binding.btnShare.setOnClickListener {
            shareCurrentWebApp()
        }
    }

    override fun requestCameraPhoto(callbackName: String?) {
        cameraPhotoHost.requestCameraPhoto(callbackName)
    }

    private suspend fun openLinuxApp(path: String) {
        var preview: File? = null
        try {
            preview = LinuxProjectProjection.createPreview(this)
            val entry = LinuxProjectProjection.openPreview(this, path, preview)
            if (loadWebApp(entry.absolutePath)) linuxPreview = preview
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Toast.makeText(this, error.message ?: "无法打开 Linux 项目", Toast.LENGTH_SHORT).show()
        } finally {
            if (preview != null && preview != linuxPreview) withContext(NonCancellable + Dispatchers.IO) {
                preview.deleteRecursively()
            }
        }
    }

    private fun loadWebApp(path: String): Boolean {
        val snapshot = runCatching {
            WebAppProjectResolver.resolve(File(path))
        }.getOrElse { error ->
            Toast.makeText(this, "打开准备失败: ${error.message}", Toast.LENGTH_SHORT).show()
            return false
        }
        return if (snapshot.kind == WebAppProjectSnapshotKind.LEGACY) {
            loadLegacyWebApp(snapshot)
        } else {
            loadManagedWebApp(snapshot)
        }
    }

    private fun loadLegacyWebApp(snapshot: WebAppProjectSnapshot): Boolean {
        val entryFile = ensureStoredWebAppIdentity(snapshot.entryFile, "打开准备失败")
            ?: return false
        currentHtmlPath = entryFile.absolutePath
        currentSnapshot = snapshot
        webView.apply {
            settings.allowFileAccess = true
            settings.allowContentAccess = true
            loadUrl(MantouWebViewRuntime.install(this, snapshot, null, webAppDeviceHost))
        }
        return true
    }

    private fun loadManagedWebApp(snapshot: WebAppProjectSnapshot): Boolean {
        val contentServer = runCatching {
            WebProjectContentServer.create(
                projectRoot = snapshot.contentRoot,
                entryFile = snapshot.entryFile,
                projectId = snapshot.manifest.projectId,
                strictScripts = snapshot.manifest.strictScripts,
                revision = snapshot.version?.let { version ->
                    val prefix = if (snapshot.kind == WebAppProjectSnapshotKind.DRAFT) "d" else "r"
                    "$prefix-$version"
                }
            )
        }.getOrElse { error ->
            Toast.makeText(this, "项目预览准备失败: ${error.message}", Toast.LENGTH_SHORT).show()
            return false
        }
        currentHtmlPath = snapshot.entryFile.absolutePath
        currentSnapshot = snapshot
        webView.apply {
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            loadUrl(MantouWebViewRuntime.install(this, snapshot, contentServer, webAppDeviceHost))
        }
        return true
    }

    private fun sharedHtmlUri(intent: Intent): Uri? =
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
            }
            else -> null
        }?.takeIf { it.scheme == "content" }

    private suspend fun importSharedHtmlToLinux(uri: Uri): String = withContext(Dispatchers.IO) {
        val name = queryDisplayName(uri) ?: uri.lastPathSegment?.substringAfterLast('/')
        require(isProbablyHtml(uri, name)) { "仅支持打开 HTML 网页应用" }
        val bytes = contentResolver.openInputStream(uri)?.use(LinuxWorkspaceDisk::readBounded)
            ?: error("无法读取网页应用")
        val hash = WebProjectPaths.sha256(bytes)
        val nameStem = sanitizeHtmlFileName(name).substringBeforeLast('.').take(48)
        val path = LinuxWorkspaceDisk.resolve(LinuxWorkspaceDisk.ROOT, "${AgentWorkspace.WEB_DIR}/$nameStem-${hash.take(12)}")
        if (path in LinuxProjectProjection.projectPaths(this@VirtualAppActivity)) return@withContext path

        val scratch = LinuxProjectProjection.createPreview(this@VirtualAppActivity)
        try {
            val workspace = WebAppProjectWorkspace()
            val manifest = WebAppProjectManifest(
                projectId = "html-$hash",
                displayName = nameStem,
                files = listOf(WebAppProjectFile("index.html", WebAppProjectFileRole.ENTRY))
            )
            val draft = workspace.create(scratch, manifest)
            draft.entryFile.writeText(AppGenerator.ensureWebAppIdentity(bytes.toString(Charsets.UTF_8)))
            workspace.publishDraft(scratch, checkNotNull(draft.version))
            LinuxProjectProjection.install(this@VirtualAppActivity, path, scratch)
            path
        } finally {
            scratch.deleteRecursively()
        }
    }

    private fun copySharedHtmlToLocal(uri: Uri): String? {
        AgentWorkspace.ensureWorkspace(this)
        val appDir = File(filesDir, AgentWorkspace.WEB_DIR).apply {
            if (!exists()) mkdirs()
        }
        val displayName = queryDisplayName(uri)
            ?: uri.lastPathSegment?.substringAfterLast('/')
        if (!isProbablyHtml(uri, displayName)) {
            Toast.makeText(this, "仅支持打开 HTML 网页应用", Toast.LENGTH_SHORT).show()
            return null
        }
        val fileName = sanitizeHtmlFileName(displayName)

        return runCatching {
            val htmlBytes = contentResolver.openInputStream(uri)?.use { input ->
                input.readBytes()
            } ?: error("无法读取文件")
            val htmlText = String(htmlBytes, Charsets.UTF_8)

            findExistingHtmlFile(appDir, fileName, htmlText, htmlBytes)?.let { existingFile ->
                Toast.makeText(this, "已存在相同网页应用，直接打开", Toast.LENGTH_SHORT).show()
                return@runCatching existingFile.absolutePath
            }

            val target = nextAvailableFile(appDir, fileName)
            target.parentFile?.mkdirs()
            target.writeText(AppGenerator.ensureWebAppIdentity(htmlText))
            AppGenerator.ensureWebAppDataFile(target)
            target.absolutePath
        }.getOrElse {
            Toast.makeText(this, "导入失败: ${it.message}", Toast.LENGTH_SHORT).show()
            null
        }
    }

    private fun shareCurrentWebApp() {
        val snapshot = currentSnapshot
        if (snapshot != null && snapshot.kind != WebAppProjectSnapshotKind.LEGACY) {
            shareManagedWebApp(snapshot)
            return
        }

        val htmlPath = currentHtmlPath
        if (htmlPath.isNullOrEmpty()) {
            Toast.makeText(this, "没有可分享的网页应用", Toast.LENGTH_SHORT).show()
            return
        }

        val htmlFile = File(htmlPath)
        if (!htmlFile.exists()) {
            Toast.makeText(this, "文件不存在，无法分享", Toast.LENGTH_SHORT).show()
            return
        }

        val shareFile = ensureStoredWebAppIdentity(htmlFile, "分享准备失败") ?: return
        launchFileShare(shareFile, "text/html", "分享网页应用")
    }

    private fun shareManagedWebApp(snapshot: WebAppProjectSnapshot) {
        binding.btnShare.isEnabled = false
        lifecycleScope.launch {
            val archiveResult = withContext(Dispatchers.IO) {
                runCatching {
                    WebAppProjectExporter.exportZip(
                        snapshot = snapshot,
                        destination = managedArchiveFile(snapshot)
                    )
                }
            }
            binding.btnShare.isEnabled = true
            archiveResult.onSuccess { archive ->
                launchFileShare(archive, "application/zip", "分享网页应用项目")
            }.onFailure { error ->
                Toast.makeText(
                    this@VirtualAppActivity,
                    "项目打包失败: ${error.message}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun managedArchiveFile(snapshot: WebAppProjectSnapshot): File {
        val safeName = snapshot.manifest.displayName
            .replace(Regex("[\\\\/:*?\"<>|]+"), "_")
            .trim('_', '-', '.', ' ')
            .ifBlank { "mantou-webapp" }
            .take(MAX_ARCHIVE_NAME_CHARS)
        val kind = snapshot.kind.name.lowercase(Locale.US)
        val version = snapshot.version?.let { "-v${it.toString().padStart(6, '0')}" }.orEmpty()
        return File(File(cacheDir, SHARED_PROJECTS_CACHE_DIR), "$safeName-$kind$version.zip")
    }

    private fun launchFileShare(file: File, mimeType: String, chooserTitle: String) {
        val uri = FileProvider.getUriForFile(
            this,
            "$packageName.fileprovider",
            file
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(shareIntent, chooserTitle))
    }

    private fun ensureStoredWebAppIdentity(file: File, failurePrefix: String): File? {
        return runCatching {
            val htmlContent = file.readText()
            val identifiedContent = AppGenerator.ensureWebAppIdentity(htmlContent)
            if (identifiedContent != htmlContent) {
                file.writeText(identifiedContent)
            }
            AppGenerator.ensureWebAppDataFile(file)
            file
        }.getOrElse {
            Toast.makeText(this, "$failurePrefix: ${it.message}", Toast.LENGTH_SHORT).show()
            null
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
                    } else {
                        null
                    }
                }
        }.getOrNull()
    }

    private fun isProbablyHtml(uri: Uri, displayName: String?): Boolean {
        if (displayName?.endsWith(".html", true) == true || displayName?.endsWith(".htm", true) == true) {
            return true
        }
        val mimeType = contentResolver.getType(uri)
        return mimeType?.contains("html", ignoreCase = true) == true
    }

    private fun sanitizeHtmlFileName(displayName: String?): String {
        val fallback = "shared_webapp_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())}.html"
        val baseName = displayName
            ?.takeIf { it.isNotBlank() }
            ?: fallback
        val sanitized = baseName
            .replace(Regex("[\\\\/:*?\"<>|]+"), "_")
            .trim('_', '-', '.', ' ')
            .ifBlank { fallback }

        return if (sanitized.endsWith(".html", true) || sanitized.endsWith(".htm", true)) {
            sanitized
        } else {
            "$sanitized.html"
        }
    }

    private fun nextAvailableFile(dir: File, fileName: String): File {
        val stem = fileName.substringBeforeLast('.', fileName)
        val extension = fileName.substringAfterLast('.', "html")
        var projectDir = File(dir, stem)
        var index = 2
        while (projectDir.exists()) {
            projectDir = File(dir, "${stem}_$index")
            index++
        }
        return File(projectDir, "$stem.$extension")
    }

    private fun findExistingHtmlFile(
        dir: File,
        fileName: String,
        htmlText: String,
        htmlBytes: ByteArray
    ): File? {
        val htmlFiles = listHtmlFiles(dir)

        AppGenerator.extractWebAppIdentity(htmlText)?.let { incomingId ->
            htmlFiles.firstOrNull { file ->
                runCatching {
                    AppGenerator.extractWebAppIdentity(file.readText()) == incomingId
                }.getOrDefault(false)
            }?.let { return it }
        }

        val incomingHash = sha256(htmlBytes)
        htmlFiles
            .filter { file -> file.length() == htmlBytes.size.toLong() }
            .firstOrNull { file ->
                runCatching {
                    sha256(file.readBytes()).contentEquals(incomingHash)
                }.getOrDefault(false)
            }?.let { return it }

        val normalizedIncomingHash = sha256(normalizeHtmlForCompare(htmlText).toByteArray(Charsets.UTF_8))
        htmlFiles.firstOrNull { file ->
            runCatching {
                val normalizedFileHash = sha256(normalizeHtmlForCompare(file.readText()).toByteArray(Charsets.UTF_8))
                normalizedFileHash.contentEquals(normalizedIncomingHash)
            }.getOrDefault(false)
        }?.let { return it }

        return File(dir, fileName).takeIf { file ->
            isHtmlFile(file)
        }
    }

    private fun listHtmlFiles(dir: File): List<File> {
        return dir.walkTopDown()
            .filter(::isHtmlFile)
            .toList()
    }

    private fun isHtmlFile(file: File): Boolean {
        return file.isFile &&
                (file.extension.equals("html", true) || file.extension.equals("htm", true))
    }

    private fun normalizeHtmlForCompare(htmlContent: String): String {
        return htmlContent
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .trim()
    }

    private fun sha256(bytes: ByteArray): ByteArray {
        return MessageDigest.getInstance("SHA-256").digest(bytes)
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(R.anim.webapp_hold, R.anim.webapp_scale_down)
    }

    override fun onDestroy() {
        CameraPhotoBridge.detach(this)
        webView.apply {
            MantouWebViewRuntime.release(this)
            stopLoading()
            settings.javaScriptEnabled = false
            loadUrl("about:blank")
            destroy()
        }
        linuxPreview?.deleteRecursively()
        super.onDestroy()
    }

}

class SharedHtmlActivity : VirtualAppActivity() {
    override val acceptsWorkspacePaths = false
}
