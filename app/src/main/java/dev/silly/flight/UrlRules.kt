package dev.silly.flight

import java.net.URI
import java.util.Locale

object UrlRules {
    fun normalize(raw: String): String {
        val trimmed = raw.trim()
        require(trimmed.isNotEmpty()) { "실리 주소를 입력해 주세요." }
        val candidate = if (trimmed.contains("://")) trimmed else "http://$trimmed"
        val uri = try { URI(candidate) } catch (_: Exception) {
            throw IllegalArgumentException("주소 형식을 확인해 주세요.")
        }
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        require(scheme == "http" || scheme == "https") { "http 또는 https 주소만 사용할 수 있습니다." }
        require(!uri.host.isNullOrBlank()) { "서버 주소를 확인해 주세요." }
        require(uri.rawUserInfo == null) { "주소에 아이디나 비밀번호를 넣지 말고 실리 로그인 화면을 이용해 주세요." }
        require(uri.port in -1..65535 && uri.port != 0) { "포트 번호를 확인해 주세요." }
        require(uri.rawQuery == null && uri.rawFragment == null) { "접속 주소에는 검색 값이나 # 부분을 제외해 주세요." }
        return URI(scheme, null, uri.host.lowercase(Locale.ROOT), uri.port,
            uri.path.ifEmpty { "/" }, null, null).toASCIIString()
    }
    fun origin(raw: String?): String? = try {
        val uri = URI(raw ?: "")
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        if (scheme !in listOf("http", "https") || uri.host == null || uri.rawUserInfo != null) null
        else "$scheme://${uri.host.lowercase(Locale.ROOT)}:${if (uri.port >= 0) uri.port else if (scheme == "https") 443 else 80}"
    } catch (_: Exception) { null }
    fun sameOrigin(a: String?, b: String?): Boolean = origin(a)?.let { it == origin(b) } ?: false
    fun isExpectedAuthHost(target: String, host: String): Boolean = try {
        val expected = URI(target).host
        expected != null && expected.removeSurrounding("[", "]").equals(host.removeSurrounding("[", "]"), ignoreCase = true)
    } catch (_: Exception) { false }
}
