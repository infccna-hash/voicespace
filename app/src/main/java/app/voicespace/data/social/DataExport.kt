package app.voicespace.data.social

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.storage.storage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.days

/**
 * "Download my data" (UK GDPR right of access): everything stored about the signed-in person,
 * as one JSON file, with 7-day download links for their own recordings.
 */
@Singleton
class DataExport @Inject constructor(private val supabase: SupabaseClient) {

    suspend fun build(me: String, email: String?): String {
        suspend fun rows(table: String, column: String, value: String = me): JsonArray =
            supabase.from(table).select { filter { eq(column, value) } }.decodeAs<JsonArray>()

        val posts = rows("posts", "author_id").withAudioLinks("post-audio")
        val comments = rows("comments", "author_id").withAudioLinks("comment-audio")
        val messages = rows("messages", "sender_id").withAudioLinks("message-audio")
        val doc = buildJsonObject {
            put("exported_at", Instant.now().toString())
            put("note", "Your VoiceSpace data. Audio links expire 7 days after the export.")
            put("email", email ?: "")
            put("profile", rows("profiles", "id").firstOrNull() ?: JsonObject(emptyMap()))
            put("communities_joined", rows("community_members", "user_id"))
            put("communities_created", rows("communities", "owner_id"))
            put("posts", posts)
            put("comments", comments)
            put("reactions", rows("reactions", "user_id"))
            put("following", rows("follows", "follower_id"))
            put("followers", rows("follows", "followee_id"))
            put("blocked", rows("blocks", "blocker_id"))
            put("reports_made", rows("reports", "reporter_id"))
            put("feed_preferences", rows("user_feed_prefs", "user_id"))
            put("listening_history", rows("interactions", "user_id"))
            put("chats", rows("conversation_members", "user_id"))
            put("messages_sent", messages)
        }
        return Json { prettyPrint = true }.encodeToString(JsonElement.serializer(), doc)
    }

    /** Adds an "audio_download" link to each row that has an audio_path. */
    private suspend fun JsonArray.withAudioLinks(bucket: String): JsonArray {
        val paths = mapNotNull { it.jsonObject["audio_path"]?.jsonPrimitive?.content }
        if (paths.isEmpty()) return this
        val base = app.voicespace.core.AppConfig.supabaseUrl.trimEnd('/') + "/storage/v1"
        val links = runCatching {
            paths.chunked(100).flatMap { supabase.storage.from(bucket).createSignedUrls(7.days, it) }
                .filter { it.error == null }
                .associate { it.path to (if (it.signedURL.startsWith("http")) it.signedURL else base + it.signedURL) }
        }.getOrDefault(emptyMap())
        return JsonArray(map { row ->
            val o = row.jsonObject
            val link = o["audio_path"]?.jsonPrimitive?.content?.let { links[it] }
            if (link == null) o else JsonObject(o + ("audio_download" to JsonPrimitive(link)))
        })
    }
}
