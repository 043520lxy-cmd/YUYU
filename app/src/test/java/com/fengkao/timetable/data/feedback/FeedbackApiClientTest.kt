package com.fengkao.timetable.data.feedback

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FeedbackApiClientTest {

    private lateinit var server: MockWebServer
    private lateinit var tempDir: File
    private lateinit var client: FeedbackApiClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        tempDir = Files.createTempDirectory("feedback_test").toFile()
        client = FeedbackApiClient()
    }

    @After
    fun tearDown() {
        server.shutdown()
        tempDir.deleteRecursively()
    }

    @Test
    fun `counts unicode code points accurately for emojis`() {
        // Each emoji is 1 Unicode code point (2 UTF-16 chars)
        val text = "  你好😀🎉  "
        assertEquals(4, FeedbackValidator.trimmedCodePointCount(text))
    }

    @Test
    fun `detects jpeg png webp magic bytes and rejects unknown`() {
        assertEquals(FeedbackImageFormat.JPEG, FeedbackValidator.detectImageFormat(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())))
        assertEquals(
            FeedbackImageFormat.PNG,
            FeedbackValidator.detectImageFormat(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)),
        )
        assertEquals(
            FeedbackImageFormat.WEBP,
            FeedbackValidator.detectImageFormat("RIFF1234WEBP".toByteArray(Charsets.US_ASCII)),
        )
        assertNull(FeedbackValidator.detectImageFormat("NOT_AN_IMAGE".toByteArray(Charsets.US_ASCII)))
    }

    @Test
    fun `submits multipart with exact content length and supports idempotent retry and 409`() = runBlocking {
        val imgFile = File(tempDir, "shot1.png").apply {
            writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x01, 0x02))
        }
        val staged = StagedFeedbackImage(
            id = "img-1",
            file = imgFile,
            format = FeedbackImageFormat.PNG,
            sizeBytes = imgFile.length(),
            width = 100,
            height = 100,
            wasCompressedOrConverted = false,
        )
        val payload = FeedbackPayload(
            requestId = "9f8c7274-7545-442c-93c9-463c4cf486d9",
            content = "打开设置页后出现显示异常",
            type = FeedbackType.BUG,
            contact = null,
            appVersionCode = 1,
            appVersionName = "1.0.0",
            channel = "official",
            androidVersion = null,
            deviceModel = null,
            installationId = null,
        )
        val payloadJson = payload.toJsonString()
        val parsedPayload = JSONObject(payloadJson)
        assertTrue(parsedPayload.isNull("androidVersion"))
        assertTrue(parsedPayload.isNull("deviceModel"))
        assertTrue(parsedPayload.isNull("installationId"))

        val frozen = FrozenFeedbackSubmission(
            requestId = payload.requestId,
            payloadJson = payloadJson,
            attachments = listOf(staged),
        )

        // 1) 201 Created
        server.enqueue(
            MockResponse().setResponseCode(201).setBody(
                """{"code":"OK","message":"success","data":{"receiptNo":"FB-20261210-ABCD","status":"PENDING","submittedAt":"2026-12-10T01:00:00Z"},"traceId":"t1"}""",
            ),
        )
        val first = client.submit(server.url("").toString(), frozen)
        assertTrue(first is FeedbackSubmitResult.Success)
        val receipt1 = (first as FeedbackSubmitResult.Success).receipt
        assertEquals("FB-20261210-ABCD", receipt1.receiptNo)
        assertFalse(receipt1.idempotentReplay)

        val req1 = server.takeRequest()
        assertEquals("/api/app/v1/feedbacks", req1.path)
        val contentLength = req1.getHeader("Content-Length")?.toLongOrNull()
        assertNotNull(contentLength)
        assertTrue(contentLength!! > 0L)
        val bodyStr = req1.body.readUtf8()
        assertTrue(bodyStr.contains("name=\"payload\""))
        assertTrue(bodyStr.contains("name=\"attachments\"; filename=\"shot1.png\""))
        assertTrue(bodyStr.contains("9f8c7274-7545-442c-93c9-463c4cf486d9"))

        // 2) 200 OK idempotent replay
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"code":"OK","message":"success","data":{"receiptNo":"FB-20261210-ABCD","status":"PENDING","submittedAt":"2026-12-10T01:00:00Z"},"traceId":"t2"}""",
            ),
        )
        val replay = client.submit(server.url("").toString(), frozen)
        assertTrue(replay is FeedbackSubmitResult.Success)
        assertTrue((replay as FeedbackSubmitResult.Success).receipt.idempotentReplay)

        // 3) 409 Conflict
        server.enqueue(
            MockResponse().setResponseCode(409).setBody(
                """{"code":"CONFLICT","message":"requestId 冲突","traceId":"t3"}""",
            ),
        )
        val conflict = client.submit(server.url("").toString(), frozen)
        assertTrue(conflict is FeedbackSubmitResult.Conflict409)
    }
}
