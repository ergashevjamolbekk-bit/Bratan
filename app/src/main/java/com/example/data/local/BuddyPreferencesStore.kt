package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.BanterLevel
import com.example.model.BuddyPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.buddyDataStore by preferencesDataStore(name = "bratan_preferences")

class BuddyPreferencesStore(private val context: Context) {
    private object Keys {
        val NICKNAME = stringPreferencesKey("nickname")
        val BANTER_LEVEL = stringPreferencesKey("banter_level")
        val AUTO_SPEAK = booleanPreferencesKey("auto_speak_replies")
    }

    val preferences: Flow<BuddyPreferences> = context.buddyDataStore.data.map { prefs ->
        BuddyPreferences(
            nickname = prefs[Keys.NICKNAME].orEmpty(),
            banterLevel = BanterLevel.fromId(prefs[Keys.BANTER_LEVEL]),
            autoSpeakReplies = prefs[Keys.AUTO_SPEAK] ?: true,
        )
    }

    suspend fun updatePreferences(
        nickname: String,
        banterLevel: BanterLevel,
        autoSpeakReplies: Boolean,
    ) {
        context.buddyDataStore.edit { prefs ->
            prefs[Keys.NICKNAME] = nickname.trim()
            prefs[Keys.BANTER_LEVEL] = banterLevel.id
            prefs[Keys.AUTO_SPEAK] = autoSpeakReplies
        }
    }

    suspend fun updateBanterLevel(banterLevel: BanterLevel) {
        context.buddyDataStore.edit { prefs ->
            prefs[Keys.BANTER_LEVEL] = banterLevel.id
        }
    }

    suspend fun updateAutoSpeak(enabled: Boolean) {
        context.buddyDataStore.edit { prefs ->
            prefs[Keys.AUTO_SPEAK] = enabled
        }
    }
}
