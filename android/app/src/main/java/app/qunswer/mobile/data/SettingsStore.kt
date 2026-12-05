package app.qunswer.mobile.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "qunswer_settings")

class SettingsStore(private val context: Context) {
    private object Keys {
        val enabled = booleanPreferencesKey("automation_enabled")
        val profileName = stringPreferencesKey("profile_name")
        val companyName = stringPreferencesKey("company_name")
        val replyText = stringPreferencesKey("reply_text")
        val audioPath = stringPreferencesKey("audio_path")
        val speechRate = floatPreferencesKey("speech_rate")
        val audioMode = booleanPreferencesKey("audio_mode")
        val autoAnswerDelaySeconds = intPreferencesKey("auto_answer_delay_seconds")
        val autoAnswerUnknownOnly = booleanPreferencesKey("auto_answer_unknown_only")
        val arabicLanguage = booleanPreferencesKey("arabic_language")
    }

    val enabled: Flow<Boolean> = context.dataStore.data.map { it[Keys.enabled] ?: false }
    val profileName: Flow<String> = context.dataStore.data.map { it[Keys.profileName] ?: "" }
    val companyName: Flow<String> = context.dataStore.data.map { it[Keys.companyName] ?: "" }
    val replyText: Flow<String> = context.dataStore.data.map { it[Keys.replyText] ?: "Thank you for calling. We will get back to you soon." }
    val audioPath: Flow<String> = context.dataStore.data.map { it[Keys.audioPath] ?: "" }
    val speechRate: Flow<Float> = context.dataStore.data.map { (it[Keys.speechRate] ?: 1.0f).coerceIn(0.5f, 2.0f) }
    val audioMode: Flow<Boolean> = context.dataStore.data.map { prefs -> prefs[Keys.audioMode] ?: !prefs[Keys.audioPath].isNullOrBlank() }
    val autoAnswerDelaySeconds: Flow<Int> = context.dataStore.data.map { (it[Keys.autoAnswerDelaySeconds] ?: 10).coerceIn(3, 60) }
    val autoAnswerUnknownOnly: Flow<Boolean> = context.dataStore.data.map { it[Keys.autoAnswerUnknownOnly] ?: false }
    val arabicLanguage: Flow<Boolean> = context.dataStore.data.map { it[Keys.arabicLanguage] ?: false }

    suspend fun saveProfile(profileName: String, companyName: String, replyText: String) =
        context.dataStore.edit { prefs ->
            prefs[Keys.profileName] = profileName
            prefs[Keys.companyName] = companyName
            prefs[Keys.replyText] = replyText
        }

    suspend fun setEnabled(value: Boolean) = context.dataStore.edit { it[Keys.enabled] = value }
    suspend fun setProfileName(value: String) = context.dataStore.edit { it[Keys.profileName] = value }
    suspend fun setCompanyName(value: String) = context.dataStore.edit { it[Keys.companyName] = value }
    suspend fun setReplyText(value: String) = context.dataStore.edit { it[Keys.replyText] = value }
    suspend fun setAudioPath(value: String) = context.dataStore.edit { it[Keys.audioPath] = value }
    suspend fun setSpeechRate(value: Float) = context.dataStore.edit { it[Keys.speechRate] = value.coerceIn(0.5f, 2.0f) }
    suspend fun setAudioMode(value: Boolean) = context.dataStore.edit { it[Keys.audioMode] = value }
    suspend fun setAutoAnswerDelaySeconds(value: Int) = context.dataStore.edit { it[Keys.autoAnswerDelaySeconds] = value.coerceIn(3, 60) }
    suspend fun setAutoAnswerUnknownOnly(value: Boolean) = context.dataStore.edit { it[Keys.autoAnswerUnknownOnly] = value }
    suspend fun setArabicLanguage(value: Boolean) = context.dataStore.edit { it[Keys.arabicLanguage] = value }
}
