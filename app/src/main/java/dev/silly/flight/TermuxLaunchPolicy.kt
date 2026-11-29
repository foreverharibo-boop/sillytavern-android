package dev.silly.flight

import java.net.URI

/** Local addresses only: a failed remote server must never start a phone-local server. */
object TermuxLaunchPolicy {
    const val HOME_DIRECTORY = "/data/data/com.termux/files/home"
    const val DEFAULT_DIRECTORY = "$HOME_DIRECTORY/SillyTavern"
    data class Endpoint(val host: String, val port: Int)
    fun endpoint(url: String): Endpoint? = try {
        val uri = URI(url)
        val host = uri.host?.removePrefix("[")?.removeSuffix("]")?.lowercase()
        if (uri.scheme !in setOf("http", "https") || host !in setOf("localhost", "127.0.0.1", "::1")) null
        else Endpoint(if (host == "localhost") "127.0.0.1" else host!!,
            if (uri.port == -1) { if (uri.scheme == "https") 443 else 80 } else uri.port)
            .takeIf { it.port in 1..65535 }
    } catch (_: Exception) { null }

    fun directory(value: String): String {
        val raw = value.trim().ifBlank { DEFAULT_DIRECTORY }
        val expanded = if (raw.startsWith("~/")) "$HOME_DIRECTORY/${raw.drop(2)}" else raw
        require(expanded.startsWith("/") && expanded.length <= 1024 && expanded.none { it.code < 32 }) {
            "실리 폴더를 절대 경로나 ~/SillyTavern 형식으로 입력해 줘."
        }
        return expanded
    }

    // The path is a positional argument, never interpolated as shell source.
    fun arguments(directory: String): Array<String> = arrayOf(
        "-c", "cd -- \"\$1\" && exec bash ./start.sh", "silly-flight", directory(directory)
    )
}
