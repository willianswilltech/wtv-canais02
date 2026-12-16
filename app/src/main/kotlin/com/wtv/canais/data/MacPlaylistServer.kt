package com.wtv.canais.data

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicBoolean

class MacPlaylistServer(
    private val expectedMac: String,
    private val brandName: String,
    private val onPayloadReceived: (MacIncomingPayload) -> Unit
) {
    private var serverSocket: ServerSocket? = null
    private val running = AtomicBoolean(false)
    private var acceptThread: Thread? = null

    var port: Int = 8765
        private set

    fun start(): Int {
        if (running.get()) return port
        val socket = runCatching { ServerSocket(8765) }.getOrElse { ServerSocket(0) }
        serverSocket = socket
        port = socket.localPort
        running.set(true)

        acceptThread = Thread {
            while (running.get() && !socket.isClosed) {
                runCatching {
                    val client = socket.accept()
                    Thread { handleClient(client) }.start()
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
        return port
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 10_000
            val input = BufferedInputStream(s.getInputStream())
            val headerBytes = ByteArrayOutputStream()
            var prev4 = 0
            while (true) {
                val b = input.read()
                if (b == -1) break
                headerBytes.write(b)
                prev4 = ((prev4 shl 8) or (b and 0xFF))
                if (prev4 == 0x0D0A0D0A) break
                if (headerBytes.size() > 32 * 1024) break
            }

            val headerStr = headerBytes.toString("UTF-8")
            val lines = headerStr.split("\r\n")
            val requestLine = lines.firstOrNull().orEmpty()
            val parts = requestLine.split(" ")
            val method = parts.getOrNull(0)?.uppercase() ?: "GET"
            val path = parts.getOrNull(1) ?: "/"

            var contentLength = 0
            for (line in lines.drop(1)) {
                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                    contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
                }
            }

            if (method == "POST" && path.startsWith("/submit")) {
                val safeLen = contentLength.coerceIn(0, 4 * 1024 * 1024)
                val bodyBytes = ByteArray(safeLen)
                var totalRead = 0
                while (totalRead < safeLen) {
                    val r = input.read(bodyBytes, totalRead, safeLen - totalRead)
                    if (r <= 0) break
                    totalRead += r
                }
                val form = parseForm(String(bodyBytes, 0, totalRead, Charsets.UTF_8))
                val submittedMac = DeviceMacHelper.normalizeMac(form["mac"].orEmpty())
                val targetMac = DeviceMacHelper.normalizeMac(expectedMac)

                if (submittedMac != targetMac) {
                    writeHtml(
                        s,
                        400,
                        renderPage(
                            statusHtml = "<div class='err'>Código MAC não confere com o aparelho ($expectedMac). Verifique e tente novamente.</div>",
                            prefilledUrl = form["m3u_url"].orEmpty(),
                            prefilledMac = form["mac"].orEmpty()
                        )
                    )
                    return
                }

                val payload = MacIncomingPayload(
                    m3uUrl = form["m3u_url"].orEmpty().trim(),
                    m3uText = form["m3u_text"].orEmpty().trim(),
                    xtreamServer = form["xtream_server"].orEmpty().trim(),
                    xtreamUser = form["xtream_user"].orEmpty().trim(),
                    xtreamPass = form["xtream_pass"].orEmpty()
                )
                if (!payload.hasValidSource()) {
                    writeHtml(
                        s,
                        400,
                        renderPage(
                            statusHtml = "<div class='err'>Informe a URL M3U, cole o texto M3U ou preencha servidor/usuário Xtream.</div>",
                            prefilledUrl = payload.m3uUrl,
                            prefilledMac = expectedMac
                        )
                    )
                    return
                }

                onPayloadReceived(payload)
                writeHtml(
                    s,
                    200,
                    renderPage(
                        statusHtml = "<div class='ok'>Lista enviada com sucesso para o aparelho <b>$expectedMac</b>! O aplicativo está carregando os canais agora.</div>",
                        prefilledUrl = "",
                        prefilledMac = expectedMac
                    )
                )
            } else {
                writeHtml(
                    s,
                    200,
                    renderPage(statusHtml = "", prefilledUrl = "", prefilledMac = expectedMac)
                )
            }
        }
    }

    private fun parseForm(body: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        if (body.isBlank()) return map
        for (pair in body.split("&")) {
            val idx = pair.indexOf('=')
            if (idx <= 0) continue
            val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
            val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
            map[k] = v
        }
        return map
    }

    private fun writeHtml(socket: Socket, code: Int, html: String) {
        val bytes = html.toByteArray(Charsets.UTF_8)
        val statusText = if (code == 200) "OK" else "Bad Request"
        val headers = "HTTP/1.1 $code $statusText\r\n" +
            "Content-Type: text/html; charset=UTF-8\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        val out = socket.getOutputStream()
        out.write(headers.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    private fun renderPage(statusHtml: String, prefilledUrl: String, prefilledMac: String): String {
        val safeMac = escapeHtml(prefilledMac.ifBlank { expectedMac })
        val safeUrl = escapeHtml(prefilledUrl)
        val safeBrand = escapeHtml(brandName)
        return """
            <!DOCTYPE html>
            <html lang="pt-BR">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>$safeBrand · Enviar Lista por MAC</title>
              <style>
                body { font-family: system-ui, -apple-system, sans-serif; background: #0d0f17; color: #f4f5f8; margin: 0; padding: 20px; }
                .card { max-width: 520px; margin: 0 auto; background: #161925; border: 1px solid #2b3044; border-radius: 16px; padding: 24px; }
                h1 { font-size: 22px; margin: 0 0 6px; }
                p { color: #a8b0c3; font-size: 14px; margin: 0 0 18px; }
                label { display: block; font-size: 13px; color: #c7cede; margin: 14px 0 6px; font-weight: 600; }
                input, textarea { width: 100%; box-sizing: border-box; background: #0e111a; color: #fff; border: 1px solid #303750; border-radius: 10px; padding: 12px; font-size: 15px; }
                button { width: 100%; margin-top: 20px; background: #e51946; color: #fff; border: none; border-radius: 10px; padding: 14px; font-size: 16px; font-weight: 700; cursor: pointer; }
                .mac { font-family: monospace; letter-spacing: 1px; font-weight: 700; color: #ff6b8b; }
                .ok { background: #123322; border: 1px solid #238653; color: #a7f3d0; padding: 12px; border-radius: 10px; margin-bottom: 14px; font-size: 14px; }
                .err { background: #3b121b; border: 1px solid #d12c4d; color: #fecdd3; padding: 12px; border-radius: 10px; margin-bottom: 14px; font-size: 14px; }
                details { margin-top: 14px; }
                summary { cursor: pointer; color: #9aa4bc; font-size: 13px; }
              </style>
            </head>
            <body>
              <div class="card">
                <h1>$safeBrand</h1>
                <p>Envie sua lista M3U diretamente para o aparelho MAC <span class="mac">$expectedMac</span>.</p>
                $statusHtml
                <form method="POST" action="/submit">
                  <label>Código MAC do aparelho</label>
                  <input type="text" name="mac" value="$safeMac" required placeholder="AA:BB:CC:DD:EE:FF" />

                  <label>Link da Lista M3U / M3U8 (recomendado)</label>
                  <input type="url" name="m3u_url" value="$safeUrl" placeholder="http://servidor.com/get.php?..." />

                  <details>
                    <summary>Ou colar conteúdo M3U / dados Xtream</summary>
                    <label>Texto M3U (#EXTM3U)</label>
                    <textarea name="m3u_text" rows="4" placeholder="#EXTM3U..."></textarea>
                    <label>Servidor Xtream</label>
                    <input type="url" name="xtream_server" placeholder="http://servidor.com:8080" />
                    <label>Usuário Xtream</label>
                    <input type="text" name="xtream_user" />
                    <label>Senha Xtream</label>
                    <input type="password" name="xtream_pass" />
                  </details>

                  <button type="submit">Enviar Lista para o Aparelho</button>
                </form>
              </div>
            </body>
            </html>
        """.trimIndent()
    }

    private fun escapeHtml(s: String): String {
        return s.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
    }
}
