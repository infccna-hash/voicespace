package app.voicespace.data

import app.voicespace.data.community.CommunityRepository
import app.voicespace.data.profile.ProfileRepository
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Repositories against a mocked HTTP engine: checks the requests we send and how we decode replies. */
class RepositoryTest {

    private val requests = mutableListOf<HttpRequestData>()

    private fun client(body: String, status: HttpStatusCode = HttpStatusCode.OK): SupabaseClient =
        createSupabaseClient("https://test.supabase.co", "test-key") {
            httpEngine = MockEngine { req ->
                requests += req
                respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
            }
            install(Postgrest)
        }

    private val HttpRequestData.decodedQuery: String
        get() = java.net.URLDecoder.decode(url.encodedQuery, "UTF-8")

    private fun HttpRequestData.bodyText(): String =
        (body as? OutgoingContent.ByteArrayContent)?.bytes()?.decodeToString().orEmpty()

    @Test
    fun `search sends name filter, category and popularity order`() = runTest {
        val json = """[{"id":"c1","name":"Indie Music","description":"x","category":"music","member_count":42,"extra":"ignored"}]"""
        val repo = CommunityRepository(client(json))

        val result = repo.search("indie", "music")

        assertEquals(1, result.size)
        assertEquals("Indie Music", result[0].name)
        assertEquals(42, result[0].memberCount)
        val req = requests.single()
        assertEquals("/rest/v1/communities", req.url.encodedPath)
        val q = req.decodedQuery
        assertTrue(q, q.contains("name=ilike.%indie%"))
        assertTrue(q, q.contains("category=eq.music"))
        assertTrue(q, q.contains("order=member_count.desc"))
    }

    @Test
    fun `search strips wildcards and symbols typed by the user`() = runTest {
        val repo = CommunityRepository(client("[]"))
        repo.search("  100%  real\\*  ", null)
        val q = requests.single().decodedQuery
        assertTrue(q, q.contains("name=ilike.%100 real%"))
        assertTrue(q, !q.contains("category="))
    }

    @Test
    fun `search term keeps characters allowed in names`() {
        assertEquals("Rock & Roll", CommunityRepository.searchTerm("Rock & Roll"))
        assertEquals("90's self-care_x", CommunityRepository.searchTerm("90's self-care_x"))
        assertEquals("", CommunityRepository.searchTerm("%%%"))
    }

    @Test
    fun `blank search has no name filter`() = runTest {
        val repo = CommunityRepository(client("[]"))
        repo.search("   ", null)
        assertTrue(!requests.single().decodedQuery.contains("name="))
    }

    @Test
    fun `joined communities embeds community rows and excludes bans`() = runTest {
        val json = """[{"role":"owner","banned":false,"communities":{"id":"c1","name":"Book Club","category":"books"}}]"""
        val repo = CommunityRepository(client(json))
        val list = repo.joinedCommunities("u1")
        assertEquals(listOf("Book Club"), list.map { it.name })
        val q = requests.single().decodedQuery
        assertTrue(q, q.contains("user_id=eq.u1"))
        assertTrue(q, q.contains("banned=eq.false"))
        assertTrue(q, q.contains("communities(*)"))
    }

    @Test
    fun `confirmAge calls the RPC with an ISO date only`() = runTest {
        val repo = ProfileRepository(client(""))
        repo.confirmAge(LocalDate.of(2000, 5, 17))
        val req = requests.single()
        assertEquals(HttpMethod.Post, req.method)
        assertEquals("/rest/v1/rpc/confirm_age", req.url.encodedPath)
        assertEquals("""{"birth_date":"2000-05-17"}""", req.bodyText())
    }

    @Test
    fun `handle is available when only my own row has it`() = runTest {
        assertTrue(ProfileRepository(client("""[{"id":"me"}]""")).isHandleAvailable("sam", "me"))
        requests.clear()
        assertTrue(!ProfileRepository(client("""[{"id":"someone"}]""")).isHandleAvailable("sam", "me"))
        assertTrue(requests.single().decodedQuery.contains("handle=eq.sam"))
    }
}
