package com.hfad.mantou.view

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import com.hfad.mantou.R
import com.hfad.mantou.view.dialog.ManTouDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.util.Locale
import java.util.concurrent.TimeUnit

internal fun workspaceFileMimeType(name: String): String {
    val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: when (extension) {
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        else -> "application/octet-stream"
    }
}

internal suspend fun openWorkspaceFileExternally(
    activity: Activity,
    name: String,
    writeTo: suspend (File) -> Unit
): Boolean {
    require(name == File(name).name && name.isNotEmpty() && name != "." && name != "..")
    val root = File(activity.cacheDir, "external_workspace_files")
    val directory = withContext(Dispatchers.IO) {
        root.mkdirs()
        val cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(7)
        root.listFiles()?.filter { it.name.startsWith("view-") && it.lastModified() < cutoff }
            ?.forEach { it.deleteRecursively() }
        Files.createTempDirectory(root.toPath(), "view-").toFile()
    }
    var opened = false
    try {
        val file = File(directory, name)
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", file)
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, workspaceFileMimeType(name))
            clipData = ClipData.newRawUri(name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val packageManager = activity.packageManager
        val handlers = packageManager.queryIntentActivities(view, PackageManager.MATCH_DEFAULT_ONLY)
        val (internal, external) = handlers.partition { it.activityInfo.packageName == activity.packageName }
        if (external.isEmpty()) return false
        writeTo(file)
        val title = activity.getString(R.string.workspace_file_open_external)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val chooser = Intent.createChooser(view, title).apply {
                putExtra(Intent.EXTRA_AUTO_LAUNCH_SINGLE_CHOICE, false)
                if (internal.isNotEmpty()) {
                    val excluded = internal.map { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
                    putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, excluded.toTypedArray())
                }
            }
            activity.startActivity(chooser)
        } else {
            // Older system choosers can open the only available app immediately.
            val options = external.map { handler ->
                ManTouDialog.Option(handler.loadLabel(packageManager)) {
                    val component = handler.activityInfo
                    val target = Intent(view).setClassName(component.packageName, component.name)
                    try {
                        activity.startActivity(target)
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(activity, R.string.workspace_file_no_external_app, Toast.LENGTH_SHORT).show()
                    } catch (_: SecurityException) {
                        Toast.makeText(activity, R.string.workspace_file_no_external_app, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            ManTouDialog(activity, title = title, options = options,
                secondary = ManTouDialog.Action(activity.getString(android.R.string.cancel))).show()
        }
        opened = true
        return true
    } catch (_: ActivityNotFoundException) {
        return false
    } finally {
        if (!opened) withContext(Dispatchers.IO + NonCancellable) { directory.deleteRecursively() }
    }
}
