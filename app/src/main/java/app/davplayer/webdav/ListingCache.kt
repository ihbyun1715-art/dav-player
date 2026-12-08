package app.davplayer.webdav

import android.content.Context
import app.davplayer.media.MediaTypes
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * 한 번 열어본 폴더 목록을 기기에 저장해 두고, 다음에 열 때 즉시 보여주기 위한 캐시.
 * (화면에 먼저 띄운 뒤 서버에서 최신 목록을 받아 교체)
 */
class ListingCache(context: Context) {
    private val dir = File(context.cacheDir, "listings").apply { mkdirs() }

    fun get(folder: HttpUrl): List<DavEntry>? = runCatching {
        val f = fileFor(folder)
        if (!f.exists()) return null
        val arr = JSONArray(f.readText())
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val url = o.getString("u").toHttpUrlOrNull() ?: return@mapNotNull null
            val name = o.getString("n")
            val isDir = o.getBoolean("d")
            DavEntry(
                name = name,
                url = url,
                isDir = isDir,
                size = o.optLong("s", -1L),
                modified = o.optString("m").ifEmpty { null },
                kind = MediaTypes.kindOf(name, isDir),
            )
        }
    }.getOrNull()

    /** 저장된 목록이 얼마나 오래됐는지 (없으면 null). */
    fun ageMs(folder: HttpUrl): Long? {
        val f = fileFor(folder)
        return if (f.exists()) System.currentTimeMillis() - f.lastModified() else null
    }

    fun put(folder: HttpUrl, entries: List<DavEntry>) {
        runCatching {
            val arr = JSONArray()
            entries.forEach { e ->
                arr.put(
                    JSONObject()
                        .put("n", e.name)
                        .put("u", e.url.toString())
                        .put("d", e.isDir)
                        .put("s", e.size)
                        .put("m", e.modified ?: "")
                )
            }
            fileFor(folder).writeText(arr.toString())
        }
    }

    private fun fileFor(folder: HttpUrl): File {
        val hash = MessageDigest.getInstance("SHA-1").digest(folder.toString().toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(dir, "$hash.json")
    }
}
