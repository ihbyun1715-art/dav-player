package app.davplayer.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.davplayer.App
import app.davplayer.data.Server
import app.davplayer.webdav.DavEntry
import app.davplayer.webdav.DavException
import app.davplayer.webdav.fileName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

sealed interface Screen {
    data object Servers : Screen
    data class Browser(val server: Server, val url: HttpUrl) : Screen
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as App
    val servers = app.servers.servers

    private val stack = mutableStateListOf<Screen>(Screen.Servers)
    val screen: Screen get() = stack.last()

    var showNowPlaying by mutableStateOf(false)

    var entries by mutableStateOf<List<DavEntry>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private val cache = mutableMapOf<HttpUrl, List<DavEntry>>()
    private var loadToken = 0

    fun canGoBack() = showNowPlaying || stack.size > 1

    fun back() {
        if (showNowPlaying) {
            showNowPlaying = false
            return
        }
        if (stack.size > 1) {
            stack.removeAt(stack.lastIndex)
            load()
        }
    }

    fun goHome() {
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        load()
    }

    fun openServer(server: Server) {
        val url = server.baseUrl ?: return
        stack.add(Screen.Browser(server, url))
        load()
    }

    fun openFolder(entry: DavEntry) {
        val cur = screen as? Screen.Browser ?: return
        stack.add(Screen.Browser(cur.server, entry.url))
        load()
    }

    fun refresh() {
        (screen as? Screen.Browser)?.let { cache.remove(it.url) }
        load()
    }

    fun saveServer(server: Server) {
        app.servers.upsert(server)
        cache.clear()
    }

    fun deleteServer(server: Server) = app.servers.delete(server.id)

    fun titleOf(s: Screen.Browser): String =
        if (s.url.pathSegments == s.server.baseUrl?.pathSegments) s.server.name else s.url.fileName()

    fun pathOf(s: Screen.Browser): String =
        "${s.server.name}  /" + s.url.pathSegments.filter { it.isNotEmpty() }.joinToString("/")

    private fun load() {
        val token = ++loadToken
        error = null
        val s = screen as? Screen.Browser
        if (s == null) {
            entries = emptyList()
            loading = false
            return
        }
        cache[s.url]?.let {
            entries = it
            loading = false
            return
        }
        entries = emptyList()
        loading = true
        viewModelScope.launch {
            try {
                val list = app.dav.list(s.url)
                cache[s.url] = list
                if (token == loadToken) entries = list
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token == loadToken) error = userMessage(e)
            } finally {
                if (token == loadToken) loading = false
            }
        }
    }

    private fun userMessage(e: Exception): String = when (e) {
        is DavException -> e.message ?: "알 수 없는 오류"
        is UnknownHostException -> "서버 주소를 찾을 수 없어요. 주소와 인터넷 연결을 확인하세요."
        is SSLException -> "보안 인증서를 확인할 수 없어요.\nNAS가 자체 서명 인증서를 쓴다면 서버 편집에서 '자체 서명 인증서 허용'을 켜세요."
        is ConnectException -> "서버에 연결할 수 없어요. 포트(Synology: HTTPS 5006 / HTTP 5005)와 WebDAV 설정을 확인하세요."
        is SocketTimeoutException -> "서버 응답이 너무 늦어요. 네트워크 상태를 확인하세요."
        else -> "${e.javaClass.simpleName}: ${e.message ?: ""}"
    }
}
