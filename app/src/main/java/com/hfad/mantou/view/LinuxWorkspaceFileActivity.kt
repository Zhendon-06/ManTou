package com.hfad.mantou.view

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.MenuItem
import android.view.View
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnPreDraw
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target
import com.hfad.mantou.R
import com.hfad.mantou.adapter.WorkspaceFileOpenMode
import com.hfad.mantou.adapter.WorkspaceFileOpenPolicy
import com.hfad.mantou.databinding.ActivityLinuxWorkspaceFileBinding
import com.hfad.mantou.utils.linux.LinuxWorkspaceDisk
import com.hfad.mantou.utils.project.WebProjectPaths
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.util.Locale

class LinuxWorkspaceFileActivity : AppCompatActivity() {
    private lateinit var binding: ActivityLinuxWorkspaceFileBinding
    private lateinit var path: String
    private lateinit var mode: WorkspaceFileOpenMode
    private lateinit var saveAction: MenuItem
    private lateinit var exportAction: MenuItem
    private var savedHash: String? = null
    private var pdfBytes: ByteArray? = null
    private var pdfPage = 0
    private lateinit var previousPage: MenuItem
    private lateinit var nextPage: MenuItem

    private val exportPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val destination = result.data?.data
        if (result.resultCode != RESULT_OK || destination == null) return@registerForActivityResult
        exportAction.isEnabled = false
        lifecycleScope.launch {
            try {
                val data = LinuxWorkspaceDisk.read(applicationContext, path)
                withContext(Dispatchers.IO) {
                    checkNotNull(contentResolver.openOutputStream(destination, "w")).use { it.write(data) }
                }
                Toast.makeText(this@LinuxWorkspaceFileActivity, R.string.linux_file_exported, Toast.LENGTH_SHORT).show()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                showErrorToast(R.string.linux_file_export_error, error)
            } finally {
                exportAction.isEnabled = true
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityLinuxWorkspaceFileBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val padding = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            view.setPadding(padding.left, padding.top, padding.right, padding.bottom)
            insets
        }
        binding.toolbar.setNavigationOnClickListener { finish() }

        val requested = intent.getStringExtra(EXTRA_PATH)
        if (requested == null || !requested.startsWith("${LinuxWorkspaceDisk.ROOT}/")) {
            showStatus(R.string.linux_file_invalid)
            return
        }
        path = requested
        val name = path.substringAfterLast('/')
        mode = WorkspaceFileOpenPolicy.modeForWorkspacePath(path, name)
        binding.toolbar.title = name
        binding.fileImage.contentDescription = name
        saveAction = binding.toolbar.menu.add(R.string.linux_file_save).apply {
            setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
            isVisible = false
            setOnMenuItemClickListener { saveText(); true }
        }
        exportAction = binding.toolbar.menu.add(R.string.linux_file_export).apply {
            setIcon(R.drawable.ic_download)
            iconTintList = ContextCompat.getColorStateList(this@LinuxWorkspaceFileActivity, R.color.mt_text_primary)
            setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
            setOnMenuItemClickListener { exportPicker.launch(workspaceFileExportIntent(name)); true }
        }
        if (mode == WorkspaceFileOpenMode.PDF) {
            previousPage = addPageAction(R.string.linux_file_previous_page, -1)
            nextPage = addPageAction(R.string.linux_file_next_page, 1)
        }
        binding.fileEditor.doAfterTextChanged { saveAction.isEnabled = savedHash != null }
        binding.fileRetry.setOnClickListener { loadFile() }
        if (mode == WorkspaceFileOpenMode.UNSUPPORTED) {
            showStatus(R.string.linux_file_not_previewable)
        } else {
            exportAction.isEnabled = false
            // Paint the destination and its progress indicator before starting the guest WebView.
            binding.root.doOnPreDraw { binding.root.post { if (!isFinishing && !isDestroyed) loadFile() } }
        }
    }

