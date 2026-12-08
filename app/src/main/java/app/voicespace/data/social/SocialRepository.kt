package app.voicespace.data.social

import androidx.compose.material.icons.rounded.*

import app.voicespace.data.ProfileSummary
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Count
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.storage.storage
import io.ktor.http.ContentType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.hours

/** The six sound reactions; keys match the check on reactions.type. */
enum class Reaction(val key: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val label: String) {
    APPLAUSE("applause", androidx.compose.material.icons.Icons.Rounded.Celebration, "Applause"),
    LAUGH("laugh", androidx.compose.material.icons.Icons.Rounded.EmojiEmotions, "Laugh"),
    WOW("wow", androidx.compose.material.icons.Icons.Rounded.AutoAwesome, "Wow"),
    AGREE("agree", androidx.compose.material.icons.Icons.Rounded.ThumbUp, "Agree"),
    HEART("heart", androidx.compose.material.icons.Icons.Rounded.Favorite, "Love"),
    FIRE("fire", androidx.compose.material.icons.Icons.Rounded.Whatshot, "Fire");

    companion object { fun from(key: String?) = entries.firstOrNull { it.key == key } }
}

/** Reasons a report can give; keys match the check on reports.reason. */
enum class ReportReason(val key: String, val label: String) {
    SPAM("spam", "Spam or scam"),
    HARASSMENT("harassment", "Bullying or harassment"),
    HATE("hate", "Hate speech"),
    SEXUAL("sexual", "Sexual content"),
    VIOLENCE("violence", "Violence or threats"),
    SELF_HARM("self_harm", "Self-harm or suicide"),
    CHILD_SAFETY("child_safety", "Child safety"),
    ILLEGAL("illegal", "Something illegal"),
    MISINFORMATION("misinformation", "False information"),
    IMPERSONATION("impersonation", "Pretending to be someone"),
    OTHER("other", "Something else"),
}

enum class ReportTarget(val key: String) { POST("post"), COMMENT("comment"), MESSAGE("message"), USER("user"), COMMUNITY("community") }

@Serializable
data class Comment(
    val id: String,
    @SerialName("post_id") val postId: String,
    @SerialName("parent_id") val parentId: String? = null,
    @SerialName("author_id") val authorId: String,
    @SerialName("audio_path") val audioPath: String,
    @SerialName("duration_ms") val durationMs: Long,
    val waveform: List<Float> = emptyList(),
    @SerialName("created_at") val createdAt: String,
    val profiles: ProfileSummary? = null,
) {
    val handle: String get() = profiles?.handle ?: "someone"
}

@Serializable
data class ReportedItem(
    @SerialName("target_type") val targetType: String,
    @SerialName("target_id") val targetId: String,
    @SerialName("post_id") val postId: String,
    @SerialName("author_id") val authorId: String,
    @SerialName("author_handle") val authorHandle: String? = null,
    @SerialName("audio_path") val audioPath: String,
    @SerialName("duration_ms") val durationMs: Long,
    val title: String? = null,
    @SerialName("moderation_status") val moderationStatus: String,
    val reasons: List<String> = emptyList(),
    val details: List<String> = emptyList(),
    val reports: Int = 0,
    @SerialName("first_reported") val firstReported: String,
)

data class FollowCounts(val followers: Long, val following: Long, val posts: Long)

/**
 * Everything between people: reactions, voice comments, follows, blocks, reports, and the
 * "not interested" / mute controls that shape For You. Row-level security on the server
 * enforces who may do what; this just makes the calls.
 */
@Singleton
class SocialRepository @Inject constructor(private val supabase: SupabaseClient) {

    // ── reactions

    suspend fun myReaction(userId: String, postId: String): Reaction? =
        supabase.from("reactions").select(Columns.list("type")) {
            filter { eq("post_id", postId); eq("user_id", userId) }
        }.decodeSingleOrNull<TypeRow>()?.let { Reaction.from(it.type) }

