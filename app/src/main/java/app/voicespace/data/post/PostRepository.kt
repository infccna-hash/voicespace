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
    /** Picked for you by the algorithm (migration 09). Paged by excluding what's already loaded. */
    data object ForYou : Feed
    /** Everything one person has posted, newest first. */
    data class User(val userId: String) : Feed
}

/** What a listener did with a post; feeds the For You algorithm. */
enum class ListenEvent(val key: String) { LISTEN("listen"), FINISH("finish"), SKIP("skip"), REPLAY("replay") }

@Singleton
class PostRepository @Inject constructor(private val supabase: SupabaseClient) {

    /** One page of a feed. RLS on posts decides visibility; see migration 06_feeds. */
    suspend fun feed(feed: Feed, limit: Int = PAGE_SIZE, offset: Int = 0, loaded: List<String> = emptyList()): List<Post> {
        if (feed is Feed.User) {
            return supabase.from("post_feed").select {
                filter { eq("author_id", feed.userId) }
                order("created_at", io.github.jan.supabase.postgrest.query.Order.DESCENDING)
                range(offset.toLong(), (offset + limit - 1).toLong())
            }.decodeList()
        }
        val (fn, params) = when (feed) {
            is Feed.User -> error("handled above")
            Feed.ForYou -> "for_you" to buildJsonObject {
                put("lim", limit)
                put("exclude", kotlinx.serialization.json.JsonArray(loaded.map { kotlinx.serialization.json.JsonPrimitive(it) }))
            }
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
        soundFeatures: List<Float>? = null,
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
                    soundFeatures?.let { app.voicespace.audio.SoundFeatures.toVector(it) },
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

    /** Signed links for many clips in one request (for the play queue), keyed by path. */
    suspend fun audioUrls(paths: List<String>): Map<String, String> {
        if (paths.isEmpty()) return emptyMap()
        val base = app.voicespace.core.AppConfig.supabaseUrl.trimEnd('/') + "/storage/v1"
        return supabase.storage.from(BUCKET).createSignedUrls(2.hours, paths)
            .filter { it.error == null }
            .associate { it.path to (if (it.signedURL.startsWith("http")) it.signedURL else base + it.signedURL) }
    }

    /** Fire-and-forget listening signal. */
    suspend fun logListen(userId: String, postId: String, event: ListenEvent, listenMs: Long) {
        supabase.from("interactions").insert(buildJsonObject {
            put("user_id", userId); put("post_id", postId); put("event", event.key); put("listen_ms", listenMs.coerceAtLeast(0))
        })
    }

    /** Whether For You is personalised from listening (user_feed_prefs). Default on. */
    suspend fun personalised(userId: String): Boolean =
        supabase.from("user_feed_prefs").select(Columns.list("personalised")) { filter { eq("user_id", userId) } }
            .decodeSingleOrNull<FeedPrefs>()?.personalised ?: true

    suspend fun setPersonalised(userId: String, on: Boolean) {
        supabase.from("user_feed_prefs").upsert(buildJsonObject { put("user_id", userId); put("personalised", on) })
    }

    @Serializable
    private data class FeedPrefs(val personalised: Boolean = true)

    /** Forget the listening history; For You starts fresh. */
    suspend fun resetRecommendations() {
        supabase.postgrest.rpc("reset_recommendations")
    }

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
