package au.com.shiftyjelly.pocketcasts.repositories.download

import au.com.shiftyjelly.pocketcasts.models.entity.PodcastEpisode
import au.com.shiftyjelly.pocketcasts.repositories.download.EpisodeDownloader.Result
import java.util.Date
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.internal.http2.ErrorCode
import okhttp3.internal.http2.StreamResetException
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Some hosts cancel an HTTP/2 stream part way through an episode file and do it again on every new attempt.
 * They serve the same file over HTTP/1.1 without a problem.
 */
class EpisodeDownloaderHttp2ResetTest {
    @get:Rule
    val tempDir = TemporaryFolder()

    private val server = MockWebServer()

    private val progressCache = DownloadProgressCache()

    private val localhostCertificate = HeldCertificate.Builder()
        .addSubjectAlternativeName("localhost")
        .build()

    private val clientCertificates = HandshakeCertificates.Builder()
        .addTrustedCertificate(localhostCertificate.certificate)
        .build()

    private val httpClient = OkHttpClient.Builder()
        .sslSocketFactory(clientCertificates.sslSocketFactory(), clientCertificates.trustManager)
        .build()

    private val responseProtocols = mutableListOf<Protocol>()

    private val content = Random.nextBytes(64 * 1024)

    private lateinit var episode: PodcastEpisode

    @Before
    fun setUp() {
        val serverCertificates = HandshakeCertificates.Builder()
            .heldCertificate(localhostCertificate)
            .build()
        server.useHttps(serverCertificates.sslSocketFactory())
        server.protocols = listOf(Protocol.HTTP_2, Protocol.HTTP_1_1)
        server.start()
        episode = PodcastEpisode(
            uuid = "episode-uuid",
            downloadUrl = server.url("/episode.mp3").toString(),
            publishedDate = Date(),
        )
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun `download over HTTP 1_1 when the HTTP 2 stream is reset`() {
        val downloadFile = tempDir.newFile("file.mp3")
        server.enqueue(streamResetResponse())
        server.enqueue(fullResponse())

        val result = createDownloader().download(
            episode = episode,
            downloadFile = downloadFile,
            tempFile = tempDir.newFile("file.tmp"),
        )

        assertEquals(Result.Success(downloadFile), result)
        assertArrayEquals(content, downloadFile.readBytes())
        assertEquals(100, progressCache.progressFlow(episode.uuid).value?.percentage)
        assertEquals(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1), responseProtocols)
        assertEquals("HTTP/2", server.takeRequest().version)
        assertEquals("HTTP/1.1", server.takeRequest().version)
    }

    @Test
    fun `report each call when the HTTP 2 stream is reset`() {
        val calls = mutableListOf<Call>()
        server.enqueue(streamResetResponse())
        server.enqueue(fullResponse())

        createDownloader(onCall = calls::add).download(
            episode = episode,
            downloadFile = tempDir.newFile("file.mp3"),
            tempFile = tempDir.newFile("file.tmp"),
        )

        assertEquals(2, calls.size)
        assertEquals(calls[0].request().url, calls[1].request().url)
    }

    @Test
    fun `download over HTTP 1_1 only once`() {
        val downloadFile = tempDir.newFile("file.mp3")
        val tempFile = tempDir.newFile("file.tmp")
        server.enqueue(streamResetResponse())
        server.enqueue(MockResponse(code = 503))

        val result = createDownloader().download(
            episode = episode,
            downloadFile = downloadFile,
            tempFile = tempFile,
        )

        assertEquals(Result.UnsuccessfulHttpCall(503), result)
        assertEquals(2, server.requestCount)
        assertFalse(downloadFile.exists())
        assertFalse(tempFile.exists())
        assertNull(progressCache.progressFlow(episode.uuid).value)
    }

    @Test
    fun `do not download again when the download is cancelled`() {
        var downloadCall: Call? = null
        server.enqueue(slowResponse())
        server.enqueue(fullResponse())

        val result = createDownloader(
            onCall = { call -> downloadCall = call },
            onResponse = { downloadCall?.cancel() },
        ).download(
            episode = episode,
            downloadFile = tempDir.newFile("file.mp3"),
            tempFile = tempDir.newFile("file.tmp"),
        )

        assertTrue(result is Result.ExceptionFailure)
        assertEquals(1, server.requestCount)
    }

    // DownloadEpisodeWorker cancels a call in onCall when the work was stopped before the call existed.
    @Test
    fun `do not download over HTTP 1_1 when that call is cancelled as it is created`() {
        val calls = mutableListOf<Call>()
        val downloadFile = tempDir.newFile("file.mp3")
        server.enqueue(streamResetResponse())
        server.enqueue(fullResponse())

        val result = createDownloader(
            onCall = { call ->
                calls += call
                if (calls.size == 2) {
                    call.cancel()
                }
            },
        ).download(
            episode = episode,
            downloadFile = downloadFile,
            tempFile = tempDir.newFile("file.tmp"),
        )

        assertTrue(result is Result.ExceptionFailure)
        assertEquals(2, calls.size)
        assertEquals(1, server.requestCount)
        assertFalse(downloadFile.exists())
    }

    @Test
    fun `do not download again when the protocol can not be changed`() {
        server.enqueue(streamResetResponse())
        server.enqueue(fullResponse())

        val result = createDownloader(callFactory = { request -> httpClient.newCall(request) }).download(
            episode = episode,
            downloadFile = tempDir.newFile("file.mp3"),
            tempFile = tempDir.newFile("file.tmp"),
        )

        assertTrue((result as Result.ExceptionFailure).throwable is StreamResetException)
        assertEquals(1, server.requestCount)
    }

    private fun createDownloader(
        callFactory: Call.Factory = httpClient,
        onCall: (Call) -> Unit = {},
        onResponse: () -> Unit = {},
    ) = EpisodeDownloader(
        httpClient = { callFactory },
        progressCache = progressCache,
        minContentLength = 10L,
        onCall = onCall,
        onResponse = { response ->
            responseProtocols += response.protocol
            onResponse()
        },
    )

    private fun fullResponse() = MockResponse.Builder()
        .body(Buffer().write(content))
        .build()

    // Takes about a minute to send the file, so a call cancelled when the response starts is always cancelled part way through it.
    private fun slowResponse() = MockResponse.Builder()
        .body(Buffer().write(content))
        .throttleBody(bytesPerPeriod = 1024, period = 1, unit = TimeUnit.SECONDS)
        .build()

    // Sends half of the file and then cancels the stream.
    private fun streamResetResponse() = MockResponse.Builder()
        .body(Buffer().write(content))
        .onResponseBody(SocketEffect.CloseStream(ErrorCode.CANCEL.httpCode))
        .build()
}