    /** Reaction counts for one post, by type. */
    suspend fun reactionCounts(postId: String): Map<Reaction, Int> =
        supabase.from("reactions").select(Columns.list("type")) { filter { eq("post_id", postId) } }
            .decodeList<TypeRow>().mapNotNull { Reaction.from(it.type) }.groupingBy { it }.eachCount()

    suspend fun react(userId: String, postId: String, reaction: Reaction) {
        supabase.from("reactions").upsert(buildJsonObject {
            put("post_id", postId); put("user_id", userId); put("type", reaction.key)
        })
        logInteraction(userId, postId, "react")
    }

    suspend fun unreact(userId: String, postId: String) {
        supabase.from("reactions").delete { filter { eq("post_id", postId); eq("user_id", userId) } }
    }

    @Serializable private data class TypeRow(val type: String)

    // ── voice comments

    suspend fun comments(postId: String): List<Comment> =
        supabase.from("comments").select(Columns.raw("id,post_id,parent_id,author_id,audio_path,duration_ms,waveform,created_at,profiles(id,handle,avatar_url)")) {
            filter { eq("post_id", postId) }
            order("created_at", Order.ASCENDING)
            limit(300)
        }.decodeList()

    /** Uploads the clip into the author's folder, then creates the comment (removing the file if that fails). */
    suspend fun publishComment(
        userId: String, postId: String, parentId: String?, audio: ByteArray, durationMs: Long, waveform: List<Float>,
    ): Comment {
        val id = UUID.randomUUID().toString()
        val path = "$userId/$id.m4a"
        val bucket = supabase.storage.from(COMMENT_BUCKET)
        bucket.upload(path, audio) { upsert = false; contentType = ContentType("audio", "mp4") }
        try {
            supabase.from("comments").insert(buildJsonObject {
                put("id", id); put("post_id", postId); parentId?.let { put("parent_id", it) }
                put("author_id", userId); put("audio_path", path); put("duration_ms", durationMs)
                put("waveform", kotlinx.serialization.json.JsonArray(waveform.map { kotlinx.serialization.json.JsonPrimitive(it) }))
                put("visual_style", "rift"); put("moderation_status", "pending")
            })
        } catch (e: Exception) {
            runCatching { bucket.delete(path) }
            throw e
        }
        logInteraction(userId, postId, "comment")
        return comments(postId).firstOrNull { it.id == id }
            ?: Comment(id, postId, parentId, userId, path, durationMs, waveform, java.time.Instant.now().toString())
    }

    suspend fun deleteComment(comment: Comment) {
        supabase.from("comments").delete { filter { eq("id", comment.id) } }
        runCatching { supabase.storage.from(COMMENT_BUCKET).delete(comment.audioPath) }
    }

    suspend fun commentAudioUrl(path: String): String = supabase.storage.from(COMMENT_BUCKET).createSignedUrl(path, 2.hours)

    // ── follows

    suspend fun isFollowing(me: String, other: String): Boolean =
        supabase.from("follows").select(Columns.list("followee_id")) {
            filter { eq("follower_id", me); eq("followee_id", other) }
        }.decodeList<Map<String, String>>().isNotEmpty()

    suspend fun follow(me: String, other: String) {
        supabase.from("follows").upsert(buildJsonObject { put("follower_id", me); put("followee_id", other) }) { ignoreDuplicates = true }
    }

    suspend fun unfollow(me: String, other: String) {
        supabase.from("follows").delete { filter { eq("follower_id", me); eq("followee_id", other) } }
    }

    suspend fun counts(userId: String): FollowCounts {
        suspend fun count(table: String, column: String) = supabase.from(table).select {
            head = true; count(Count.EXACT); filter { eq(column, userId) }
        }.countOrNull() ?: 0L
        return FollowCounts(
            followers = count("follows", "followee_id"),
            following = count("follows", "follower_id"),
            posts = count("posts", "author_id"),
        )
    }

