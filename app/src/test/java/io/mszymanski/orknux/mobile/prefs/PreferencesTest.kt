package io.mszymanski.orknux.mobile.prefs

import io.mszymanski.orknux.mobile.core.OrknuxClient
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PreferencesTest {
    @Test
    fun `a password change says what is missing, as the web does`() {
        assertNull(Preferences.passwordMissing("old one", "a long new one", "a long new one"))
        assertEquals(
            "Still needed: your current password, a new password of at least 12 characters.",
            Preferences.passwordMissing("", "short", "short"),
        )
        assertEquals("Still needed: the new password typed the same twice.", Preferences.passwordMissing("old", "a long new one", "a long new 0ne"))
    }

    @Test
    fun `a token says what it may do and where`() {
        assertEquals("Read and write", Preferences.access(UserToken()))
        assertEquals("Read-only · 1 workspace", Preferences.access(UserToken(readOnly = true, workspaces = listOf("1"))))
        assertEquals("Custom: 3 tools · 2 workspaces", Preferences.access(UserToken(tools = listOf("a", "b", "c"), workspaces = listOf("1", "2"))))
    }

    @Test
    fun `zones put the device's own first, then the rest in order`() {
        val zones = Preferences.zones("Europe/Warsaw")
        assertEquals("Europe/Warsaw", zones.first())
        assertEquals(zones.drop(1).sorted(), zones.drop(1))
        assertTrue("America/New_York" in zones)
        assertFalse(zones.any { it.startsWith("Etc/") })
    }

    @Test
    fun `the session says the settings, and a setter answers with them`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse.Builder().body("""{"username":"alice","admin":true,"groupChatsShown":7,"timeZone":"Europe/Warsaw","passwordChangeable":true}""").build())
            server.enqueue(MockResponse.Builder().body("""{"data":{"setMyTimeZone":{"email":"a@x","emailNotifications":false,"timeZone":null}}}""").build())
            server.start()
            val api = PreferencesApi(OrknuxClient(server.url("/").toString().trimEnd('/'), null, okhttp3.CookieJar.NO_COOKIES))

            val me = api.me()
            assertTrue(me.admin)
            assertEquals(7, me.groupChatsShown)
            assertTrue(me.chatCostShown)
            val now = api.setTimeZone(me, null)
            assertNull(now.timeZone)
            assertFalse(now.emailNotifications)
            // What the setter does not answer stays as it was.
            assertEquals(7, now.groupChatsShown)

            server.takeRequest()
            val sent = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
            assertTrue(sent["query"]!!.jsonPrimitive.content.contains("setMyTimeZone(timeZone: \$z)"))
            assertEquals("null", sent["variables"]!!.jsonObject["z"].toString())
        }
    }
}
