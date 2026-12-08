package com.findback.app.data.local
import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map
private val Context.settingsDataStore by preferencesDataStore(name = "settings")
data class Settings(val dark: Boolean = false, val language: String = "vi", val notifications: Boolean = false, val analytics: Boolean = false, val onboardingDone: Boolean = false, val recent: List<String> = emptyList())
class SettingsStore(private val context: Context) {
    private val dark = booleanPreferencesKey("dark")
    private val language = stringPreferencesKey("language")
    private val notifications = booleanPreferencesKey("notifications")
    private val analytics = booleanPreferencesKey("analytics")
    private val onboarding = booleanPreferencesKey("onboarding")
    private val recent = stringPreferencesKey("recent")
    val flow = context.settingsDataStore.data.map { Settings(it[dark]?:false, it[language]?:"vi", it[notifications]?:false, it[analytics]?:false, it[onboarding]?:false, it[recent]?.split("\n")?.filter { s -> s.isNotBlank() }.orEmpty()) }
    suspend fun update(value: Settings) { context.settingsDataStore.edit { it[dark] = value.dark
            it[language] = value.language
            it[notifications] = value.notifications
            it[analytics] = value.analytics
            it[onboarding] = value.onboardingDone
            it[recent] = value.recent.take(8).joinToString("\n") } }
}
