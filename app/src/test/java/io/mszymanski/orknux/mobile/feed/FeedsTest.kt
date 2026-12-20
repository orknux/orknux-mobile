package io.mszymanski.orknux.mobile.feed

import io.mszymanski.orknux.mobile.core.ApiException
import io.mszymanski.orknux.mobile.core.OrknuxClient
import io.mszymanski.orknux.mobile.core.OrknuxJson
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.Instant

class FeedsTest {
    private val now = Instant.parse("2026-12-07T12:00:00Z")

    @Test
    fun anAgeIsSaidAsTheWebSaysIt() {
        assertEquals("now", Feeds.shortAge("2026-12-07T11:59:40Z", now))
        assertEquals("31min", Feeds.shortAge("2026-12-07T11:29:00Z", now))
        assertEquals("1h", Feeds.shortAge("2026-12-07T10:30:00Z", now))
        assertEquals("3d", Feeds.shortAge("2026-12-04T12:00:00Z", now))
        assertEquals("2mo", Feeds.shortAge("2026-10-01T12:00:00Z", now))
        assertEquals("", Feeds.shortAge("not a date", now))
    }

    @Test
    fun aFeedsLineIsPlainText() {
        assertEquals("Fish & chips <3 again", Feeds.plain("<p>Fish &amp; chips &lt;3</p>\n  <b>again</b>"))
        assertEquals("", Feeds.plain(null))
    }

    @Test
    fun answerersAreAgentsThenModelsKeyedAsTheServerTakesThem() {
        val found = Feeds.answerers(listOf("4" to "Reader"), listOf("7" to "Flash"))
        assertEquals(listOf("agent:4", "model:7"), found.map { it.key })
        assertTrue(found.first().agent)
    }

    @Test
    fun theDefaultCadenceSaysWhatItIsHere() {
        val source = FeedSource(id = "1", defaultUpdateMinutes = 30)
        assertEquals("Default (every 30 min)", Feeds.cadence(source))
        assertEquals("Hourly", Feeds.cadence(source.copy(updateEvery = FeedUpdateEvery.HOUR)))
        assertEquals("1 h", Feeds.minutesSaid(60))
    }

    @Test
    fun aSummaryIsWrittenInThePhonesLanguageWhereOrknuxSpeaksIt() {
        assertEquals("pl", Feeds.language("pl-PL"))
        assertEquals("en", Feeds.language("de-DE"))
    }

    @Test
    fun aRedditEntryOpensOnItsThread() {
        assertEquals("https://reddit.com/r/x/1", FeedItem("1", link = "https://a.b", discussionUrl = "https://reddit.com/r/x/1").original)
        assertEquals("https://a.b", FeedItem("1", link = "https://a.b").original)
    }

