package com.hfad.mantou.generation

import android.net.Uri
import androidx.lifecycle.LiveData
import com.hfad.mantou.data.ChatMessage
import com.hfad.mantou.data.ChatMode
import com.hfad.mantou.data.GenerateTaskState
import com.hfad.mantou.data.SessionTokenUsage
import com.hfad.mantou.data.database.ChatSessionEntity
import com.hfad.mantou.utils.ChatInputAttachment
import kotlinx.coroutines.flow.Flow

interface ChatSession {
    val currentSessionId: LiveData<Long?>
    val selectedWorkspace: LiveData<String?>
    val messages: LiveData<List<ChatMessage>>
    val allSessions: Flow<List<ChatSessionEntity>>
    val archivedSessions: Flow<List<ChatSessionEntity>>
    val isLoading: LiveData<Boolean>
    val runningSessionIds: LiveData<Set<Long>>
    val isGeneratingApp: LiveData<Boolean>
    val generateTaskStates: LiveData<Map<Long, GenerateTaskState>>
    val errorMessage: LiveData<String?>
    val appGenerated: LiveData<String?>
    val activeModelName: LiveData<String?>
    val noModelConfigured: LiveData<Boolean>
    val currentSessionTokenUsage: LiveData<SessionTokenUsage>
    val workspaceAttachmentsSaved: LiveData<Unit>
    fun refreshActiveModel()
    suspend fun createEmptySession(): Boolean
    fun switchToSession(sessionId: Long)
    fun selectWorkspace(name: String?)
    fun sendMessage(
        content: String,
        imagePath: String? = null,
        imageUris: List<Uri>? = null,
        attachments: List<ChatInputAttachment> = emptyList(),
        mode: ChatMode = ChatMode.AGENT
    )
    fun stopStreaming()
    fun deleteSession(sessionId: Long)
    fun setSessionArchived(sessionId: Long, isArchived: Boolean)
    fun deleteMessage(messageId: Long)
    fun updateMessageContent(messageId: Long, content: String)
    fun editUserMessageAndRegenerate(messageId: Long, content: String, mode: ChatMode = ChatMode.AGENT)
    fun deleteAllSessions()
    fun clearCurrentSession()
    fun clearError()
    fun clearAppGenerated()
    fun clearNoModelConfigured()
}

