package app.voicespace.data.chat

import app.voicespace.data.ProfileSummary
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.postgrest.query.filter.FilterOperator
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.decodeRecord
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import io.github.jan.supabase.storage.storage
import io.ktor.http.ContentType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.awaitClose
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.hours

/** One row of my_conversations() (migration 10). */
@Serializable
data class ConversationSummary(
    val id: String,
    @SerialName("is_group") val isGroup: Boolean = false,
    val title: String? = null,
    /** False = a message request I haven't accepted yet. */
    val accepted: Boolean = true,
    val members: List<ProfileSummary> = emptyList(),
    @SerialName("last_at") val lastAt: String? = null,
    @SerialName("last_sender") val lastSender: String? = null,
    @SerialName("last_duration") val lastDuration: Long? = null,
    val unread: Int = 0,
    @SerialName("created_at") val createdAt: String? = null,
) {
    /** "@sam" for 1:1, the title or "@sam, @alex +2" for groups. */
    val name: String
        get() = title?.ifBlank { null } ?: when {
            members.isEmpty() -> "Just you"
            members.size <= 2 -> members.joinToString(", ") { "@${it.handle ?: "someone"}" }
            else -> members.take(2).joinToString(", ") { "@${it.handle ?: "someone"}" } + " +${members.size - 2}"
        }
}

@Serializable
data class Message(
    val id: String,
    @SerialName("conversation_id") val conversationId: String,
    @SerialName("sender_id") val senderId: String,
    @SerialName("audio_path") val audioPath: String,
    @SerialName("duration_ms") val durationMs: Long,
    val waveform: List<Float> = emptyList(),
    /** { "<user id>": "<when they played it>" } */
    @SerialName("played_by") val playedBy: Map<String, JsonElement> = emptyMap(),
    @SerialName("created_at") val createdAt: String,
)

/**
 * Voice chat: 1:1 and groups of up to 10. People who don't follow you back get your first
 * message as a request they can accept or decline. The server enforces all of it (migration 03).
 */
@Singleton
class ChatRepository @Inject constructor(private val supabase: SupabaseClient) {

    suspend fun conversations(): List<ConversationSummary> = supabase.postgrest.rpc("my_conversations").decodeList()

    /** Starts a conversation (or returns the existing 1:1) and gives its id. */
    suspend fun start(memberIds: List<String>, title: String? = null): String =
        supabase.postgrest.rpc("start_conversation", buildJsonObject {
            put("member_ids", JsonArray(memberIds.map { JsonPrimitive(it) }))
            title?.trim()?.ifBlank { null }?.let { put("group_title", it) }
        }).decodeAs<String>()

    suspend fun members(conversationId: String): List<ConversationMember> =
        supabase.from("conversation_members").select(Columns.raw("user_id,accepted,last_read_at,profiles(id,handle,avatar_url)")) {
            filter { eq("conversation_id", conversationId) }
        }.decodeList()

    /** Newest first; [before] pages back in time. */
    suspend fun messages(conversationId: String, before: String? = null, limit: Long = 50): List<Message> =
        supabase.from("messages").select {
            filter {
                eq("conversation_id", conversationId)
                if (before != null) lt("created_at", before)
            }
            order("created_at", Order.DESCENDING)
            limit(limit)
        }.decodeList()

    suspend fun send(me: String, conversationId: String, audio: ByteArray, durationMs: Long, waveform: List<Float>): Message {
        val id = UUID.randomUUID().toString()
        val path = "$me/$id.m4a"
        val bucket = supabase.storage.from(BUCKET)
        bucket.upload(path, audio) { upsert = false; contentType = ContentType("audio", "mp4") }
        try {
            supabase.from("messages").insert(buildJsonObject {
                put("id", id); put("conversation_id", conversationId); put("sender_id", me)
                put("audio_path", path); put("duration_ms", durationMs)
                put("waveform", JsonArray(waveform.map { JsonPrimitive(it) })); put("visual_style", "rift")
            })
        } catch (e: Exception) {
            runCatching { bucket.delete(path) }
            throw e
        }
        return Message(id, conversationId, me, path, durationMs, waveform, emptyMap(), Instant.now().toString())
    }

    suspend fun deleteMessage(m: Message) {
        supabase.from("messages").delete { filter { eq("id", m.id) } }
        runCatching { supabase.storage.from(BUCKET).delete(m.audioPath) }
    }

    suspend fun markRead(me: String, conversationId: String) {
        supabase.from("conversation_members").update(buildJsonObject { put("last_read_at", Instant.now().toString()) }) {
            filter { eq("conversation_id", conversationId); eq("user_id", me) }
        }
    }

    suspend fun accept(me: String, conversationId: String) {
        supabase.from("conversation_members").update(buildJsonObject {
            put("accepted", true); put("last_read_at", Instant.now().toString())
        }) { filter { eq("conversation_id", conversationId); eq("user_id", me) } }
    }

    /** Declining a request (or leaving a chat) removes you from it. */
    suspend fun leave(me: String, conversationId: String) {
        supabase.from("conversation_members").delete { filter { eq("conversation_id", conversationId); eq("user_id", me) } }
    }

    suspend fun markPlayed(messageId: String) {
        supabase.postgrest.rpc("mark_message_played", buildJsonObject { put("mid", messageId) })
    }

    suspend fun audioUrl(path: String): String = supabase.storage.from(BUCKET).createSignedUrl(path, 2.hours)

    /** People to message, by handle. */
    suspend fun searchPeople(query: String, me: String): List<ProfileSummary> {
        val q = query.trim().removePrefix("@").replace(Regex("[%_,()]"), "")
        if (q.isEmpty()) return emptyList()
        return supabase.from("profiles").select(Columns.list("id", "handle", "avatar_url")) {
            filter { ilike("handle", "$q%"); neq("id", me); exact("deleted_at", null) }
            order("handle", Order.ASCENDING)
            limit(20)
        }.decodeList()
    }

    /**
     * New messages as they arrive, in [conversationId] or (null) any conversation I'm in.
     * Row-level security decides what the live feed delivers, just as for queries.
     */
    fun incoming(conversationId: String?): Flow<Message> = callbackFlow {
        val channel = supabase.channel("messages-${conversationId ?: "all"}-${UUID.randomUUID()}")
        val changes = channel.postgresChangeFlow<PostgresAction.Insert>(schema = "public") {
            table = "messages"
            if (conversationId != null) filter("conversation_id", FilterOperator.EQ, conversationId)
        }
        val job = launch { changes.collect { runCatching { it.decodeRecord<Message>() }.onSuccess { m -> trySend(m) } } }
        channel.subscribe()
        awaitClose {
            job.cancel()
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch { runCatching { supabase.realtime.removeChannel(channel) } }
        }
    }

    companion object {
        const val BUCKET = "message-audio"
        const val MAX_MS = 60_000L
        const val MIN_MS = 300L
        const val GROUP_MAX = 10
    }
}

@Serializable
data class ConversationMember(
    @SerialName("user_id") val userId: String,
    val accepted: Boolean = false,
    @SerialName("last_read_at") val lastReadAt: String? = null,
    val profiles: ProfileSummary? = null,
)
