package app.davplayer.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import app.davplayer.App
import app.davplayer.media.AudioQueue
import app.davplayer.data.Server
import app.davplayer.webdav.DavEntry
import app.davplayer.webdav.DavException
import app.davplayer.webdav.fileName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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
    /** 저장된 목록을 보여주는 중이며 서버에서 최신 목록을 받는 중. */
    var refreshing by mutableStateOf(false)
        private set

    private val cache = mutableMapOf<HttpUrl, List<DavEntry>>()
    private var loadToken = 0
    private var prefetchJob: Job? = null
    private var collectJob: Job? = null

    /** 하위 폴더에서 곡을 모으는 중일 때 표시할 문구. */
    var collectStatus by mutableStateOf<String?>(null)
        private set

    /**
     * 폴더와 그 하위 폴더의 음악을 모두 재생 (예: 이문세 → 1집, 2집 … 순서대로).
     * 첫 곡들이 찾아지면 바로 재생을 시작하고, 나머지는 찾는 대로 재생목록 뒤에 붙입니다.
     * @param enqueue (곡들, 이어붙이기 여부) — false 면 새 재생목록으로 시작
     */
    fun playFolderRecursive(root: HttpUrl, enqueue: (List<MediaItem>, Boolean) -> Unit) {
        collectJob?.cancel()
        val gentle = currentServer()?.gentle == true
        val gap = if (gentle) 1_000L else 200L
        collectJob = viewModelScope.launch {
            var total = 0
            var started = false
            var folders = 0
            var requests = 0
            collectStatus = "곡을 찾는 중…"

            suspend fun visit(url: HttpUrl, depth: Int) {
                if (total >= MAX_RECURSIVE_TRACKS) return
                if (gentle && requests >= MAX_GENTLE_REQUESTS) return
                val (list, fromNetwork) = listForPlayback(url)
                if (fromNetwork) requests++
                folders++
                val items = AudioQueue.build(list).take(MAX_RECURSIVE_TRACKS - total)
                if (items.isNotEmpty()) {
                    enqueue(items, started)
                    started = true
                    total += items.size
                }
                collectStatus = "하위 폴더에서 곡을 찾는 중… ${total}곡 (폴더 ${folders}개)"
                if (depth >= MAX_DEPTH) return
                for (sub in list.filter { it.isDir }) {
                    // 서버가 과도한 요청으로 차단하지 않도록 서버에 묻는 경우에만 간격을 둠
                    if (cache[sub.url] == null && app.listings.get(sub.url) == null) delay(gap)
                    visit(sub.url, depth + 1)
                }
            }

            try {
                visit(root, 0)
                collectStatus = null
                if (!started) error = "이 폴더와 하위 폴더에 재생할 음악이 없어요."
                else if (gentle && requests >= MAX_GENTLE_REQUESTS) {
                    error = "서버 부담을 줄이려고 폴더 ${folders}개까지만 찾았어요. 나머지는 하위 폴더에서 직접 재생하세요."
                }
            } catch (e: CancellationException) {
                collectStatus = null
                throw e
            } catch (e: Exception) {
                // 서버 오류가 나면 더 요청하지 않고 즉시 멈춤 (차단 방지)
                collectStatus = null
                error = "서버가 응답을 거부해 곡 찾기를 멈췄어요. 잠시 후 다시 시도하세요. (${userMessage(e)})"
            }
        }
    }

    fun cancelCollect() {
        collectJob?.cancel()
        collectStatus = null
    }

    private fun currentServer(): Server? = (screen as? Screen.Browser)?.server

    /**
     * 이번 실행 중 받은 목록 → 기기에 저장된 목록 → 서버 순으로 사용.
     * 서버 요청이 실패하면 예외를 던짐. 반환값의 두 번째는 서버에 요청했는지 여부.
     */
    private suspend fun listForPlayback(url: HttpUrl): Pair<List<DavEntry>, Boolean> {
        cache[url]?.let { return it to false }
        app.listings.get(url)?.let { return it to false }
        val list = app.dav.list(url)
        cache[url] = list
        app.listings.put(url, list)
        return list to true
    }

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
        load(forceRefresh = true)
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

    private fun load(forceRefresh: Boolean = false) {
        val token = ++loadToken
        prefetchJob?.cancel()
        error = null
        refreshing = false
        val s = screen as? Screen.Browser
        if (s == null) {
            entries = emptyList()
            loading = false
            return
        }
        // 이번 실행 중에 이미 받은 목록이면 그대로 사용
        cache[s.url]?.let {
            entries = it
            loading = false
            prefetchSubfolders(it)
            return
        }
        // 기기에 저장된 목록이 있으면 먼저 보여주고, 뒤에서 최신 목록으로 교체
        val stored = app.listings.get(s.url)
        // '서버 부담 최소화' 서버는 저장된 목록이 30분 이내면 서버에 다시 묻지 않음 (새로고침 버튼은 예외)
        val age = app.listings.ageMs(s.url)
        if (stored != null && s.server.gentle && !forceRefresh && age != null && age < GENTLE_FRESH_MS) {
            entries = stored
            loading = false
            return
        }
        if (stored != null) {
            entries = stored
            loading = false
            refreshing = true
        } else {
            entries = emptyList()
            loading = true
        }
        viewModelScope.launch {
            try {
                val list = app.dav.list(s.url)
                cache[s.url] = list
                app.listings.put(s.url, list)
                if (token == loadToken) {
                    entries = list
                    prefetchSubfolders(list)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token == loadToken) {
                    error = if (stored != null) "최신 목록을 받지 못해 저장된 목록을 보여줘요. (${userMessage(e)})"
                    else userMessage(e)
                }
            } finally {
                if (token == loadToken) {
                    loading = false
                    refreshing = false
                }
            }
        }
    }

    /** 하위 폴더 목록을 미리 받아 둠 → 폴더를 눌렀을 때 바로 열림. 서버 부담을 줄이려고 하나씩 순서대로. */
    private fun prefetchSubfolders(list: List<DavEntry>) {
        prefetchJob?.cancel()
        if (currentServer()?.gentle == true) return // 공유받은 서버에는 미리 받기 안 함
        // 이미 기기에 저장된 폴더는 건너뛰어 요청 수를 줄임
        val targets = list.filter { it.isDir && it.url !in cache && app.listings.ageMs(it.url) == null }
            .take(MAX_PREFETCH)
        if (targets.isEmpty()) return
        prefetchJob = viewModelScope.launch {
            for (dir in targets) {
                delay(300)
                val result = runCatching { app.dav.list(dir.url) }
                result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
                val listing = result.getOrNull() ?: break // 오류가 나면 즉시 중단 (차단 방지)
                cache[dir.url] = listing
                app.listings.put(dir.url, listing)
            }
        }
    }

    private companion object {
        const val MAX_PREFETCH = 12
        const val MAX_DEPTH = 4
        const val MAX_RECURSIVE_TRACKS = 3000
        const val MAX_GENTLE_REQUESTS = 30
        const val GENTLE_FRESH_MS = 30 * 60 * 1000L
    }

    private fun userMessage(e: Throwable): String = when (e) {
        is DavException -> e.message ?: "알 수 없는 오류"
        is UnknownHostException -> "서버 주소를 찾을 수 없어요. 주소와 인터넷 연결을 확인하세요."
        is SSLException -> "보안 인증서를 확인할 수 없어요.\nNAS가 자체 서명 인증서를 쓴다면 서버 편집에서 '자체 서명 인증서 허용'을 켜세요."
        is ConnectException -> "서버에 연결할 수 없어요. 포트(Synology: HTTPS 5006 / HTTP 5005)와 WebDAV 설정을 확인하세요."
        is SocketTimeoutException -> "서버 응답이 너무 늦어요. 네트워크 상태를 확인하세요."
        else -> "${e.javaClass.simpleName}: ${e.message ?: ""}"
    }
}
