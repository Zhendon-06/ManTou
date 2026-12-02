package com.hfad.mantou.view

import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.hfad.mantou.databinding.ActivityWorkspaceMemorySettingsBinding
import com.hfad.mantou.utils.AgentWorkspace
import com.hfad.mantou.utils.AgentWorkspace.Document
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class WorkspaceMemorySettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityWorkspaceMemorySettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityWorkspaceMemorySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.main) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        binding.toolbar.setNavigationOnClickListener { finish() }
        loadDocuments()
        bindEditorScroll(binding.etSoul)
        bindEditorScroll(binding.etChat)
        bindEditorScroll(binding.etMemory)
        bindSave(binding.btnSaveSoul, binding.etSoul, Document.SOUL)
        bindSave(binding.btnSaveChat, binding.etChat, Document.CHAT)
        bindSave(binding.btnSaveMemory, binding.etMemory, Document.MEMORY)
    }

    private fun loadDocuments() {
        val buttons = listOf(binding.btnSaveSoul, binding.btnSaveChat, binding.btnSaveMemory)
        buttons.forEach { it.isEnabled = false }
        lifecycleScope.launch {
            try {
                val documents = AgentWorkspace.readDocuments(this@WorkspaceMemorySettingsActivity)
                binding.etSoul.setText(documents.getValue(Document.SOUL))
                binding.etChat.setText(documents.getValue(Document.CHAT))
                binding.etMemory.setText(documents.getValue(Document.MEMORY))
                buttons.forEach { it.isEnabled = true }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Toast.makeText(this@WorkspaceMemorySettingsActivity, "读取失败：${error.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun bindSave(button: TextView, editor: EditText, document: Document) {
        button.setOnClickListener {
            val text = editor.text?.toString().orEmpty()
            button.isEnabled = false
            lifecycleScope.launch {
                val context = this@WorkspaceMemorySettingsActivity
                try {
                    AgentWorkspace.saveDocument(context, document, text)
                    Toast.makeText(context, "已保存 ${document.fileName}", Toast.LENGTH_SHORT).show()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Toast.makeText(context, "保存失败：${error.message}", Toast.LENGTH_SHORT).show()
                } finally {
                    button.isEnabled = true
                }
            }
        }
    }

    private fun bindEditorScroll(editor: EditText) {
        editor.isVerticalScrollBarEnabled = true
        editor.overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        editor.setHorizontallyScrolling(false)
        editor.setOnTouchListener { view, event ->
            view.parent?.requestDisallowInterceptTouchEvent(true)
            if (event.action == MotionEvent.ACTION_UP || event.action == MotionEvent.ACTION_CANCEL) {
                view.parent?.requestDisallowInterceptTouchEvent(false)
            }
            false
        }
    }
}
