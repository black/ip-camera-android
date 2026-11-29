package com.example.ipcamera.stream

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * A tiny HTTP server that streams JPEG frames as MJPEG (multipart/x-mixed-replace),
 * which every modern browser can display in a plain <img> tag.
 *
 * Endpoints:
 *  - `/`         HTML viewer page
 *  - `/stream`   MJPEG stream
 *  - `/snapshot` single JPEG frame
 */
class MjpegServer(private val port: Int = DEFAULT_PORT) {

    private var serverSocket: ServerSocket? = null
    private var executor: ExecutorService? = null

    private val frameLock = ReentrantLock()
    private val frameAvailable = frameLock.newCondition()
    private var latestFrame: ByteArray? = null
    private var frameId = 0L

    private val _clientCount = MutableStateFlow(0)
    /** Number of browsers currently connected (streaming or waiting for a snapshot). */
    val clientCount: StateFlow<Int> = _clientCount.asStateFlow()

    /** True when somebody is waiting for frames, so the camera side can skip JPEG encoding otherwise. */
    val hasClients: Boolean get() = _clientCount.value > 0

    @Volatile
    var isRunning = false
        private set

    fun start() {
        if (isRunning) return
        val socket = ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress(port))
        }
        serverSocket = socket
        val pool = Executors.newCachedThreadPool()
        executor = pool
        isRunning = true
        pool.execute { acceptLoop(socket, pool) }
        Log.i(TAG, "MJPEG server listening on port $port")
    }

    fun stop() {
        isRunning = false
        try {
            serverSocket?.close()
        } catch (_: IOException) {
        }
        serverSocket = null
        // Wake any client threads waiting for a frame so they can exit.
        frameLock.withLock { frameAvailable.signalAll() }
        executor?.shutdownNow()
        executor = null
        frameLock.withLock { latestFrame = null }
    }

    /** Publishes a new JPEG frame to all connected clients. */
    fun pushFrame(jpeg: ByteArray) {
        frameLock.withLock {
            latestFrame = jpeg
            frameId++
            frameAvailable.signalAll()
        }
    }

    private fun acceptLoop(socket: ServerSocket, pool: ExecutorService) {
        while (isRunning) {
            try {
                val client = socket.accept()
                pool.execute { handleClient(client) }
            } catch (e: SocketException) {
                break // socket closed by stop()
            } catch (e: Exception) {
                Log.w(TAG, "accept failed", e)
            }
        }
    }

    private fun handleClient(client: Socket) {
        client.use { socket ->
            try {
                socket.tcpNoDelay = true
                socket.soTimeout = 10_000
                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                val requestLine = reader.readLine() ?: return
                // Drain headers; we don't need them.
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                }
                socket.soTimeout = 0

                val parts = requestLine.split(" ")
                val path = parts.getOrNull(1)?.substringBefore('?') ?: "/"
                val out = socket.getOutputStream()
                when (path) {
                    "/", "/index.html" -> serveIndex(out)
                    "/stream", "/video", "/mjpeg" -> serveStream(out)
                    "/snapshot", "/shot.jpg" -> serveSnapshot(out)
                    else -> serveNotFound(out)
                }
            } catch (_: IOException) {
                // Client disconnected – normal for streams.
            } catch (_: InterruptedException) {
                // Server stopping.
            }
        }
    }

    private fun serveIndex(out: OutputStream) {
        val body = INDEX_HTML.toByteArray(Charsets.UTF_8)
        out.write(
            ("HTTP/1.1 200 OK\r\n" +
                "Content-Type: text/html; charset=utf-8\r\n" +
                "Content-Length: ${body.size}\r\n" +
                "Cache-Control: no-cache\r\n" +
                "Connection: close\r\n\r\n").toByteArray()
        )
        out.write(body)
        out.flush()
    }

    private fun serveStream(out: OutputStream) {
        out.write(
            ("HTTP/1.1 200 OK\r\n" +
                "Content-Type: multipart/x-mixed-replace; boundary=$BOUNDARY\r\n" +
                "Cache-Control: no-cache, no-store, must-revalidate\r\n" +
                "Pragma: no-cache\r\n" +
                "Connection: close\r\n\r\n").toByteArray()
        )
        out.flush()

        _clientCount.update(+1)
        try {
            var lastSent = -1L
            while (isRunning && !Thread.currentThread().isInterrupted) {
                val frame = awaitFrame(lastSent) ?: continue
                lastSent = frame.first
                val jpeg = frame.second
                out.write(
                    ("--$BOUNDARY\r\n" +
                        "Content-Type: image/jpeg\r\n" +
                        "Content-Length: ${jpeg.size}\r\n\r\n").toByteArray()
                )
                out.write(jpeg)
                out.write("\r\n".toByteArray())
                out.flush()
            }
        } finally {
            _clientCount.update(-1)
        }
    }

    private fun serveSnapshot(out: OutputStream) {
        _clientCount.update(+1)
        val jpeg = try {
            // Wait (briefly) for a fresh frame, since encoding only runs while clients exist.
            awaitFrame(frameLock.withLock { frameId }, timeoutMs = 3_000)?.second
                ?: frameLock.withLock { latestFrame }
        } finally {
            _clientCount.update(-1)
        }
        if (jpeg == null) {
            val msg = "Camera not ready".toByteArray()
            out.write(
                ("HTTP/1.1 503 Service Unavailable\r\nContent-Type: text/plain\r\n" +
                    "Content-Length: ${msg.size}\r\nConnection: close\r\n\r\n").toByteArray()
            )
            out.write(msg)
        } else {
            out.write(
                ("HTTP/1.1 200 OK\r\nContent-Type: image/jpeg\r\n" +
                    "Content-Length: ${jpeg.size}\r\nCache-Control: no-cache\r\n" +
                    "Connection: close\r\n\r\n").toByteArray()
            )
            out.write(jpeg)
        }
        out.flush()
    }

    private fun serveNotFound(out: OutputStream) {
        val msg = "Not found".toByteArray()
        out.write(
            ("HTTP/1.1 404 Not Found\r\nContent-Type: text/plain\r\n" +
                "Content-Length: ${msg.size}\r\nConnection: close\r\n\r\n").toByteArray()
        )
        out.write(msg)
        out.flush()
    }

    /** Blocks until a frame newer than [lastId] exists. Returns null on timeout/stop. */
    private fun awaitFrame(lastId: Long, timeoutMs: Long = 1_000): Pair<Long, ByteArray>? =
        frameLock.withLock {
            var remaining = TimeUnit.MILLISECONDS.toNanos(timeoutMs)
            while (isRunning && (frameId <= lastId || latestFrame == null)) {
                if (remaining <= 0L) return null
                remaining = frameAvailable.awaitNanos(remaining)
            }
            val frame = latestFrame ?: return null
            if (!isRunning) null else frameId to frame
        }

    private fun MutableStateFlow<Int>.update(delta: Int) {
        while (true) {
            val current = value
            if (compareAndSet(current, current + delta)) return
        }
    }

    companion object {
        const val DEFAULT_PORT = 8080
        private const val TAG = "MjpegServer"
        private const val BOUNDARY = "ipcamframe"

        private val INDEX_HTML = """
            <!doctype html>
            <html lang="en">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1">
              <title>IP Camera</title>
              <style>
                :root { color-scheme: dark; }
                html, body { margin: 0; height: 100%; background: #0b0b0c; color: #e8e8ea;
                  font-family: system-ui, -apple-system, Segoe UI, Roboto, sans-serif; }
                .wrap { display: flex; flex-direction: column; height: 100%; }
                header { display: flex; align-items: center; gap: 12px; padding: 10px 16px;
                  border-bottom: 1px solid #222; }
                .dot { width: 10px; height: 10px; border-radius: 50%; background: #e5484d;
                  box-shadow: 0 0 8px #e5484d; }
                h1 { font-size: 16px; font-weight: 600; margin: 0; flex: 1; }
                a.btn { color: #e8e8ea; text-decoration: none; font-size: 14px; padding: 6px 12px;
                  border: 1px solid #333; border-radius: 8px; }
                a.btn:hover { background: #1a1a1d; }
                main { flex: 1; display: flex; align-items: center; justify-content: center;
                  min-height: 0; padding: 8px; }
                img { max-width: 100%; max-height: 100%; object-fit: contain; border-radius: 6px;
                  background: #000; }
              </style>
            </head>
            <body>
              <div class="wrap">
                <header>
                  <span class="dot"></span>
                  <h1>IP Camera &middot; Live</h1>
                  <a class="btn" href="/snapshot" target="_blank">Snapshot</a>
                  <a class="btn" href="#" onclick="document.getElementById('v').requestFullscreen();return false;">Fullscreen</a>
                </header>
                <main><img id="v" src="/stream" alt="Live camera stream"></main>
              </div>
            </body>
            </html>
        """.trimIndent()
    }
}
