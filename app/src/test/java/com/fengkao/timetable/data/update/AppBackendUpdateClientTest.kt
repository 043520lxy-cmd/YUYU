package com.fengkao.timetable.data.update

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AppBackendUpdateClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: AppBackendUpdateClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = AppBackendUpdateClient()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `parses available release and sends expected query params`() = runBlocking {
        val sha = "a".repeat(64)
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "code": "OK",
                  "message": "success",
                  "data": {
                    "updateAvailable": true,
                    "reason": "UPDATE_AVAILABLE",
                    "forceUpdate": true,
                    "minSupportedVersionCode": 120,
                    "release": {
                      "id": "42",
                      "versionCode": 130,
                      "versionName": "1.3.0",
                      "releaseNotes": "修复问题",
                      "minSdk": 26,
                      "downloadUrl": "/api/app/v1/releases/42/apk",
                      "fileSize": 52428800,
                      "sha256": "$sha",
                      "publishedAt": "2026-12-08T02:00:00Z"
                    }
                  },
                  "traceId": "trace-123"
                }
                """.trimIndent(),
            ),
        )

        val baseUrl = server.url("").toString().trimEnd('/')
        val res = client.check(
            apiBase = baseUrl,
            packageName = "com.fengkao.timetable.xinyu",
            channel = "official",
            versionCode = 100,
            androidSdk = 34,
        )

        val req = server.takeRequest()
        assertEquals("/api/app/v1/versions/check", req.requestUrl?.encodedPath)
        assertEquals("com.fengkao.timetable.xinyu", req.requestUrl?.queryParameter("packageName"))
        assertEquals("official", req.requestUrl?.queryParameter("channel"))
        assertEquals("100", req.requestUrl?.queryParameter("versionCode"))
        assertEquals("34", req.requestUrl?.queryParameter("androidSdk"))

        assertTrue(res is UpdateCheckResult.Available)
        val avail = res as UpdateCheckResult.Available
        assertTrue(avail.forceUpdate)
        assertEquals(120, avail.minSupportedVersionCode)
        assertEquals("42", avail.release.id)
        assertEquals(130, avail.release.versionCode)
        assertEquals("1.3.0", avail.release.versionName)
        assertEquals(52428800L, avail.release.fileSize)
        assertEquals(sha, avail.release.sha256)
        assertEquals(
            "$baseUrl/api/app/v1/releases/42/apk",
            AppBackendConfig.resolveApiUrl(avail.apiBase, avail.release.downloadUrl),
        )
    }

    @Test
    fun `no update response does not fallback to github`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "code": "OK",
                  "message": "success",
                  "data": {
                    "updateAvailable": false,
                    "reason": "SDK_UNSUPPORTED",
                    "forceUpdate": false,
                    "minSupportedVersionCode": 0,
                    "release": null
                  },
                  "traceId": "trace-no"
                }
                """.trimIndent(),
            ),
        )
        var fallbackCalled = false
        val res = client.checkWithFallback(
            apiBase = server.url("").toString(),
            packageName = "com.fengkao.timetable.xinyu",
            channel = "official",
            versionCode = 1,
            versionName = "1.0.0",
            androidSdk = 26,
            githubFallback = {
                fallbackCalled = true
                Result.failure(IllegalStateException("should not be called"))
            },
        )
        assertFalse(fallbackCalled)
        assertTrue(res is UpdateCheckResult.NoUpdate)
        assertEquals(UpdateNoUpdateReason.SDK_UNSUPPORTED, (res as UpdateCheckResult.NoUpdate).reason)
    }

    @Test
    fun `400 and 429 are treated as errors without fallback`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"code":"BAD_REQUEST","message":"包名不匹配"}"""))
        server.enqueue(MockResponse().setResponseCode(429).setBody("""{"code":"RATE_LIMITED","message":"too many"}"""))

        var fallbackCalled = false
        val r400 = client.checkWithFallback(
            apiBase = server.url("").toString(),
            packageName = "com.wrong.pkg",
            channel = "official",
            versionCode = 1,
            versionName = "1.0.0",
            androidSdk = 26,
            githubFallback = { fallbackCalled = true; Result.failure(RuntimeException()) },
        )
        val r429 = client.checkWithFallback(
            apiBase = server.url("").toString(),
            packageName = "com.fengkao.timetable.xinyu",
            channel = "official",
            versionCode = 1,
            versionName = "1.0.0",
            androidSdk = 26,
            githubFallback = { fallbackCalled = true; Result.failure(RuntimeException()) },
        )

        assertFalse(fallbackCalled)
        assertTrue(r400 is UpdateCheckResult.Error && r400.httpStatus == 400 && !r400.allowFallback)
        assertTrue(r429 is UpdateCheckResult.Error && r429.httpStatus == 429 && !r429.allowFallback)
    }

    @Test
    fun `503 falls back to github release`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(503).setBody("""{"code":"NOT_CONFIGURED","message":"not ready"}"""))

        val fakeGithub = UpdateInfo(
            version = "1.2.0",
            title = "余屿 1.2.0",
            notes = "备用更新说明",
            pageUrl = "https://github.com/example/repo/releases",
            apkUrl = "https://github.com/example/repo/releases/download/v1.2.0/app.apk",
            newer = true,
        )
        val res = client.checkWithFallback(
            apiBase = server.url("").toString(),
            packageName = "com.fengkao.timetable.xinyu",
            channel = "official",
            versionCode = 1,
            versionName = "1.0.0",
            androidSdk = 34,
            githubFallback = { Result.success(fakeGithub) },
        )

        assertTrue(res is UpdateCheckResult.FallbackAvailable)
        assertEquals("1.2.0", (res as UpdateCheckResult.FallbackAvailable).github.version)
    }
}
