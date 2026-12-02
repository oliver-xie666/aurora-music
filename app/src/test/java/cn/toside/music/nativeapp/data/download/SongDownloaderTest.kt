package cn.toside.music.nativeapp.data.download

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.Closeable
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/**
 * 断点续传的协议细节只能靠真实 HTTP 往返验证：
 * 206 要追加、200 要截断重写、长度不足要判中断。
 */
class SongDownloaderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val body = ByteArray(64 * 1024) { (it % 251).toByte() }
    private lateinit var server: StubServer

    @Before
    fun setUp() {
        server = StubServer()
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun tempFile(name: String = "song.part"): File {
        val file = File(tempFolder.root, name)
        file.createNewFile()
        return file
    }

    @Test
    fun downloadsWholeFileWhenServerHasNoRangeSupport() = runBlocking {
        server.handler = {
            StubResponse(code = 200, payload = body, declaredLength = body.size)
        }

        val target = tempFile()
        val result = SongDownloader().download(server.url("/full"), target) { _, _, _ -> }

        assertThat(result.isSuccess).isTrue()
        assertThat(target.readBytes()).isEqualTo(body)
        assertThat(server.lastRange).isNull()
    }

    @Test
    fun resumesFromExistingBytesWhenServerAcceptsRange() = runBlocking {
        val half = body.size / 2
        server.handler = {
            StubResponse(code = 206, payload = body.copyOfRange(half, body.size), declaredLength = body.size - half)
        }

        // 半成品文件模拟上次暂停留下的进度。
        val target = tempFile()
        target.writeBytes(body.copyOfRange(0, half))

        val result = SongDownloader().download(server.url("/range"), target) { _, _, _ -> }

        assertThat(result.isSuccess).isTrue()
        assertThat(server.lastRange).isEqualTo("bytes=$half-")
        assertThat(target.readBytes()).isEqualTo(body)
    }

    @Test
    fun restartsFromScratchWhenServerIgnoresRange() = runBlocking {
        server.handler = {
            StubResponse(code = 200, payload = body, declaredLength = body.size)
        }

        val target = tempFile()
        target.writeBytes(body.copyOfRange(0, body.size / 2))

        val result = SongDownloader().download(server.url("/ignore"), target) { _, _, _ -> }

        assertThat(result.isSuccess).isTrue()
        // 服务端不支持续传时，旧分片必须被丢弃，不能和新内容拼在一起。
        assertThat(target.readBytes()).isEqualTo(body)
    }

    @Test
    fun reportsFailureWhenTransferEndsShort() = runBlocking {
        // 声明完整长度，却只写一半就断开。
        server.handler = {
            StubResponse(code = 200, payload = body.copyOfRange(0, body.size / 2), declaredLength = body.size)
        }

        val target = tempFile()
        val result = SongDownloader().download(server.url("/short"), target) { _, _, _ -> }

        assertThat(result.isFailure).isTrue()
        // 读到一半断开时 OkHttp 可能先抛流异常，两种都算失败，绝不能当完成品。
        val message = result.exceptionOrNull()?.message.orEmpty()
        assertThat(message.contains("下载中断") || message.contains("end of stream")).isTrue()
    }

    @Test
    fun reportsHttpStatusWhenServerRejects() = runBlocking {
        server.handler = { StubResponse(code = 403, payload = ByteArray(0), declaredLength = 0) }

        val target = tempFile()
        val result = SongDownloader().download(server.url("/denied"), target) { _, _, _ -> }

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()?.message).contains("HTTP 403")
    }

    private data class StubResponse(val code: Int, val payload: ByteArray, val declaredLength: Int)

    /** 极简 HTTP/1.1 桩：够 OkHttp 完成一次 GET，不引入额外测试依赖。 */
    private class StubServer : Closeable {
        private val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        private val worker = thread(isDaemon = true, name = "stub-http") {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                client.use { connection ->
                    val reader = connection.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        if (line.startsWith("Range:", ignoreCase = true)) {
                            lastRange = line.substringAfter(':').trim()
                        }
                    }
                    val response = handler()
                    val head = buildString {
                        val reason = when (response.code) {
                            206 -> "Partial Content"
                            403 -> "Forbidden"
                            404 -> "Not Found"
                            else -> "OK"
                        }
                        append("HTTP/1.1 ${response.code} $reason")
                        append("\r\nContent-Type: audio/mpeg\r\n")
                        append("Content-Length: ${response.declaredLength}\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                    connection.getOutputStream().apply {
                        write(head.toByteArray(Charsets.ISO_8859_1))
                        write(response.payload)
                        flush()
                    }
                }
            }
        }

        @Volatile
        var lastRange: String? = null

        @Volatile
        var handler: () -> StubResponse = { StubResponse(404, ByteArray(0), 0) }

        fun url(path: String) = "http://127.0.0.1:${socket.localPort}$path"

        override fun close() {
            runCatching { socket.close() }
            worker.join(1_000)
        }
    }
}
