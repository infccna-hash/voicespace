package app.voicespace.data.community

import app.voicespace.data.Community
import app.voicespace.data.MemberWithProfile
import app.voicespace.data.MembershipRow
import app.voicespace.data.MembershipWithCommunity
import app.voicespace.data.NewCommunity
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CommunityRepository @Inject constructor(private val supabase: SupabaseClient) {

    /** Browse/search. Blank query + null category returns the most popular communities. */
    suspend fun search(query: String, category: String?, limit: Long = 50): List<Community> =
        supabase.from("communities").select {
            filter {
                val q = searchTerm(query)
                if (q.isNotEmpty()) ilike("name", "%$q%")
                if (category != null) eq("category", category)
            }
            order("member_count", Order.DESCENDING)
            limit(limit)
        }.decodeList()

    suspend fun get(id: String): Community? =
        supabase.from("communities").select { filter { eq("id", id) } }.decodeSingleOrNull()

    suspend fun myMembership(communityId: String, userId: String): MembershipRow? =
        supabase.from("community_members").select {
            filter { eq("community_id", communityId); eq("user_id", userId) }
        }.decodeSingleOrNull()

    suspend fun joinedCommunities(userId: String): List<Community> =
        supabase.from("community_members").select(Columns.raw("role, banned, communities(*)")) {
            filter { eq("user_id", userId); eq("banned", false) }
        }.decodeList<MembershipWithCommunity>().map { it.communities }

    suspend fun join(communityId: String, userId: String) {
        supabase.from("community_members").upsert(
            MembershipRow(communityId = communityId, userId = userId),
        ) { ignoreDuplicates = true }
    }

    suspend fun joinAll(communityIds: Collection<String>, userId: String) {
        if (communityIds.isEmpty()) return
        supabase.from("community_members").upsert(
            communityIds.map { MembershipRow(communityId = it, userId = userId) },
        ) { ignoreDuplicates = true }
    }

    suspend fun leave(communityId: String, userId: String) {
        supabase.from("community_members").delete {
            filter { eq("community_id", communityId); eq("user_id", userId) }
        }
    }

    suspend fun create(community: NewCommunity): Community =
        supabase.from("communities").insert(community) { select() }.decodeSingle()

    suspend fun members(communityId: String, limit: Long = 200): List<MemberWithProfile> =
        supabase.from("community_members").select(Columns.raw("user_id, role, banned, profiles(id, handle, avatar_url)")) {
            filter { eq("community_id", communityId) }
            order("joined_at", Order.ASCENDING)
            limit(limit)
        }.decodeList()

    suspend fun setBanned(communityId: String, userId: String, banned: Boolean) {
        supabase.postgrest.rpc("set_member_banned", buildJsonObject {
            put("cid", communityId); put("target", userId); put("is_banned", banned)
        })
    }

    suspend fun setRole(communityId: String, userId: String, role: String) {
        supabase.postgrest.rpc("set_member_role", buildJsonObject {
            put("cid", communityId); put("target", userId); put("new_role", role)
        })
    }

    companion object {
        /**
         * Keeps only characters a community name can contain (see the check constraint), so
         * LIKE wildcards and backslashes never reach the query. We don't escape instead because
         * supabase-kt escapes backslashes itself, which would double them. `_` stays: as a
         * single-character wildcard it still matches a literal underscore.
         */
        fun searchTerm(query: String): String =
            query.filter { it.isLetterOrDigit() || it in " _&'-" }.trim().replace(Regex(" +"), " ")
    }
}
