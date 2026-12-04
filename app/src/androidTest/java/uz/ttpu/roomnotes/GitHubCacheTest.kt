package uz.ttpu.roomnotes

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import retrofit2.HttpException
import uz.ttpu.roomnotes.data.AppDatabase
import uz.ttpu.roomnotes.data.GitHubApi
import uz.ttpu.roomnotes.data.GitHubUserRepository
import java.io.IOException
import java.util.UUID
import kotlin.test.assertFailsWith

@RunWith(AndroidJUnit4::class)
class GitHubCacheTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "github-test-${UUID.randomUUID()}.db"

    @After fun cleanup() { context.deleteDatabase(name) }

    @Test fun cachesSuccessfulRefreshAndKeepsTheCacheAfterAnHttp404() = runBlocking<Unit> {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(usersResponse())
            server.enqueue(MockResponse().setResponseCode(404))
            openDb().useRoom { database ->
                val repo = GitHubUserRepository(database, GitHubApi.create(server.url("/").toString()))
                assertEquals(emptyList<String>(), repo.users.first().map { it.login })
                repo.refresh()
                assertEquals(listOf("octocat"), repo.users.first().map { it.login })
                val error = assertFailsWith<HttpException> { repo.refresh() }
                assertEquals(404, error.code())
                assertEquals(listOf("octocat"), repo.users.first().map { it.login })
            }
        }
    }

    @Test fun reopenedDatabaseShowsCacheWithTheServerDown() = runBlocking<Unit> {
        val baseUrl = MockWebServer().use { server ->
            server.start()
            server.enqueue(usersResponse())
            val url = server.url("/").toString()
            openDb().useRoom { GitHubUserRepository(it, GitHubApi.create(url)).refresh() }
            url
        }
        openDb().useRoom { database ->
            val repo = GitHubUserRepository(database, GitHubApi.create(baseUrl))
            assertEquals(listOf("octocat"), repo.users.first().map { it.login })
            assertFailsWith<IOException> { repo.refresh() }
            assertEquals(listOf("octocat"), repo.users.first().map { it.login })
        }
    }

    private fun openDb() = Room.databaseBuilder(context, AppDatabase::class.java, name).build()

    private fun usersResponse() = MockResponse()
        .setHeader("Content-Type", "application/json")
        .setBody("""[{"id":42,"login":"octocat","ignored":true}]""")
}
