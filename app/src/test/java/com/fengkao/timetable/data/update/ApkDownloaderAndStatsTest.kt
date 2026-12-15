package com.fengkao.timetable.data.update

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

class ApkDownloaderAndStatsTest {

    private lateinit var server: MockWebServer
    private lateinit var tempDir: File
    private lateinit var downloader: ApkDownloader

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        tempDir = Files.createTempDirectory("apk_dl_test").toFile()
        downloader = ApkDownloader(tempDir)
    }

    @After
    fun tearDown() {
        server.shutdown()
        tempDir.deleteRecursively()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun releaseFor(bytes: ByteArray, id: String = "1", versionCode: Int = 2): AppReleaseInfo =
        AppReleaseInfo(
            id = id,
            versionCode = versionCode,
            versionName = "1.0.$versionCode",
            releaseNotes = "notes",
            minSdk = 26,
            downloadUrl = "/api/app/v1/releases/$id/apk",
            fileSize = bytes.size.toLong(),
            sha256 = sha256(bytes),
            publishedAt = "2026-12-08T02:00:00Z",
        )

    @Test
    fun `downloads full apk with installation id header and reuses verified local file`() = runBlocking {
        val payload = ByteArray(1024) { (it % 251).toByte() }
        val release = releaseFor(payload)
        val installId = "9f8c7274-7545-442c-93c9-463c4cf486d9"

        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(payload)))

        val first = downloader.download(server.url("").toString(), release, installId)
        assertTrue(first is ApkDownloadOutcome.Success)
        val ok1 = first as ApkDownloadOutcome.Success
        assertFalse(ok1.reusedLocalVerified)
        assertEquals(release.sha256, ok1.sha256)
        assertTrue(ok1.file.exists())

        val req = server.takeRequest()
        assertEquals("/api/app/v1/releases/1/apk", req.path)
        assertEquals(installId, req.getHeader(ApkDownloader.HEADER_INSTALLATION_ID))

        // Second call should reuse locally verified file without hitting the server
        val second = downloader.download(server.url("").toString(), release, installId)
        assertTrue(second is ApkDownloadOutcome.Success)
        assertTrue((second as ApkDownloadOutcome.Success).reusedLocalVerified)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `resumes partial apk via http range with same installation id`() = runBlocking {
        val payload = ByteArray(2048) { (it * 7 % 256).toByte() }
        val release = releaseFor(payload, id = "7", versionCode = 3)
        val installId = "11111111-2222-4333-8444-555555555555"

        val split = 700
        downloader.partApkFile(release).writeBytes(payload.copyOfRange(0, split))

        val remaining = payload.copyOfRange(split, payload.size)
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .addHeader("Content-Range", "bytes $split-${payload.size - 1}/${payload.size}")
                .setBody(Buffer().write(remaining)),
        )

        val outcome = downloader.download(server.url("").toString(), release, installId)
        assertTrue(outcome is ApkDownloadOutcome.Success)
        val req = server.takeRequest()
        assertEquals("bytes=$split-", req.getHeader("Range"))
        assertEquals(installId, req.getHeader(ApkDownloader.HEADER_INSTALLATION_ID))
        assertEquals(payload.size.toLong(), (outcome as ApkDownloadOutcome.Success).file.length())
    }

    @Test
    fun `404 deletes partial file and reports revoked release`() = runBlocking {
        val payload = ByteArray(512) { 1 }
        val release = releaseFor(payload, id = "9", versionCode = 4)
        val partFile = downloader.partApkFile(release)
        partFile.writeBytes(ByteArray(100))

        server.enqueue(MockResponse().setResponseCode(404))
        val outcome = downloader.download(server.url("").toString(), release, "9f8c7274-7545-442c-93c9-463c4cf486d9")
        assertTrue(outcome is ApkDownloadOutcome.ReleaseRevoked404)
        assertFalse(partFile.exists())
    }

    @Test
    fun `sha256 mismatch deletes corrupted file`() = runBlocking {
        val expected = ByteArray(512) { 2 }
        val corrupted = ByteArray(512) { 3 }
        val release = releaseFor(expected, id = "10", versionCode = 5)

        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(corrupted)))
        val outcome = downloader.download(server.url("").toString(), release, "9f8c7274-7545-442c-93c9-463c4cf486d9")
        assertTrue(outcome is ApkDownloadOutcome.ChecksumMismatch)
        assertFalse(downloader.partApkFile(release).exists())
        assertFalse(downloader.finalApkFile(release).exists())
    }

    @Test
    fun `download complete stats client sends content length and handles 200 409 500`() = runBlocking {
        val api = DownloadStatsApiClient()
        val report = PendingDownloadReport(
            apiBase = server.url("").toString(),
            releaseId = "5",
            installationId = "9f8c7274-7545-442c-93c9-463c4cf486d9",
            sha256 = "b".repeat(64),
            fileSize = 123456L,
        )

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"code":"OK","message":"success","data":{"releaseId":"5","status":"COMPLETED","completedAt":"2026-12-09T02:00:00Z"}}""",
            ),
        )
        val ok = api.postDownloadComplete(report)
        assertTrue(ok is DownloadCompleteOutcome.Completed)
        val req = server.takeRequest()
        assertEquals("/api/app/v1/releases/5/download-complete", req.path)
        assertTrue((req.getHeader("Content-Length")?.toLongOrNull() ?: -1L) > 0L)
        val sent = JSONObject(req.body.readUtf8())
        assertEquals(report.installationId, sent.getString("installationId"))
        assertEquals(report.sha256, sent.getString("sha256"))
        assertEquals(report.fileSize, sent.getLong("fileSize"))

        server.enqueue(
            MockResponse().setResponseCode(409).setBody(
                """{"code":"DOWNLOAD_NOT_STARTED","message":"not started"}""",
            ),
        )
        val rejected = api.postDownloadComplete(report)
        assertTrue(rejected is DownloadCompleteOutcome.PermanentRejected)
        assertEquals("DOWNLOAD_NOT_STARTED", (rejected as DownloadCompleteOutcome.PermanentRejected).code)

        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"code":"ERR","message":"boom"}"""))
        val retryable = api.postDownloadComplete(report)
        assertTrue(retryable is DownloadCompleteOutcome.RetryableFailure)
    }
}
