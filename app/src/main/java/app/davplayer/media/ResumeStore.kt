package app.davplayer.media

import android.content.Context

/** 영상 이어보기 위치 저장소. 키는 파일 주소. */
class ResumeStore(context: Context) {
    private val prefs = context.getSharedPreferences("resume_positions", Context.MODE_PRIVATE)

    fun get(url: String): Long = prefs.getLong(url, 0L)

    /** 시작 직후(5초 이내)나 끝나기 직전(15초 이내)이면 기록을 지웁니다. */
    fun save(url: String, positionMs: Long, durationMs: Long) {
        when {
            durationMs > 0 && positionMs > durationMs - 15_000 -> clear(url)
            positionMs < 5_000 -> clear(url)
            else -> prefs.edit().putLong(url, positionMs).apply()
        }
    }

    fun clear(url: String) {
        prefs.edit().remove(url).apply()
    }
}
