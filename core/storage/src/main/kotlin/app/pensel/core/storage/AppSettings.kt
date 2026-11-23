package app.pensel.core.storage

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import app.pensel.core.model.SettingsStore
import kotlinx.coroutines.flow.first

/** App-wide settings in a Preferences DataStore (plan §2.9): last open drawing, tool preferences, gallery sort. */
class AppSettings(context: Context) : SettingsStore {
    private val store = PreferenceDataStoreFactory.create { context.applicationContext.preferencesDataStoreFile("settings") }

    override suspend fun get(key: String): String? = store.data.first()[stringPreferencesKey(key)]

    override suspend fun put(key: String, value: String?) {
        store.edit { prefs ->
            val k = stringPreferencesKey(key)
            if (value == null) prefs.remove(k) else prefs[k] = value
        }
    }
}
