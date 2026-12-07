package app.davplayer.media

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import app.davplayer.net.Http
import app.davplayer.webdav.fileName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale

/**
 * 영상과 같은 폴더에 있는 외부 자막(srt, smi, ass, ssa, vtt)을 준비합니다.
 * - 한국 자막에 흔한 EUC-KR(CP949) 인코딩을 자동 감지해 UTF-8 로 변환
 * - ExoPlayer 가 지원하지 않는 SMI(SAMI)는 SRT 로 변환 (한/영 클래스가 있으면 트랙을 나눔)
 */
object Subtitles {

    /** "영상.mkv" 에 대해 "영상.srt", "영상.ko.srt", "영상.smi" 등을 찾습니다. */
    fun matchFor(videoName: String, subtitleUrls: List<HttpUrl>): List<HttpUrl> {
        val base = MediaTypes.baseName(videoName).lowercase(Locale.ROOT)
        return subtitleUrls.filter { it.fileName().lowercase(Locale.ROOT).startsWith("$base.") }
    }

    suspend fun prepare(context: Context, http: Http, urls: List<HttpUrl>): List<MediaItem.SubtitleConfiguration> =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "subs").apply { mkdirs() }
            val out = mutableListOf<MediaItem.SubtitleConfiguration>()

            fun add(file: File, mime: String, lang: String?, label: String) {
                out += MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(file))
                    .setMimeType(mime)
                    .setLanguage(lang)
                    .setLabel(label)
                    .setSelectionFlags(if (out.isEmpty()) C.SELECTION_FLAG_DEFAULT else 0)
                    .build()
            }

            for (url in urls) {
                runCatching {
                    val name = url.fileName()
                    val ext = MediaTypes.ext(name)
                    val text = decode(http.fetchBytesBlocking(url))
                    val lang = guessLanguage(name)
                    val key = Integer.toHexString(url.toString().hashCode())
                    when (ext) {
                        "smi", "sami" -> {
                            val tracks = parseSami(text)
                            tracks.forEach { (cls, cues) ->
                                val f = File(dir, "$key-$cls.srt").apply { writeText(toSrt(cues)) }
                                val label = if (tracks.size > 1) "$name ($cls)" else name
                                add(f, MimeTypes.APPLICATION_SUBRIP, languageFromClass(cls) ?: lang, label)
                            }
                        }
                        "srt" -> add(File(dir, "$key.srt").apply { writeText(text) }, MimeTypes.APPLICATION_SUBRIP, lang, name)
                        "ass", "ssa" -> add(File(dir, "$key.$ext").apply { writeText(text) }, MimeTypes.TEXT_SSA, lang, name)
                        "vtt" -> add(File(dir, "$key.vtt").apply { writeText(text) }, MimeTypes.TEXT_VTT, lang, name)
                    }
                }
            }
            out
        }

    // ---------- 인코딩 ----------

    fun decode(b: ByteArray): String {
        if (b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte()) {
            return String(b, 3, b.size - 3, Charsets.UTF_8)
        }
        if (b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) {
            return String(b, 2, b.size - 2, Charsets.UTF_16LE)
        }
        if (b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()) {
            return String(b, 2, b.size - 2, Charsets.UTF_16BE)
        }
        try {
            return Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(b))
                .toString()
        } catch (_: CharacterCodingException) {
            // UTF-8 이 아니면 한국어 윈도우 인코딩(CP949)으로 간주
        }
        val korean = listOf("x-windows-949", "MS949", "windows-949", "EUC-KR")
            .firstOrNull { runCatching { Charset.isSupported(it) }.getOrDefault(false) }
        return String(b, korean?.let { Charset.forName(it) } ?: Charsets.ISO_8859_1)
    }

    // ---------- 언어 추정 ----------

    private fun guessLanguage(fileName: String): String? {
        val tokens = MediaTypes.baseName(fileName).lowercase(Locale.ROOT).split('.', '_', '-', ' ')
        return when {
            tokens.any { it in setOf("ko", "kor", "korean", "kr", "한글", "한국어") } -> "ko"
            tokens.any { it in setOf("en", "eng", "english") } -> "en"
            tokens.any { it in setOf("ja", "jp", "jpn", "japanese") } -> "ja"
            tokens.any { it in setOf("zh", "chi", "chs", "cht", "chinese") } -> "zh"
            else -> null
        }
    }

    private fun languageFromClass(cls: String): String? = when (cls.uppercase(Locale.ROOT)) {
        "KRCC", "KOCC", "KOKRCC", "KORCC" -> "ko"
        "ENCC", "EGCC", "ENUSCC", "ENGCC" -> "en"
        "JPCC", "JACC", "JAJPCC" -> "ja"
        else -> null
    }

    // ---------- SAMI → SRT ----------

    data class Cue(val start: Long, val end: Long, val text: String)

    private val SYNC_RE = Regex("(?is)<sync[^>]*?start\\s*=\\s*[\"']?(\\d+)[^>]*>")
    private val P_RE = Regex("(?is)<p\\b([^>]*)>")
    private val CLASS_RE = Regex("(?i)class\\s*=\\s*[\"']?([\\w-]+)")
    private val BR_RE = Regex("(?i)<br\\s*/?>")
    private val TAG_RE = Regex("<[^>]*>")
    private val BODY_END_RE = Regex("(?is)</body>.*")
    private val NUM_ENTITY_RE = Regex("&#(\\d+);")

    fun parseSami(src: String): Map<String, List<Cue>> {
        val syncs = SYNC_RE.findAll(src).toList()
        val raw = linkedMapOf<String, MutableList<Pair<Long, String>>>()

        syncs.forEachIndexed { i, m ->
            val start = m.groupValues[1].toLongOrNull() ?: return@forEachIndexed
            val endIdx = if (i + 1 < syncs.size) syncs[i + 1].range.first else src.length
            val body = src.substring(m.range.last + 1, endIdx).replace(BODY_END_RE, "")
            val ps = P_RE.findAll(body).toList()
            if (ps.isEmpty()) {
                raw.getOrPut("SUB") { mutableListOf() } += start to cleanup(body)
            } else {
                ps.forEachIndexed { j, p ->
                    val cls = CLASS_RE.find(p.groupValues[1])?.groupValues?.get(1)?.uppercase(Locale.ROOT) ?: "SUB"
                    val tEnd = if (j + 1 < ps.size) ps[j + 1].range.first else body.length
                    raw.getOrPut(cls) { mutableListOf() } += start to cleanup(body.substring(p.range.last + 1, tEnd))
                }
            }
        }

        return raw.mapValues { (_, list) ->
            val sorted = list.sortedBy { it.first }
            sorted.mapIndexedNotNull { i, (start, text) ->
                if (text.isBlank()) return@mapIndexedNotNull null
                val end = if (i + 1 < sorted.size) sorted[i + 1].first else start + 4000
                if (end <= start) null else Cue(start, end, text)
            }
        }.filterValues { it.isNotEmpty() }
    }

    private fun cleanup(s: String): String {
        val noTags = s.replace(BR_RE, "\n").replace(TAG_RE, "")
        val unescaped = NUM_ENTITY_RE.replace(noTags) { m ->
            m.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: ""
        }
            .replace("&nbsp;", " ", ignoreCase = true)
            .replace("&lt;", "<", ignoreCase = true)
            .replace("&gt;", ">", ignoreCase = true)
            .replace("&quot;", "\"", ignoreCase = true)
            .replace("&amp;", "&", ignoreCase = true)
        return unescaped.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    }

    fun toSrt(cues: List<Cue>): String = buildString {
        cues.forEachIndexed { i, c ->
            append(i + 1).append('\n')
            append(srtTime(c.start)).append(" --> ").append(srtTime(c.end)).append('\n')
            append(c.text).append("\n\n")
        }
    }

    private fun srtTime(ms: Long): String {
        val h = ms / 3_600_000
        val m = (ms % 3_600_000) / 60_000
        val s = (ms % 60_000) / 1000
        val f = ms % 1000
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", h, m, s, f)
    }
}
