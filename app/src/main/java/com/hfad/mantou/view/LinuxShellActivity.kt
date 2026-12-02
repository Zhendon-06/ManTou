package com.hfad.mantou.view

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.hfad.mantou.R
import com.hfad.mantou.databinding.ActivityLinuxShellBinding
import com.hfad.mantou.utils.linux.LinuxWorkspaceDisk
import com.hfad.mantou.utils.linux.requireSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class LinuxShellActivity : AppCompatActivity() {
    private lateinit var binding: ActivityLinuxShellBinding
    private var directory = LinuxWorkspaceDisk.ROOT
    private var commandJob: Job? = null
    private var ready = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityLinuxShellBinding.inflate(layoutInflater)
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
        binding.toolbar.menu.add(R.string.linux_shell_clear).setOnMenuItemClickListener {
            binding.shellOutput.text = ""
            true
        }
        binding.shellCommand.doAfterTextChanged { updateControls() }
        binding.shellRun.setOnClickListener {
            commandJob?.let {
                it.cancel()
                return@setOnClickListener
            }
            runCommand()
        }
        binding.shellOutput.setText(R.string.linux_shell_initial_output)
        binding.shellStatus.setText(R.string.linux_shell_loading)
        binding.shellStatus.isVisible = true
        updateControls()
        lifecycleScope.launch {
            val requested = intent.getStringExtra(EXTRA_DIRECTORY) ?: LinuxWorkspaceDisk.ROOT
            try {
                val entries = LinuxWorkspaceDisk.entries(applicationContext)
                if (requested == LinuxWorkspaceDisk.ROOT || entries.any { it.directory && it.path == requested }) {
                    directory = requested
                } else {
                    appendOutput("\n${getString(R.string.linux_shell_root_fallback)}")
                }
                ready = true
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                appendOutput("\n${errorMessage(error)}")
                // Allow an explicit command to retry initialization.
                ready = true
            } finally {
                binding.shellStatus.isVisible = false
                updateControls()
            }
        }
    }

    private fun runCommand() {
        val command = binding.shellCommand.text.toString()
        if (!ready || command.isBlank()) return
        appendOutput("\n\n${guestDirectory()} \$ $command")
        binding.shellCommand.text.clear()
        binding.shellStatus.setText(R.string.linux_shell_running)
        binding.shellStatus.isVisible = true
        commandJob = lifecycleScope.launch(start = CoroutineStart.LAZY) {
            try {
                val result = LinuxWorkspaceDisk.runShell(applicationContext, directory, command)
                if (result.exitCode == 124) {
                    if (result.log.isNotBlank()) appendOutput("\n${result.log.trimEnd('\n')}")
                    appendOutput("\n${getString(R.string.linux_shell_timeout)}")
                } else {
                    result.requireSuccess()
                    if (result.log.isNotBlank()) appendOutput("\n${result.log.trimEnd('\n')}")
                    directory = runCatching {
                        LinuxWorkspaceDisk.resolve(LinuxWorkspaceDisk.ROOT, checkNotNull(result.directory))
                    }.getOrDefault(LinuxWorkspaceDisk.ROOT)
                    appendOutput("\n${getString(R.string.linux_shell_exit_code, checkNotNull(result.commandExitCode))}")
                }
            } catch (error: CancellationException) {
                appendOutput("\n${getString(R.string.linux_shell_stopped)}")
                throw error
            } catch (error: Exception) {
                appendOutput("\n${errorMessage(error)}")
            } finally {
                commandJob = null
                binding.shellStatus.isVisible = false
                updateControls()
            }
        }
        updateControls()
        commandJob?.start()
    }

    private fun guestDirectory(): String = "/workspace" + directory.removePrefix(LinuxWorkspaceDisk.ROOT)

    private fun updateControls() {
        val running = commandJob != null
        binding.shellDirectory.text = guestDirectory()
        binding.shellCommand.isEnabled = ready
        binding.shellRun.setText(if (running) R.string.linux_shell_stop else R.string.linux_shell_run)
        binding.shellRun.isEnabled = running || (ready && binding.shellCommand.text.isNotBlank())
    }

    private fun appendOutput(text: String) {
        binding.shellOutput.text = (binding.shellOutput.text.toString() + text).takeLast(64 * 1024)
        binding.shellScroll.post {
            binding.shellScroll.smoothScrollTo(0, binding.shellOutput.height)
        }
    }

    private fun errorMessage(error: Exception) = getString(R.string.linux_shell_error, error.message.orEmpty())

    companion object {
        private const val EXTRA_DIRECTORY = "linux_shell_directory"

        internal fun intentFor(context: Context, directory: String) =
            Intent(context, LinuxShellActivity::class.java).putExtra(EXTRA_DIRECTORY, directory)
    }
}
