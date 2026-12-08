package app.davplayer.webdav

import android.util.Xml
import app.davplayer.media.MediaKind
import app.davplayer.media.MediaTypes
import app.davplayer.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.xmlpull.v1.XmlPullParser
import java.io.IOException
import java.io.InputStream

data class DavEntry(
    val name: String,
    val url: HttpUrl,
    val isDir: Boolean,
    val size: Long,
    val modified: String?,
    val kind: MediaKind,
)

class DavException(message: String) : IOException(message)

/** 주소의 마지막 경로 조각(디코딩된 파일/폴더 이름). */
fun HttpUrl.fileName(): String = pathSegments.lastOrNull { it.isNotEmpty() } ?: host

class WebDavClient(private val http: Http) {

    /** 개인 NAS를 배려해 폴더 목록 요청은 동시에 2개까지만 보냄. */
    private val gate = Semaphore(2)

    suspend fun list(folder: HttpUrl): List<DavEntry> = gate.withPermit { listInternal(folder) }

    private suspend fun listInternal(folder: HttpUrl): List<DavEntry> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(folder)
            .method("PROPFIND", PROPFIND_BODY.toRequestBody("application/xml; charset=utf-8".toMediaType()))
            .header("Depth", "1")
            .build()
        http.callFactory.newCall(req).execute().use { resp ->
            when {
                resp.code == 401 -> throw DavException(
                    if ((resp.networkResponse?.request ?: resp.request).header("Authorization") == null)
                        "인증 정보가 전송되지 않았어요. 서버 편집에서 사용자 이름을 입력했는지 확인하세요."
                    else "인증에 실패했어요. 사용자 이름과 비밀번호를 확인하세요. (HTTP 401)"
                )
                resp.code == 403 -> throw DavException("이 폴더에 접근 권한이 없어요. (NAS의 공유 폴더 권한 확인)")
                resp.code == 404 -> throw DavException("폴더를 찾을 수 없어요. 주소를 확인하세요.")
                resp.code == 429 -> throw DavException("요청이 너무 많다고 서버가 잠시 막았어요 (HTTP 429). 잠시 후 다시 시도하세요.")
                resp.code == 405 -> throw DavException("WebDAV 주소가 아닌 것 같아요. (Synology: 5005/5006 포트)")
                !resp.isSuccessful -> throw DavException("서버 오류 (HTTP ${resp.code})")
            }
            val body = resp.body ?: throw DavException("서버 응답이 비어 있어요.")
            body.byteStream().use { parse(folder, it) }
        }
            .filterNot { isHidden(it.name) }
            .sortedWith(compareBy<DavEntry> { !it.isDir }.thenComparator { a, b -> naturalCompare(a.name, b.name) })
    }

    private fun parse(folder: HttpUrl, stream: InputStream): List<DavEntry> {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(stream, null)

        val out = mutableListOf<DavEntry>()
        val folderSegs = folder.pathSegments.filter { it.isNotEmpty() }
        var href: String? = null
        var isDir = false
        var size = -1L
        var modified: String? = null
        val text = StringBuilder()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    if (parser.namespace == DAV) when (parser.name) {
                        "response" -> {
                            href = null; isDir = false; size = -1L; modified = null
                        }
                        "collection" -> isDir = true
                    }
                    text.setLength(0)
                }
                XmlPullParser.TEXT -> text.append(parser.text)
                XmlPullParser.END_TAG -> if (parser.namespace == DAV) {
                    val t = text.toString().trim()
                    when (parser.name) {
                        "href" -> href = t
                        "getcontentlength" -> t.toLongOrNull()?.let { size = it }
                        "getlastmodified" -> if (t.isNotEmpty()) modified = t
                        "response" -> {
                            val h = href
                            // 역방향 프록시 뒤의 NAS는 href에 내부 주소(localhost:5005 등)를 넣기도 하므로
                            // 경로만 쓰고 주소·포트는 사용자가 입력한 서버 주소로 고정
                            var url = if (h != null) folder.resolve(h)?.newBuilder()
                                ?.scheme(folder.scheme)?.host(folder.host)?.port(folder.port)?.build() else null
                            if (url != null && url.pathSegments.filter { it.isNotEmpty() } != folderSegs) {
                                if (isDir && !url.encodedPath.endsWith("/")) {
                                    url = url.newBuilder().addPathSegment("").build()
                                }
                                val name = url.fileName()
                                out += DavEntry(
                                    name = name,
                                    url = url,
                                    isDir = isDir,
                                    size = size,
                                    modified = modified,
                                    kind = MediaTypes.kindOf(name, isDir),
                                )
                            }
                        }
                    }
                    text.setLength(0)
                }
            }
            event = parser.next()
        }
        return out
    }

    private fun isHidden(name: String) =
        name.startsWith(".") || name.startsWith("@") || name.equals("#recycle", true) || name.equals("Thumbs.db", true)

    companion object {
        private const val DAV = "DAV:"
        private val PROPFIND_BODY = """
            <?xml version="1.0" encoding="utf-8"?>
            <d:propfind xmlns:d="DAV:">
              <d:prop><d:resourcetype/><d:getcontentlength/><d:getlastmodified/></d:prop>
            </d:propfind>
        """.trimIndent()

        /** "2화" < "10화" 처럼 숫자를 숫자로 비교하는 정렬. */
        fun naturalCompare(a: String, b: String): Int {
            var i = 0
            var j = 0
            while (i < a.length && j < b.length) {
                val ca = a[i]
                val cb = b[j]
                if (ca.isDigit() && cb.isDigit()) {
                    val si = i
                    val sj = j
                    while (i < a.length && a[i].isDigit()) i++
                    while (j < b.length && b[j].isDigit()) j++
                    val na = a.substring(si, i).trimStart('0')
                    val nb = b.substring(sj, j).trimStart('0')
                    if (na.length != nb.length) return na.length - nb.length
                    val c = na.compareTo(nb)
                    if (c != 0) return c
                } else {
                    val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                    if (c != 0) return c
                    i++; j++
                }
            }
            return (a.length - i) - (b.length - j)
        }
    }
}
