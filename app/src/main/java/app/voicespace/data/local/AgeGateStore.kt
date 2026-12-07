package app.voicespace.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

private val Context.prefs by preferencesDataStore(name = "voicespace_prefs")

/**
 * Age gate state on this device.
 *
 * - A failed check is remembered (just a boolean) so the person can't go back and pick an
 *   older date, as the FTC recommends for neutral age screens.
 * - A passing birth date is kept only in memory until the account exists and the server
 *   has confirmed it; it is never written to disk or stored server-side.
 */
@Singleton
class AgeGateStore @Inject constructor(@ApplicationContext private val context: Context) {

    private val failedKey = booleanPreferencesKey("age_gate_failed")

    val blocked: Flow<Boolean> = context.prefs.data.map { it[failedKey] ?: false }

    @Volatile
    var pendingBirthDate: LocalDate? = null

    suspend fun markFailed() {
        pendingBirthDate = null
        context.prefs.edit { it[failedKey] = true }
    }
}
