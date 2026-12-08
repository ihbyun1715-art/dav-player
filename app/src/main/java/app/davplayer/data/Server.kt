package app.davplayer.data

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.UUID

/** WebDAV 서버 하나 (예: Synology NAS 의 https://nas.example.com:5006/music). */
data class Server(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val url: String,
    val username: String,
    val password: String,
    /** 이 서버에 한해 TLS 인증서 검증을 건너뜀 (자체 서명 인증서용). */
    val allowInsecure: Boolean = false,
    /** 공유받은 서버용: 미리 받기 끔, 저장된 목록 우선, 요청 간격을 넓힘. */
    val gentle: Boolean = false,
) {
    /** 항상 '/'로 끝나는 폴더 URL. 형식이 잘못되면 null. */
    val baseUrl: HttpUrl?
        get() = parseBaseUrl(url)

    fun matches(u: HttpUrl): Boolean {
        val b = baseUrl ?: return false
        return b.scheme == u.scheme && b.host.equals(u.host, ignoreCase = true) && b.port == u.port
    }

    companion object {
        fun parseBaseUrl(raw: String): HttpUrl? {
            val t = raw.trim()
            if (t.isEmpty()) return null
            val withScheme = if (t.startsWith("http://", true) || t.startsWith("https://", true)) t else "https://$t"
            val u = withScheme.toHttpUrlOrNull() ?: return null
            return if (u.encodedPath.endsWith("/")) u else u.newBuilder().addPathSegment("").build()
        }
    }
}
