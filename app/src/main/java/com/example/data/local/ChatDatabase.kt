package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.model.BanterLevel
import com.example.model.ChatMessage
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "chat_messages")
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val isFromUser: Boolean,
    val text: String,
    val timestampMillis: Long,
    val banterLevelId: String,
    val isVoiceInput: Boolean = false,
) {
    fun toDomain(): ChatMessage = ChatMessage(
        id = id,
        isFromUser = isFromUser,
        text = text,
        timestampMillis = timestampMillis,
        banterLevel = BanterLevel.fromId(banterLevelId),
        isVoiceInput = isVoiceInput,
    )

    companion object {
        fun fromDomain(message: ChatMessage): ChatMessageEntity = ChatMessageEntity(
            id = message.id,
            isFromUser = message.isFromUser,
            text = message.text,
            timestampMillis = message.timestampMillis,
            banterLevelId = message.banterLevel.id,
            isVoiceInput = message.isVoiceInput,
        )
    }
}

@Dao
interface ChatMessageDao {
    @Query("SELECT * FROM chat_messages ORDER BY timestampMillis ASC, id ASC")
    fun observeAllMessages(): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages ORDER BY timestampMillis ASC, id ASC")
    suspend fun getAllMessagesOnce(): List<ChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: ChatMessageEntity): Long

    @Query("DELETE FROM chat_messages WHERE id = :id")
    suspend fun deleteMessageById(id: Long)

    @Query("DELETE FROM chat_messages")
    suspend fun clearAllMessages()
}

@Database(entities = [ChatMessageEntity::class], version = 2, exportSchema = false)
abstract class BratanDatabase : RoomDatabase() {
    abstract fun chatMessageDao(): ChatMessageDao

    companion object {
        @Volatile
        private var instance: BratanDatabase? = null

        fun getInstance(context: Context): BratanDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    BratanDatabase::class.java,
                    "bratan_chat.db",
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
    }
}
