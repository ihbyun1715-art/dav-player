package app.davplayer.video

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.TextView
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import app.davplayer.util.formatTime
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 영상 화면 제스처 (nPlayer 방식)
 * - 좌우로 밀기: 앞뒤 이동 (손을 떼면 이동)
 * - 오른쪽 절반 위아래: 볼륨 / 왼쪽 절반 위아래: 화면 밝기
 * - 두 번 탭: 왼쪽 10초 뒤로, 오른쪽 10초 앞으로, 가운데 재생/일시정지
 * - 길게 누르기: 누르는 동안 2배속
 * - 한 번 탭: 컨트롤 표시/숨김 (기존 그대로)
 *
 * Activity.dispatchTouchEvent 에서 먼저 호출되며, 제스처가 시작되면 true 를 돌려
 * 아래쪽 화면(컨트롤 버튼 등)에는 터치 취소를 보냅니다.
 */
class VideoGestures(
    private val activity: Activity,
    private val playerView: PlayerView,
    private val player: () -> Player?,
    private val indicator: TextView,
    /** 아래쪽 뷰들에 ACTION_CANCEL 을 전달하는 함수 (Activity 의 super.dispatchTouchEvent). */
    private val cancelChildren: (MotionEvent) -> Unit,
) {
    private enum class Mode { NONE, SEEK, VOLUME, BRIGHTNESS, SPEED }

    private val context: Context = activity
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val maxVolume = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop * 2f
    private val density = context.resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())
    private val hideIndicator = Runnable { indicator.visibility = View.GONE }

    private var mode = Mode.NONE
    private var eligible = false
    private var downX = 0f
    private var downY = 0f
    private var startPosition = 0L
    private var seekTarget = 0L
    private var startVolume = 0f
    private var startBrightness = 0.5f
    private var speedBeforeLongPress = 1f

    private val detector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
            val p = player() ?: return false
            val w = playerView.width.coerceAtLeast(1)
            when {
                e.x < w * 0.35f -> {
                    p.seekTo((p.currentPosition - 10_000).coerceAtLeast(0))
                    show("◀◀ 10초")
                }
                e.x > w * 0.65f -> {
                    p.seekTo(p.currentPosition + 10_000)
                    show("10초 ▶▶")
                }
                else -> {
                    val willPlay = !p.playWhenReady
                    if (willPlay) p.play() else p.pause()
                    show(if (willPlay) "▶ 재생" else "❚❚ 일시정지")
                }
            }
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            val p = player() ?: return
            if (mode != Mode.NONE || !eligible || !p.isPlaying) return
            mode = Mode.SPEED
            speedBeforeLongPress = p.playbackParameters.speed
            p.setPlaybackSpeed(2f)
            showSticky("2배속 ▶▶")
            sendCancel()
        }
    })

    fun onTouch(ev: MotionEvent): Boolean {
        detector.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                mode = Mode.NONE
                downX = ev.x
                downY = ev.y
                eligible = isInGestureArea(ev.y)
                return false
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (mode == Mode.NONE) eligible = false
            MotionEvent.ACTION_MOVE -> {
                if (mode == Mode.NONE && eligible) {
                    val dx = ev.x - downX
                    val dy = ev.y - downY
                    if (abs(dx) > slop && abs(dx) > abs(dy) * 1.5f) {
                        beginSeek()
                    } else if (abs(dy) > slop && abs(dy) > abs(dx) * 1.5f) {
                        if (downX > playerView.width / 2f) beginVolume() else beginBrightness()
                    }
                    if (mode != Mode.NONE) sendCancel()
                }
                when (mode) {
                    Mode.SEEK -> updateSeek(ev.x - downX)
                    Mode.VOLUME -> updateVolume(downY - ev.y)
                    Mode.BRIGHTNESS -> updateBrightness(downY - ev.y)
                    else -> Unit
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasActive = mode != Mode.NONE
                when (mode) {
                    Mode.SEEK -> {
                        if (ev.actionMasked == MotionEvent.ACTION_UP) player()?.seekTo(seekTarget)
                        delayHide()
                    }
                    Mode.SPEED -> {
                        player()?.setPlaybackSpeed(speedBeforeLongPress)
                        show("${formatSpeed(speedBeforeLongPress)}배속")
                    }
                    Mode.VOLUME, Mode.BRIGHTNESS -> delayHide()
                    Mode.NONE -> Unit
                }
                mode = Mode.NONE
                return wasActive
            }
        }
        return mode != Mode.NONE
    }

    /** 상태 표시줄 근처와, 컨트롤이 보일 때 하단 탐색 바 영역에서는 제스처를 시작하지 않음. */
    private fun isInGestureArea(y: Float): Boolean {
        val h = playerView.height
        if (y < 40 * density) return false
        if (playerView.isControllerFullyVisible && y > h - 140 * density) return false
        return true
    }

    private fun sendCancel() {
        val now = SystemClock.uptimeMillis()
        val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, downX, downY, 0)
        cancelChildren(cancel)
        cancel.recycle()
    }

    // ---- 앞뒤 이동 ----
    private fun beginSeek() {
        val p = player() ?: return
        if (!p.isCurrentMediaItemSeekable) return
        mode = Mode.SEEK
        startPosition = p.currentPosition
        seekTarget = startPosition
    }

    private fun updateSeek(dx: Float) {
        val p = player() ?: return
        // 화면 너비만큼 밀면 2분 이동
        val delta = (dx / playerView.width.coerceAtLeast(1) * 120_000).toLong()
        val duration = p.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        seekTarget = (startPosition + delta).coerceIn(0, duration)
        val sign = if (delta >= 0) "+" else "-"
        val total = if (duration == Long.MAX_VALUE) "" else " / ${formatTime(duration)}"
        showSticky("$sign${formatTime(abs(seekTarget - startPosition))}\n${formatTime(seekTarget)}$total")
    }

    // ---- 볼륨 ----
    private fun beginVolume() {
        mode = Mode.VOLUME
        startVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
    }

    private fun updateVolume(dyUp: Float) {
        val range = playerView.height * 0.7f
        val v = (startVolume + dyUp / range * maxVolume).coerceIn(0f, maxVolume.toFloat())
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, v.roundToInt(), 0)
        val pct = (v / maxVolume * 100).roundToInt()
        showSticky(if (pct == 0) "🔇 음소거" else "🔊 볼륨 $pct%")
    }

    // ---- 밝기 (이 화면에서만 적용) ----
    private fun beginBrightness() {
        mode = Mode.BRIGHTNESS
        val current = activity.window.attributes.screenBrightness
        startBrightness = if (current >= 0f) current else runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
        }.getOrDefault(0.5f)
    }

    private fun updateBrightness(dyUp: Float) {
        val range = playerView.height * 0.7f
        val b = (startBrightness + dyUp / range).coerceIn(0.01f, 1f)
        val attrs = activity.window.attributes
        attrs.screenBrightness = b
        activity.window.attributes = attrs
        showSticky("☀ 밝기 ${(b * 100).roundToInt()}%")
    }

    // ---- 표시 ----
    private fun show(text: String) {
        showSticky(text)
        delayHide()
    }

    private fun showSticky(text: String) {
        handler.removeCallbacks(hideIndicator)
        indicator.text = text
        indicator.visibility = View.VISIBLE
    }

    private fun delayHide() {
        handler.removeCallbacks(hideIndicator)
        handler.postDelayed(hideIndicator, 700)
    }

    private fun formatSpeed(s: Float) = if (s % 1f == 0f) s.toInt().toString() else s.toString()
}
