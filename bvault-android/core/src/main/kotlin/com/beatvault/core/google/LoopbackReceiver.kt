package com.beatvault.core.google

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap

/**
 * Where the browser brings back Google's answer: an address only this phone can
 * reach, the way Google wants it for installed apps, and as the CLI does it.
 */
internal class LoopbackReceiver private constructor(private val socket: ServerSocket, private val text: String) : AutoCloseable {
    val redirectUri = "http://127.0.0.1:${socket.localPort}"

    /** The first request [isAnswer] accepts. Any app on the phone can knock; the rest are turned away. */
    suspend fun await(isAnswer: (HttpUrl) -> Boolean): HttpUrl = coroutineScope {
        val answer = CompletableDeferred<HttpUrl>()
        val visitors = ConcurrentHashMap.newKeySet<Socket>()
        launch(Dispatchers.IO) {
            while (true) {
                // Closing the socket is what ends this.
                val visitor = try { socket.accept() } catch (_: IOException) { break }
                // Not one after another: browsers open connections ahead of time and say nothing on them.
                visitors += visitor
                launch { visitor.use { serve(it, isAnswer)?.let(answer::complete) } }
            }
        }
        try {
            answer.await()
        } finally {
            close()
            // Or their silence would be waited out.
            visitors.forEach(Socket::close)
            coroutineContext.cancelChildren()
        }
    }

    private fun serve(visitor: Socket, isAnswer: (HttpUrl) -> Boolean): HttpUrl? = try {
        visitor.soTimeout = PATIENCE_MILLIS
        val lines = visitor.getInputStream().bufferedReader()
        val url = lines.readLine()?.split(' ')?.getOrNull(1)?.let { (redirectUri + it).toHttpUrlOrNull() }
        // All of it has to be read, or closing would cut the answer short.
        do {
            val line = lines.readLine()
        } while (!line.isNullOrEmpty())
        val accepted = url?.takeIf(isAnswer)
        val body = (if (accepted != null) page() else "").encodeToByteArray()
        visitor.getOutputStream().apply {
            write(
                ("HTTP/1.1 ${if (accepted != null) "200 OK" else "404 Not Found"}\r\nContent-Type: text/html; charset=utf-8\r\n" +
                    "Content-Length: ${body.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").encodeToByteArray(),
            )
            write(body)
            flush()
        }
        accepted
    } catch (_: IOException) {
        null
    }

    private fun page() = """<!doctype html><meta name="viewport" content="width=device-width"><title>BeatVault</title>
        <body style="font:18px sans-serif;background:#0e0e10;color:#ece6dc;text-align:center;padding:30vh 24px 0">$text</body>"""

    override fun close() = socket.close()

    companion object {
        private const val PATIENCE_MILLIS = 5_000
        private const val BACKLOG = 5

        /** On any free port. [text] is what the browser shows at the end. */
        suspend fun open(text: String) = withContext(Dispatchers.IO) {
            LoopbackReceiver(ServerSocket(0, BACKLOG, InetAddress.getByName("127.0.0.1")), text)
        }
    }
}
