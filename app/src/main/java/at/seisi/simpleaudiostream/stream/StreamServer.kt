package at.seisi.simpleaudiostream.stream

import at.seisi.simpleaudiostream.log.AppLog
import java.io.IOException
import java.io.InputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Tiny HTTP server that serves the live capture as an endless WAV stream at [PATH].
 * Every open connection gets the stream: Sonos sometimes opens two connections a few ms apart and
 * keeps whichever it likes, so we must not guess. Connections it doesn't want are closed by Sonos.
 */
class StreamServer(private val token: String) {
    private val serverSocket = ServerSocket(0)
    private val listeners = CopyOnWriteArrayList<Listener>()

    val port: Int get() = serverSocket.localPort

    fun start() {
        thread(name = "stream-accept", isDaemon = true) {
            while (!serverSocket.isClosed) {
                val socket = try {
                    serverSocket.accept()
                } catch (e: IOException) {
                    break
                }
                thread(name = "stream-client", isDaemon = true) { handle(socket) }
            }
        }
    }

    /** Called from the capture thread with each chunk of PCM. */
    fun push(chunk: ByteArray) {
        for (l in listeners) l.offer(chunk)
    }

    /** How many speaker connections are currently pulling the stream. */
    fun listenerCount(): Int = listeners.size

    fun stop() {
        runCatching { serverSocket.close() }
        listeners.forEach { it.close() }
        listeners.clear()
    }

