package app.davplayer.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.HttpUrl
import org.json.JSONArray
import org.json.JSONObject

/** 서버 목록을 암호화된 SharedPreferences 에 저장 (비밀번호 포함). */
class ServerRepository(context: Context) {
    private val prefs: SharedPreferences = openPrefs(context)
    private val _servers = MutableStateFlow(load())
    val servers: StateFlow<List<Server>> = _servers.asStateFlow()

    fun upsert(server: Server) {
        val list = _servers.value.toMutableList()
        val i = list.indexOfFirst { it.id == server.id }
        if (i >= 0) list[i] = server else list.add(server)
        save(list)
    }

    fun delete(id: String) = save(_servers.value.filterNot { it.id == id })

    /** 요청 URL 에 해당하는 서버 (인증 정보를 붙이기 위해 사용). */
    fun forUrl(url: HttpUrl): Server? {
        val list = _servers.value
        // 주소·포트까지 같은 서버 우선, 없으면 같은 호스트(예: 파일 요청이 http→https 다른 포트로 넘어간 경우)
        return list.firstOrNull { it.matches(url) }
            ?: list.firstOrNull { it.baseUrl?.host.equals(url.host, ignoreCase = true) }
    }

    private fun save(list: List<Server>) {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(
                JSONObject()
                    .put("id", s.id)
                    .put("name", s.name)
                    .put("url", s.url)
                    .put("username", s.username)
                    .put("password", s.password)
                    .put("allowInsecure", s.allowInsecure)
                    .put("gentle", s.gentle)
            )
        }
        prefs.edit().putString(KEY, arr.toString()).apply()
        _servers.value = list
    }

    private fun load(): List<Server> = runCatching {
        val arr = JSONArray(prefs.getString(KEY, "[]"))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Server(
                id = o.getString("id"),
                name = o.optString("name"),
                url = o.optString("url"),
                username = o.optString("username"),
                password = o.optString("password"),
                allowInsecure = o.optBoolean("allowInsecure"),
                gentle = o.optBoolean("gentle"),
            )
        }
    }.getOrDefault(emptyList())

    private companion object {
        const val FILE = "servers_secure"
        const val KEY = "servers"

        fun openPrefs(context: Context): SharedPreferences {
            fun create() = EncryptedSharedPreferences.create(
                FILE,
                MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
                context,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
            return try {
                create()
            } catch (e: Exception) {
                // 앱 재설치 후 키스토어가 바뀌면 복호화에 실패함 → 초기화 후 다시 생성
                context.deleteSharedPreferences(FILE)
                create()
            }
        }
    }
}
