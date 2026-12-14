package com.hfad.mantou.view

import android.content.Context
import android.view.LayoutInflater
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import com.hfad.mantou.R
import com.hfad.mantou.adapter.WorkspaceFileAdapter
import com.hfad.mantou.databinding.SheetWorkspacePickerBinding
import com.hfad.mantou.utils.WorkspaceNode
import com.hfad.mantou.utils.linux.LinuxWorkspaceDisk
import com.hfad.mantou.utils.linux.requireSuccess
import com.hfad.mantou.view.dialog.ManTouDialog
import com.hfad.mantou.view.dialog.ManTouDialog.Action
import com.hfad.mantou.view.dialog.ManTouDialog.Option
import com.hfad.mantou.view.dialog.ManTouSheet
import com.hfad.mantou.view.dialog.dialogField
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal class LinuxWorkspaceActions(
    private val context: Context,
    private val scope: CoroutineScope,
    private val export: (String, String) -> Unit,
    private val onChanged: (relocated: Pair<String, String?>?) -> Unit
) {
    fun show(node: WorkspaceNode) {
        val options = buildList<Option> {
            if (node.isDirectory) {
                add(Option("新建文件", icon = R.drawable.ic_file_outline) { create(node.displayPath, false) })
                add(Option("新建文件夹", icon = R.drawable.ic_folder_outline) { create(node.displayPath, true) })
            } else {
                add(Option("导出文件", icon = R.drawable.ic_download) { export(node.displayPath, node.name) })
            }
            if (node.displayPath != LinuxWorkspaceDisk.ROOT) {
                add(Option("重命名", icon = R.drawable.ic_edit_outline) { rename(node) })
                add(Option("移动到…", icon = R.drawable.ic_folder_outline) { chooseDestination(node, true) })
                add(Option("复制到…", icon = R.drawable.ic_copy_outline) { chooseDestination(node, false) })
                add(Option("删除", icon = R.drawable.ic_delete_outline, destructive = true) { confirmRemove(node) })
            }
        }
        ManTouDialog(context, title = node.name, options = options, secondary = Action("取消")).show()
    }

    private fun create(directory: String, isDirectory: Boolean) {
        val type = if (isDirectory) "文件夹" else "文件"
        val input = context.dialogField("${type}名称")
        ManTouDialog(context, title = "新建$type", message = directory, content = input,
            secondary = Action("取消"), primary = Action("创建", dismissOnClick = false) { dialog ->
                submit(dialog, "已创建") {
                    val target = LinuxWorkspaceDisk.childPath(directory, input.text.toString())
                    LinuxWorkspaceDisk.request(context, "create", target, mapOf("directory" to isDirectory))
                        .requireSuccess()
                    null
                }
            }).show()
    }

    private fun rename(node: WorkspaceNode) {
        val source = node.displayPath
        val input = context.dialogField("名称", value = node.name).apply {
            val end = if (node.isDirectory) node.name.length else node.name.lastIndexOf('.').takeIf { it > 0 }
                ?: node.name.length
            setSelection(0, end)
        }
        ManTouDialog(context, title = "重命名", content = input, secondary = Action("取消"),
            primary = Action("保存", dismissOnClick = false) { dialog ->
                val name = input.text.toString()
                if (name == node.name) {
                    dialog.dismiss()
                    return@Action
                }
                submit(dialog, "已重命名") {
                    val target = LinuxWorkspaceDisk.childPath(source.substringBeforeLast('/'), name)
                    LinuxWorkspaceDisk.transfer(context, source, target, move = true)
                    source to target
                }
            }).show()
    }

    private fun confirmRemove(node: WorkspaceNode) {
        val source = node.displayPath
        val message = if (node.isDirectory) "确定删除「${node.name}」及其中的所有文件和文件夹吗？"
        else "确定删除「${node.name}」吗？"
        ManTouDialog(context, title = "删除", message = message, secondary = Action("取消"),
            primary = Action("删除", destructive = true, dismissOnClick = false) { dialog ->
                submit(dialog, "已删除", fieldError = false) {
                    LinuxWorkspaceDisk.request(context, "remove", source, mapOf("recursive" to node.isDirectory))
                        .requireSuccess()
                    source to null
                }
            }).show()
    }

    private fun chooseDestination(node: WorkspaceNode, move: Boolean) {
        val source = node.displayPath
        val verb = if (move) "移动" else "复制"
        var directory = source.substringBeforeLast('/')
        val picker = SheetWorkspacePickerBinding.inflate(LayoutInflater.from(context))
        val dialog = ManTouSheet(context, picker.root, expandedHeightFraction = 0.82f)
        lateinit var adapter: WorkspaceFileAdapter
        adapter = WorkspaceFileAdapter(onFileClick = {}, onDirectoryClick = { selected ->
            directory = selected.displayPath
            picker.tvDirectoryPath.text = directory
            adapter.selectFile(directory)
        })
        picker.rvDirectoryTree.layoutManager = LinearLayoutManager(context)
        picker.rvDirectoryTree.adapter = adapter
        adapter.updateTextColor(context.getColor(R.color.mt_text_primary))
        picker.tvPickerTitle.text = "选择${verb}位置"
        picker.tvDirectoryPath.text = directory
        picker.workspacePickerControls.isVisible = false
        picker.transferControls.isVisible = true
        picker.root.isFocusableInTouchMode = true
        picker.root.requestFocus()
        picker.etDestinationName.hint = "目标名称"
        picker.etDestinationName.setText(node.name)
        picker.btnConfirmTransfer.text = "${verb}到这里"
        picker.btnConfirmTransfer.isEnabled = false
        picker.btnConfirmTransfer.setOnClickListener {
            picker.btnConfirmTransfer.isEnabled = false
            val name = picker.etDestinationName.text.toString()
            val parent = directory
            scope.launch {
                try {
                    val target = LinuxWorkspaceDisk.childPath(parent, name)
                    LinuxWorkspaceDisk.transfer(context, source, target, move)
                    onChanged(if (move) source to target else null)
                    notice("已$verb")
                    dialog.dismiss()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    picker.etDestinationName.error = error.message ?: "${verb}失败"
                } finally {
                    picker.btnConfirmTransfer.isEnabled = true
                }
            }
        }
        dialog.show()
        scope.launch {
            try {
                val nodes = LinuxWorkspaceDisk.tree(context).mapNotNull { directoryTree(it, source) }
                if (!dialog.isShowing) return@launch
                adapter.submitNodes(nodes)
                adapter.selectFile(directory)
                val position = adapter.expandDirectory(directory)
                if (position >= 0) picker.rvDirectoryTree.scrollToPosition(position)
                picker.btnConfirmTransfer.isEnabled = true
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                picker.tvDirectoryPath.text = error.message ?: "无法打开目录"
            }
        }
    }

    private fun directoryTree(node: WorkspaceNode, source: String): WorkspaceNode? =
        node.takeIf { it.isDirectory && it.displayPath != source }
            ?.copy(children = node.children.mapNotNull { directoryTree(it, source) })

    private fun submit(
        dialog: ManTouDialog,
        success: String,
        fieldError: Boolean = true,
        action: suspend () -> Pair<String, String?>?
    ) {
        dialog.primaryButton?.isEnabled = false
        scope.launch {
            try {
                onChanged(action())
                notice(success)
                dialog.dismiss()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val message = error.message ?: "操作失败"
                if (fieldError) dialog.showFieldError(message) else notice(message)
            } finally {
                dialog.primaryButton?.isEnabled = true
            }
        }
    }

    private fun notice(message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}
