package app.voicespace.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Profile(
    val id: String,
    val handle: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    val bio: String? = null,
    @SerialName("birth_year_verified") val birthYearVerified: Boolean = false,
    @SerialName("onboarding_completed") val onboardingCompleted: Boolean = false,
    @SerialName("created_at") val createdAt: String? = null,
)

@Serializable
data class ProfileSummary(
    val id: String,
    val handle: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
)

@Serializable
data class Community(
    val id: String,
    val name: String,
    val description: String = "",
    val category: String,
    @SerialName("icon_url") val iconUrl: String? = null,
    @SerialName("owner_id") val ownerId: String? = null,
    @SerialName("member_count") val memberCount: Int = 0,
    @SerialName("created_at") val createdAt: String? = null,
)

@Serializable
data class NewCommunity(
    val name: String,
    val description: String,
    val category: String,
    @SerialName("icon_url") val iconUrl: String?,
    @SerialName("owner_id") val ownerId: String,
)

@Serializable
data class MembershipRow(
    @SerialName("community_id") val communityId: String,
    @SerialName("user_id") val userId: String,
    val role: String = "member",
    val banned: Boolean = false,
)

@Serializable
data class MembershipWithCommunity(
    val role: String,
    val banned: Boolean = false,
    val communities: Community,
)

@Serializable
data class MemberWithProfile(
    @SerialName("user_id") val userId: String,
    val role: String,
    val banned: Boolean = false,
    val profiles: ProfileSummary? = null,
)

enum class MemberRole(val key: String) {
    MEMBER("member"), MODERATOR("moderator"), OWNER("owner");

    val canModerate: Boolean get() = this != MEMBER

    companion object {
        fun from(key: String?): MemberRole = entries.firstOrNull { it.key == key } ?: MEMBER
    }
}

/** Must match the check constraint on communities.category. */
enum class Category(val key: String, val label: String) {
    MUSIC("music", "Music"),
    COMEDY("comedy", "Comedy"),
    TECH("tech", "Tech"),
    GAMING("gaming", "Gaming"),
    SPORTS("sports", "Sports"),
    NEWS("news", "News & Politics"),
    SCIENCE("science", "Science"),
    BOOKS("books", "Books"),
    FILM_TV("film_tv", "Film & TV"),
    WELLBEING("wellbeing", "Wellbeing"),
    RELATIONSHIPS("relationships", "Relationships"),
    LEARNING("learning", "Learning"),
    BUSINESS("business", "Business"),
    ART("art", "Art & Design"),
    FOOD("food", "Food"),
    TRAVEL("travel", "Travel"),
    FAITH("faith", "Faith"),
    LOCAL("local", "Local"),
    OTHER("other", "Other");

    companion object {
        fun from(key: String): Category = entries.firstOrNull { it.key == key } ?: OTHER
    }
}

/** A post as the feeds show it: one row of the post_feed view (see migration 06_feeds). */
@Serializable
data class Post(
    val id: String,
    @SerialName("community_id") val communityId: String,
    @SerialName("author_id") val authorId: String,
    val title: String? = null,
    @SerialName("audio_path") val audioPath: String,
    @SerialName("duration_ms") val durationMs: Long,
    val waveform: List<Float> = emptyList(),
    @SerialName("moderation_status") val moderationStatus: String = "ok",
    @SerialName("created_at") val createdAt: String,
    @SerialName("author_handle") val authorHandle: String? = null,
    @SerialName("author_avatar_url") val authorAvatarUrl: String? = null,
    @SerialName("community_name") val communityName: String? = null,
    @SerialName("community_icon_url") val communityIconUrl: String? = null,
    val reactions: Int = 0,
    val comments: Int = 0,
    val effect: String? = null,
    @SerialName("visual_style") val visualStyle: String = "minimal",
    @SerialName("visual_palette") val visualPalette: String = "default",
)

@Serializable
data class NewPost(
    val id: String,
    @SerialName("community_id") val communityId: String,
    @SerialName("author_id") val authorId: String,
    val title: String?,
    @SerialName("audio_path") val audioPath: String,
    @SerialName("duration_ms") val durationMs: Long,
    val waveform: List<Float>,
    val envelope: app.voicespace.audio.VisualEnvelope,
    val effect: String,
    @SerialName("visual_style") val visualStyle: String,
    @SerialName("visual_palette") val visualPalette: String,
    /** pgvector literal, e.g. "[0.1,-0.4,...]"; see SoundFeatures. */
    @SerialName("sound_features") val soundFeatures: String? = null,
)
