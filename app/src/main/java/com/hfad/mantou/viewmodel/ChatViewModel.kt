package com.hfad.mantou.viewmodel

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import com.hfad.mantou.data.ChatMode
import com.hfad.mantou.generation.ChatSession
import com.hfad.mantou.generation.ChatSessionRuntime

class ChatViewModel(application: Application) :
    AndroidViewModel(application),
    ChatSession by ChatSessionRuntime.get(application) {

    private val preferences = application.getSharedPreferences("chat_preferences", Context.MODE_PRIVATE)
    var chatMode: ChatMode = if (preferences.getBoolean("chat_only", false)) ChatMode.CHAT_ONLY else ChatMode.AGENT
        set(value) {
            field = value
            preferences.edit().putBoolean("chat_only", value == ChatMode.CHAT_ONLY).apply()
        }

    override fun onCleared() {
        ChatSessionRuntime.get(getApplication()).detachUi()
        super.onCleared()
    }
}
