package com.hfad.mantou.view

import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.hfad.mantou.R
import com.hfad.mantou.adapter.RequestLogAdapter
import com.hfad.mantou.data.logging.ApiLogEntry
import com.hfad.mantou.data.logging.ApiLogStore
import com.hfad.mantou.databinding.ActivityRequestLogBinding
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class RequestLogActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRequestLogBinding
    private val adapter = RequestLogAdapter()
    private val timeFormatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityRequestLogBinding.inflate(layoutInflater)
        setContentView(binding.root)

        applyPageInsets(binding.root)

        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_refresh) {
                render(ApiLogStore.entries.value)
                true
            } else false
        }

        binding.rvLogs.layoutManager = LinearLayoutManager(this)
        binding.rvLogs.adapter = adapter

        lifecycleScope.launch {
            ApiLogStore.entries.collectLatest { render(it) }
        }
    }

    private fun render(entries: List<ApiLogEntry>) {
        binding.tvStatTotal.text = entries.size.toString()
        binding.tvStatSuccess.text = entries.count { it.success }.toString()
        binding.tvStatFail.text = entries.count {
            !it.success && !it.inProgress && !it.canceled
        }.toString()
        binding.tvLastTime.text = entries.firstOrNull()
            ?.let { timeFormatter.format(Date(it.timestampMs)) }
            ?: "—"
        binding.tvEmpty.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
        adapter.submitList(entries)
    }
}