    private fun handle(socket: Socket) {
        socket.use {
            try {
                socket.soTimeout = 5000
                val request = readRequest(socket.getInputStream()) ?: return
                AppLog.i(TAG, "${socket.inetAddress.hostAddress}: ${request.method} ${request.path}")
                val out = socket.getOutputStream()
                when {
                    request.path != PATH -> {
                        out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                        return
                    }
                    // Only the speaker we handed the URL to may listen: without the
                    // per-session token, anyone on the LAN could pull the phone's audio.
                    !isAuthorized(request.query, token) -> {
                        out.write("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                        return
                    }
                    request.method == "HEAD" -> {
                        out.write(responseHeaders().toByteArray())
                        return
                    }
                    request.method != "GET" -> {
                        out.write("HTTP/1.1 405 Method Not Allowed\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                        return
                    }
                }
                socket.soTimeout = 0
                // Let Nagle coalesce writes into full packets; with 100 ms chunks the
                // added delay is negligible and Wi-Fi airtime drops.
                socket.tcpNoDelay = false
                socket.keepAlive = true
                // ~1.4 s of audio in the kernel send buffer absorbs Wi-Fi stalls
                // before our queue has to drop anything.
                runCatching { socket.sendBufferSize = SEND_BUFFER_BYTES }
                val current = Listener(socket)
                listeners += current
                // Safety net against connections that are left open but never read.
                while (listeners.size > MAX_LISTENERS) listeners.removeAt(0).close()

                out.write(responseHeaders().toByteArray())
                out.write(WavFormat.streamingHeader())
                out.flush()
                current.pump()
                AppLog.i(TAG, "Stream to ${socket.inetAddress.hostAddress} ended")
            } catch (e: IOException) {
                AppLog.i(TAG, "client disconnected: ${e.message}")
            }
        }
    }

    private inner class Listener(private val socket: Socket) {
        private val queue = ArrayBlockingQueue<ByteArray>(QUEUE_CHUNKS)
        @Volatile private var closed = false

        fun offer(chunk: ByteArray) {
            // If the speaker reads too slowly, drop the oldest audio instead of growing latency.
            while (!queue.offer(chunk)) queue.poll()
        }

        fun pump() {
            val out = java.io.BufferedOutputStream(socket.getOutputStream(), SEND_BUFFER_BYTES / 4)
            // Prebuffer: send a second of silence up front so the speaker's jitter
            // buffer starts full; later Wi-Fi stalls eat into that headroom instead
            // of causing a dropout. Costs ~1 s of extra latency, fine for music.
            val prebuffer = ByteArray(WavFormat.BYTES_PER_SECOND * PREBUFFER_MS / 1000)
            out.write(prebuffer)
            out.flush()
            var sent = prebuffer.size.toLong()
            val start = System.nanoTime() - PREBUFFER_MS * 1_000_000L
            try {
                while (!closed) {
                    val chunk = queue.poll(SILENCE_AFTER_MS, TimeUnit.MILLISECONDS)
                    if (chunk != null) {
                        out.write(chunk)
                        out.flush()
                        sent += chunk.size
                        continue
                    }
                    val due = silenceDue(System.nanoTime() - start, sent)
                    if (due > 0) {
                        out.write(ByteArray(due))
                        out.flush()
                        sent += due
                    }
                }
            } finally {
                listeners.remove(this)
            }
        }

        fun close() {
            closed = true
            runCatching { socket.close() }
        }
    }

    data class Request(val method: String, val path: String, val query: String? = null)

    companion object {
        private const val TAG = "StreamServer"
        const val PATH = "/stream.wav"
        private const val QUEUE_CHUNKS = 40 // 4 s at 100 ms per chunk
        private const val MAX_LISTENERS = 4
        private const val SILENCE_AFTER_MS = 200L
        private const val PREBUFFER_MS = 1000
        private const val SEND_BUFFER_BYTES = 256 * 1024
        private const val HOLD_MAX_MS = 5000
        private const val SILENCE_PEAK = 64 // ~-54 dBFS

        /** Bytes of silence needed to bring the stream back up to real time (frame-aligned, never negative). */
        /** True when every sample in the chunk is below the silence threshold. */
        fun isSilent(chunk: ByteArray): Boolean {
            var i = 0
            while (i + 1 < chunk.size) {
                val sample = (chunk[i].toInt() and 0xFF) or (chunk[i + 1].toInt() shl 8)
                if (sample > SILENCE_PEAK || sample < -SILENCE_PEAK) return false
                i += 2
            }
            return true
        }

        fun silenceDue(elapsedNanos: Long, sentBytes: Long): Int {
            val expected = elapsedNanos * WavFormat.BYTES_PER_SECOND / 1_000_000_000L
            val due = expected - sentBytes
            if (due <= 0) return 0
            return (minOf(due, WavFormat.BYTES_PER_SECOND.toLong()) / WavFormat.BYTES_PER_FRAME * WavFormat.BYTES_PER_FRAME).toInt()
        }

        fun responseHeaders(): String =
            "HTTP/1.1 200 OK\r\n" +
                "Content-Type: ${WavFormat.MIME_TYPE}\r\n" +
                "Cache-Control: no-cache\r\n" +
                "Accept-Ranges: none\r\n" +
                "Connection: close\r\n" +
                "transferMode.dlna.org: Streaming\r\n" +
                "contentFeatures.dlna.org: DLNA.ORG_OP=00;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000\r\n" +
                "Server: SpeakerCast\r\n\r\n"

        /** Reads the request line and headers; returns null on a malformed or oversized request. */
        fun readRequest(input: InputStream): Request? {
            val bytes = StringBuilder()
            while (!bytes.endsWith("\r\n\r\n") && !bytes.endsWith("\n\n")) {
                val b = input.read()
                if (b < 0 || bytes.length > 8192) return null
                bytes.append(b.toChar())
            }
            return parseRequestLine(bytes.lineSequence().first())
        }

        fun parseRequestLine(line: String): Request? {
            val parts = line.trim().split(' ')
            if (parts.size < 2) return null
            return Request(
                parts[0].uppercase(),
                parts[1].substringBefore('?'),
                parts[1].substringAfter('?', "").ifEmpty { null },
            )
        }

        fun isAuthorized(query: String?, token: String): Boolean =
            query?.split('&')?.any { it == "token=$token" } == true
    }
}
