package com.hfad.mantou.data.database

import androidx.room.Entity
import androidx.room.ColumnInfo
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import org.json.JSONArray

/**
 * 聊天消息实体
 */
@Entity(
    tableName = "chat_messages",
    foreignKeys = [
        ForeignKey(
            entity = ChatSessionEntity::class,
            parentColumns = ["sessionId"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE  // 删除会话时级联删除消息
        )
    ],
    indices = [Index(value = ["sessionId"])]  // 为外键创建索引提升查询性能
)
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true)
    val messageId: Long = 0,
    
    val sessionId: Long,
    
    val role: String,
    
    val content: String,
    
    val imagePath: String? = null,
    
    val timestamp: Long,
    
    val appHtmlPath: String? = null,

    @ColumnInfo(defaultValue = "NULL")
    val executionDetailsJson: String? = null,

    @field:TypeConverters(ImagePathConverter::class)
    @ColumnInfo(defaultValue = "'[]'")
    val additionalImagePaths: List<String> = emptyList()
) {
    val imagePaths: List<String> get() = listOfNotNull(imagePath) + additionalImagePaths
}

class ImagePathConverter {
    @TypeConverter
    fun encode(paths: List<String>): String = if (paths.isEmpty()) "[]" else JSONArray(paths).toString()

    @TypeConverter
    fun decode(json: String): List<String> {
        if (json == "[]") return emptyList()
        val paths = JSONArray(json)
        return List(paths.length()) { paths.getString(it) }
    }
}