    @Test
    fun aPageAsksForTheSourceAndLeavesAnEmptySearchOut() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(
                MockResponse.Builder().body(
                    """{"data":{"feedItems":{"items":[{"id":"9","sourceId":"2","sourceName":"Blog","title":"Hello","publishedAt":"2026-12-07T10:00:00Z","read":false,"bookmarked":true,"futureField":1}],"page":0,"size":50,"hasMore":true}}}""",
                ).build(),
            )
            val api = FeedApi(OrknuxClient(server.url("/").toString().trimEnd('/'), null, okhttp3.CookieJar.NO_COOKIES))
            val page = api.items("1", "2", 0, "  ")
            assertEquals("Hello", page.items.single().title)
            assertTrue(page.items.single().bookmarked)
            assertTrue(page.hasMore)
            val sent = OrknuxJson.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject["variables"]!!.jsonObject
            assertEquals("2", sent["s"]!!.jsonPrimitive.content)
            assertEquals(JsonNull, sent["q"])
            assertEquals(FEED_PAGE, sent["n"]!!.jsonPrimitive.content.toInt())
        }
    }

    /** A server from before feeds says so in GraphQL's words; the tab says it in its own. */
    @Test
    fun aServerWithoutFeedsIsToldApart() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(
                MockResponse.Builder().body(
                    """{"errors":[{"message":"Validation error (FieldUndefined@[feedSources]) : Field 'feedSources' in type 'Query' is undefined"}]}""",
                ).build(),
            )
            val api = FeedApi(OrknuxClient(server.url("/").toString().trimEnd('/'), null, okhttp3.CookieJar.NO_COOKIES))
            try {
                api.sources("1")
                fail("expected a refusal")
            } catch (refused: ApiException) {
                assertEquals(Feeds.NOT_ON_SERVER, refused.message)
            }
        }
        assertFalse(Feeds.unknownToServer("The feed could not be read: 404"))
    }

    @Test
    fun addressesAreComparedAsTheWebComparesThem() {
        assertEquals(Feeds.sameAddress("https://www.Blog.Example.com/Feed/"), Feeds.sameAddress("blog.example.com/Feed"))
        assertFalse(Feeds.sameAddress("blog.example.com/Feed") == Feeds.sameAddress("blog.example.com/feed"))
    }

    @Test
    fun aRecommendationSaysWhatLedToIt() {
        assertEquals("Because you read A", Feeds.becauseSaid(listOf("A")))
        assertEquals("Because you read A and B", Feeds.becauseSaid(listOf("A", "B")))
        assertEquals("Because you read A, B and 2 more", Feeds.becauseSaid(listOf("A", "B", "C", "D")))
        assertEquals("", Feeds.becauseSaid(emptyList()))
    }

    /** A server from before recommendations, or one that cannot reach the directory, suggests nothing rather than failing. */
    @Test
    fun recommendationsAreReadAndAFailureIsNone() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(
                MockResponse.Builder().body(
                    """{"data":{"feedRecommendations":[{"title":"Ledger notes","url":"https://l.example/feed","description":null,"language":"en","category":"Finance","because":["Payments weekly"]}]}}""",
                ).build(),
            )
            server.enqueue(
                MockResponse.Builder().body("""{"errors":[{"message":"Field 'feedRecommendations' in type 'Query' is undefined"}]}""").build(),
            )
            val api = FeedApi(OrknuxClient(server.url("/").toString().trimEnd('/'), null, okhttp3.CookieJar.NO_COOKIES))
            val found = api.recommendations("1", 50)
            assertEquals(listOf("Payments weekly"), found.single().because)
            val sent = OrknuxJson.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject["variables"]!!.jsonObject
            assertEquals(50, sent["n"]!!.jsonPrimitive.content.toInt())
            assertTrue(api.recommendations("1", 50).isEmpty())
        }
    }

    @Test
    fun noKeptSummaryIsNull() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().body("""{"data":{"feedSummary":null}}""").build())
            server.enqueue(MockResponse.Builder().body("""{"data":{"feedSummary":"The gist."}}""").build())
            val api = FeedApi(OrknuxClient(server.url("/").toString().trimEnd('/'), null, okhttp3.CookieJar.NO_COOKIES))
            assertNull(api.keptSummary("9", "model:7", "en", FeedSummaryDepth.BRIEF))
            assertEquals("The gist.", api.keptSummary("9", "model:7", "en", FeedSummaryDepth.GIST))
            server.takeRequest()
            val sent = OrknuxJson.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject["variables"]!!.jsonObject
            assertEquals("GIST", sent["d"]!!.jsonPrimitive.content)
        }
    }

    @Test
    fun aSourceSaysWhatItReads() {
        fun said(json: String) = Feeds.reads(OrknuxJson.decodeFromString(FeedSource.serializer(), json))
        assertEquals("#rust on mastodon.social", said("""{"id":"1","kind":"MASTODON","mastodon":{"instance":"https://mastodon.social","timeline":"TAG","target":"rust"}}"""))
        assertEquals("@ana@example.org on mastodon.social", said("""{"id":"1","kind":"MASTODON","mastodon":{"instance":"https://mastodon.social/","timeline":"ACCOUNT","target":"ana@example.org"}}"""))
        assertEquals("Local timeline on pixelfed.social", said("""{"id":"1","kind":"PIXELFED","pixelfed":{"instance":"https://pixelfed.social","timeline":"LOCAL"}}"""))
        assertEquals("technology on lemmy.world", said("""{"id":"1","kind":"LEMMY","lemmy":{"instance":"https://lemmy.world","community":"technology","reads":"COMMUNITY"}}"""))
        assertEquals("All on piefed.social", said("""{"id":"1","kind":"PIEFED","piefed":{"instance":"https://piefed.social","community":"","reads":"ALL"}}"""))
        assertEquals("Trending videos on framatube.org", said("""{"id":"1","kind":"PEERTUBE","peertube":{"instance":"https://framatube.org","listing":"TRENDING"}}"""))
        assertEquals("Reddit, no longer read", said("""{"id":"1","kind":"REDDIT"}"""))
        assertEquals("https://blog.example/feed", said("""{"id":"1","kind":"RSS","url":"https://blog.example/feed"}"""))
    }

    @Test
    fun aKindFromANewerServerIsNotTakenForRss() {
        val source = OrknuxJson.decodeFromString(FeedSource.serializer(), """{"id":"1","kind":"BLUESKY","url":"at://x","canEdit":false,"owner":"ana"}""")
        assertEquals(FeedSourceKind.OTHER, source.kind)
        assertFalse(source.canEdit)
        assertTrue(OrknuxJson.decodeFromString(FeedSource.serializer(), """{"id":"1","kind":"RSS"}""").canEdit)
    }

    @Test
    fun onlyTheFieldsOf158AreTakenForAnOlderServer() {
        assertTrue(Feeds.olderServer("Validation error (FieldUndefined@[feedSources/canEdit]) : Field 'canEdit' in type 'FeedSource' is undefined"))
        assertTrue(Feeds.olderServer("Field 'sensitive' in type 'FeedItem' is undefined"))
        assertFalse(Feeds.olderServer("Field 'feedSources' in type 'Query' is undefined"))
        assertFalse(Feeds.olderServer("Not allowed"))
    }

    @Test
    fun anOlderServerIsAskedAgainWithTheFieldsItKnowsAndThenOnlyThose() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(
                MockResponse.Builder()
                    .body("""{"errors":[{"message":"Validation error (FieldUndefined@[feedSources/canEdit]) : Field 'canEdit' in type 'FeedSource' is undefined"}]}""")
                    .build(),
            )
            server.enqueue(MockResponse.Builder().body("""{"data":{"feedSources":[{"id":"3","kind":"RSS","name":"Blog"}]}}""").build())
            server.enqueue(MockResponse.Builder().body("""{"data":{"feedSources":[]}}""").build())
            val api = FeedApi(OrknuxClient(server.url("/").toString().trimEnd('/'), null, okhttp3.CookieJar.NO_COOKIES))
            assertEquals("Blog", api.sources("1").single().name)
            assertTrue(api.sources("1").isEmpty())
            fun asked() = OrknuxJson.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject["query"]!!.jsonPrimitive.content
            assertTrue("canEdit" in asked())
            assertFalse("canEdit" in asked())
            assertFalse("canEdit" in asked())
        }
    }
}
