package app.voicespace.data.profile

import app.voicespace.data.Profile
import app.voicespace.data.ProfileSummary
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ProfileRepository @Inject constructor(private val supabase: SupabaseClient) {

    suspend fun getProfile(userId: String): Profile? =
        supabase.from("profiles").select { filter { eq("id", userId) } }.decodeSingleOrNull()

    /** Server checks 13+ and stores only a boolean; the date is discarded. */
    suspend fun confirmAge(birthDate: LocalDate) {
        supabase.postgrest.rpc("confirm_age", buildJsonObject { put("birth_date", birthDate.toString()) })
    }

    suspend fun isHandleAvailable(handle: String, myId: String): Boolean {
        val rows = supabase.from("profiles").select(Columns.list("id")) {
            filter { eq("handle", handle) }
        }.decodeList<ProfileSummary>()
        return rows.all { it.id == myId }
    }

    suspend fun updateProfile(
        userId: String,
        handle: String,
        bio: String?,
        avatarUrl: String?,
    ) {
        supabase.from("profiles").update({
            set("handle", handle)
            set("bio", bio)
            set("avatar_url", avatarUrl)
        }) { filter { eq("id", userId) } }
    }

    suspend fun completeOnboarding(userId: String) {
        supabase.from("profiles").update({ set("onboarding_completed", true) }) {
            filter { eq("id", userId) }
        }
    }
}