    // ── blocks

    suspend fun isBlocked(me: String, other: String): Boolean =
        supabase.from("blocks").select(Columns.list("blocked_id")) {
            filter { eq("blocker_id", me); eq("blocked_id", other) }
        }.decodeList<Map<String, String>>().isNotEmpty()

    suspend fun block(me: String, other: String) {
        supabase.from("blocks").upsert(buildJsonObject { put("blocker_id", me); put("blocked_id", other) }) { ignoreDuplicates = true }
    }

    suspend fun unblock(me: String, other: String) {
        supabase.from("blocks").delete { filter { eq("blocker_id", me); eq("blocked_id", other) } }
    }

    suspend fun blockedUsers(me: String): List<ProfileSummary> =
        supabase.from("blocks").select(Columns.raw("blocked_id,profiles!blocks_blocked_id_fkey(id,handle,avatar_url)")) {
            filter { eq("blocker_id", me) }
            order("created_at", Order.DESCENDING)
        }.decodeList<BlockRow>().map { it.profiles ?: ProfileSummary(it.blockedId) }

    @Serializable
    private data class BlockRow(@SerialName("blocked_id") val blockedId: String, val profiles: ProfileSummary? = null)

    // ── reports

    suspend fun report(me: String, target: ReportTarget, targetId: String, reason: ReportReason, details: String?) {
        supabase.from("reports").insert(buildJsonObject {
            put("reporter_id", me); put("target_type", target.key); put("target_id", targetId); put("reason", reason.key)
            details?.trim()?.take(500)?.ifBlank { null }?.let { put("details", it) }
        })
    }

    // ── moderation (community moderators; migration 11)

    suspend fun communityReports(communityId: String): List<ReportedItem> =
        supabase.postgrest.rpc("community_reports", buildJsonObject { put("cid", communityId) }).decodeList()

    /** [remove] = take it down; otherwise keep it (restores it if it was auto-hidden). Closes its reports. */
    suspend fun resolveReports(item: ReportedItem, remove: Boolean) {
        supabase.postgrest.rpc("resolve_reports", buildJsonObject {
            put("target_kind", item.targetType); put("target", item.targetId); put("decision", if (remove) "remove" else "keep")
        })
    }

    suspend fun reportedAudioUrl(item: ReportedItem): String =
        supabase.storage.from(if (item.targetType == "comment") COMMENT_BUCKET else "post-audio").createSignedUrl(item.audioPath, 2.hours)

    // ── feed controls

    /** Strong "less like this" signal; the post also never comes back in For You. */
    suspend fun notInterested(me: String, postId: String) = logInteraction(me, postId, "not_interested")

    suspend fun mutedCommunities(me: String): List<String> =
        supabase.from("user_feed_prefs").select(Columns.list("muted_community_ids")) { filter { eq("user_id", me) } }
            .decodeSingleOrNull<MutedRow>()?.ids ?: emptyList()

    suspend fun setCommunityMuted(me: String, communityId: String, muted: Boolean) {
        val now = mutedCommunities(me).toMutableSet()
        if (muted) now += communityId else now -= communityId
        supabase.from("user_feed_prefs").upsert(buildJsonObject {
            put("user_id", me)
            put("muted_community_ids", kotlinx.serialization.json.JsonArray(now.map { kotlinx.serialization.json.JsonPrimitive(it) }))
        })
    }

    @Serializable private data class MutedRow(@SerialName("muted_community_ids") val ids: List<String> = emptyList())

    private suspend fun logInteraction(me: String, postId: String, event: String) {
        runCatching {
            supabase.from("interactions").insert(buildJsonObject { put("user_id", me); put("post_id", postId); put("event", event) })
        }
    }

    companion object {
        const val COMMENT_BUCKET = "comment-audio"
        const val COMMENT_MAX_MS = 60_000L
        const val COMMENT_MIN_MS = 1_000L
    }
}
