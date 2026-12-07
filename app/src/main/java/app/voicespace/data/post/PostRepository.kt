package app.voicespace.data.post

import app.voicespace.audio.VisualEnvelope
import app.voicespace.data.NewPost
import app.voicespace.data.Post
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.storage.storage
import io.ktor.http.ContentType
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.hours

enum class FeedSort(val key: String) { NEW("new"), TOP("top") }

/** Which feed to load. */
sealed interface Feed {
    data class Community(val communityId: String, val sort: FeedSort) : Feed
    data class MyCommunities(val sort: FeedSort = FeedSort.NEW) : Feed
    data object Following : Feed
}

@Singleton
class PostRepository @Inject constructor(private val supabase: SupabaseClient) {

    /** One page of a feed. RLS on posts decides visibility; see migration 06_feeds. */
    suspend fun feed(feed: Feed, limit: Int = PAGE_SIZE, offset: Int = 0): List<Post> {
        val (fn, params) = when (feed) {
            is Feed.Community -> "community_posts" to params(limit, offset) {
                put("cid", feed.communityId); put("sort", feed.sort.key)
            }
            is Feed.MyCommunities -> "my_communities_posts" to params(limit, offset) { put("sort", feed.sort.key) }
            Feed.Following -> "following_posts" to params(limit, offset) {}
        }
        return supabase.postgrest.rpc(fn, params).decodeList()
    }

    /**
     * Uploads the encoded clip into the author's folder, then creates the post row.
     * If the insert fails, the uploaded file is removed so no orphan audio is left behind.
     */
    suspend fun publish(
        userId: String,
        communityId: String,
        title: String?,
        audio: ByteArray,
        durationMs: Long,
        waveform: List<Float>,
        envelope: VisualEnvelope,
        effect: String,
        visualStyle: String,
        visualPalette: String,
    ): Post {
        val id = UUID.randomUUID().toString()
        val path = "$userId/$id.m4a"
        val bucket = supabase.storage.from(BUCKET)
        bucket.upload(path, audio) {
            upsert = false
            contentType = ContentType("audio", "mp4")
        }
        try {
            supabase.from("posts").insert(
                NewPost(
                    id, communityId, userId, title?.trim()?.ifBlank { null }, path, durationMs, waveform, envelope,
                    effect, visualStyle, visualPalette,
                ),
            )
        } catch (e: Exception) {
            runCatching { bucket.delete(path) }
            throw e
        }
        return supabase.from("post_feed").select { filter { eq("id", id) } }.decodeSingle()
    }

    /** The loudness/band curve that drives a post's visual; fetched only when it plays. */
    suspend fun envelope(postId: String): VisualEnvelope? =
        supabase.from("posts").select(Columns.list("envelope")) { filter { eq("id", postId) } }
            .decodeSingleOrNull<EnvelopeRow>()?.envelope

    @Serializable
    private data class EnvelopeRow(val envelope: VisualEnvelope? = null)

    suspend fun delete(post: Post) {
        supabase.from("posts").delete { filter { eq("id", post.id) } }
        runCatching { supabase.storage.from(BUCKET).delete(post.audioPath) }
    }

    /** Short-lived link the player streams from; the bucket is private. */
    suspend fun audioUrl(path: String): String = supabase.storage.from(BUCKET).createSignedUrl(path, 2.hours)

    private fun params(limit: Int, offset: Int, extra: JsonObjectBuilder.() -> Unit) = buildJsonObject {
        extra(); put("lim", limit); put("off", offset)
    }

    companion object {
        const val BUCKET = "post-audio"
        const val PAGE_SIZE = 20
        const val TITLE_MAX = 80
        const val MAX_DURATION_MS = 120_000L
        const val MIN_DURATION_MS = 1_000L
    }
}