    private fun loadFile() {
        exportAction.isEnabled = false
        showStatus(R.string.linux_file_opening, loading = true)
        lifecycleScope.launch {
            try {
                val bytes = LinuxWorkspaceDisk.read(applicationContext, path)
                if (mode == WorkspaceFileOpenMode.PDF) {
                    pdfBytes = bytes
                    showPdfPage(0)
                } else if (mode == WorkspaceFileOpenMode.IMAGE) {
                    loadImage(bytes)
                } else {
                    val (text, hash) = withContext(Dispatchers.Default) {
                        val text = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
                        text to WebProjectPaths.sha256(bytes)
                    }
                    binding.fileEditor.setText(text)
                    savedHash = hash
                    saveAction.isEnabled = false
                    saveAction.isVisible = true
                    binding.fileEditor.isVisible = true
                    showContent()
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: CharacterCodingException) {
                exportAction.isEnabled = true
                showStatus(R.string.linux_file_not_text)
            } catch (_: Exception) {
                showReadFailure(R.string.linux_file_read_error)
            }
        }
    }

    private fun addPageAction(title: Int, step: Int): MenuItem = binding.toolbar.menu.add(title).apply {
        isVisible = false
        setOnMenuItemClickListener {
            lifecycleScope.launch { showPdfPage(pdfPage + step) }
            true
        }
    }

    private suspend fun showPdfPage(index: Int) {
        val bytes = pdfBytes ?: return
        previousPage.isEnabled = false
        nextPage.isEnabled = false
        try {
            val (bitmap, pageCount) = withContext(Dispatchers.IO) {
                val temporary = File.createTempFile("workspace-preview-", ".pdf", cacheDir)
                try {
                    temporary.writeBytes(bytes)
                    val descriptor = ParcelFileDescriptor.open(temporary, ParcelFileDescriptor.MODE_READ_ONLY)
                    val renderer = try {
                        PdfRenderer(descriptor)
                    } catch (error: Exception) {
                        descriptor.close()
                        throw error
                    }
                    renderer.use { pdf ->
                        pdf.openPage(index).use { page ->
                            val scale = 1400f / maxOf(page.width, page.height)
                            val image = Bitmap.createBitmap(
                                (page.width * scale).toInt().coerceAtLeast(1),
                                (page.height * scale).toInt().coerceAtLeast(1),
                                Bitmap.Config.ARGB_8888
                            )
                            image.eraseColor(Color.WHITE)
                            page.render(image, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            image to pdf.pageCount
                        }
                    }
                } finally {
                    temporary.delete()
                }
            }
            pdfPage = index
            previousPage.isVisible = pageCount > 1
            nextPage.isVisible = pageCount > 1
            previousPage.isEnabled = index > 0
            nextPage.isEnabled = index < pageCount - 1
            binding.fileImage.contentDescription = getString(R.string.linux_file_pdf_page, index + 1, pageCount)
            binding.fileImage.setImageBitmap(bitmap)
            binding.fileImage.isVisible = true
            showContent()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            showReadFailure(R.string.linux_file_pdf_error)
        }
    }

    private fun loadImage(bytes: ByteArray) {
        binding.fileImage.visibility = View.INVISIBLE
        Glide.with(this)
            .load(bytes)
            .diskCacheStrategy(DiskCacheStrategy.NONE)
            .fitCenter()
            .listener(object : RequestListener<Drawable> {
                override fun onLoadFailed(
                    e: GlideException?,
                    model: Any?,
                    target: Target<Drawable>,
                    isFirstResource: Boolean
                ): Boolean {
                    binding.fileImage.isVisible = false
                    showReadFailure(R.string.linux_file_image_error)
                    return false
                }

                override fun onResourceReady(
                    resource: Drawable,
                    model: Any,
                    target: Target<Drawable>?,
                    dataSource: DataSource,
                    isFirstResource: Boolean
                ): Boolean {
                    binding.fileImage.isVisible = true
                    showContent()
                    return false
                }
            }).into(binding.fileImage)
    }

    private fun showStatus(message: Int, loading: Boolean = false, retry: Boolean = false) {
        binding.fileStatusText.setText(message)
        binding.fileProgress.isVisible = loading
        binding.fileRetry.isVisible = retry
        binding.fileStatus.isVisible = true
    }

    private fun showReadFailure(message: Int) {
        exportAction.isEnabled = true
        showStatus(message, retry = true)
    }

    private fun showContent() {
        binding.fileStatus.isVisible = false
        exportAction.isEnabled = true
    }

    private fun saveText() {
        val previous = savedHash ?: return
        val text = binding.fileEditor.text.toString()
        binding.fileEditor.isEnabled = false
        saveAction.isEnabled = false
        saveAction.setTitle(R.string.linux_file_saving)
        lifecycleScope.launch {
            try {
                val newHash = withContext(Dispatchers.Default) {
                    val bytes = text.toByteArray()
                    LinuxWorkspaceDisk.put(applicationContext, path, bytes, replace = true, expectedSha256 = previous)
                    WebProjectPaths.sha256(bytes)
                }
                savedHash = newHash
                Toast.makeText(this@LinuxWorkspaceFileActivity, R.string.linux_file_saved, Toast.LENGTH_SHORT).show()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                saveAction.isEnabled = true
                showErrorToast(R.string.linux_file_save_error, error)
            } finally {
                binding.fileEditor.isEnabled = true
                saveAction.setTitle(R.string.linux_file_save)
            }
        }
    }

    private fun showErrorToast(message: Int, error: Exception) {
        val detail = error.message?.takeIf { it.isNotBlank() } ?: getString(R.string.linux_file_read_error)
        Toast.makeText(this, getString(message, detail), Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val EXTRA_PATH = "linux_file_path"

        internal fun intentFor(context: Context, path: String): Intent =
            Intent(context, LinuxWorkspaceFileActivity::class.java).putExtra(EXTRA_PATH, path)
    }
}

internal fun workspaceFileExportIntent(name: String): Intent =
    Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase(Locale.ROOT))
            ?: "application/octet-stream"
        putExtra(Intent.EXTRA_TITLE, name)
    }
