package app.davplayer.video

import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import app.davplayer.App
import app.davplayer.R
import app.davplayer.media.Buffering
import app.davplayer.media.MediaTypes
import app.davplayer.media.Subtitles
import app.davplayer.util.formatTime
import app.davplayer.webdav.fileName
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * 영상 재생 화면.
 * - 같은 폴더의 외부 자막 자동 연결 (SMI/EUC-KR 포함), MKV 내장 자막·음성 트랙 선택
 * - 하단 톱니바퀴 메뉴에서 재생 속도(0.25x~2x) 변경
 * - 마지막 위치 기억 후 이어보기, 폴더 안 다음 영상 자동 재생
 */
class VideoPlayerActivity : ComponentActivity() {

    private lateinit var player: ExoPlayer
    private lateinit var playerView: PlayerView
    private lateinit var titleView: TextView
    private var gestures: VideoGestures? = null
    private val app get() = application as App

    private var urls: List<String> = emptyList()
    private var subtitleUrls: List<String> = emptyList()
    private var currentUrl: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_video)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        urls = intent.getStringArrayListExtra(EXTRA_URLS).orEmpty()
        subtitleUrls = intent.getStringArrayListExtra(EXTRA_SUBS).orEmpty()
        val startIndex = intent.getIntExtra(EXTRA_INDEX, 0).coerceIn(0, (urls.size - 1).coerceAtLeast(0))
        if (urls.isEmpty()) {
            finish()
            return
        }

        playerView = findViewById(R.id.player_view)
        titleView = findViewById(R.id.video_title)
        playerView.setShowSubtitleButton(true)
        playerView.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { visibility ->
            titleView.visibility = visibility
            if (visibility != View.VISIBLE) hideSystemBars()
        })

        player = buildPlayer()
        playerView.player = player
        player.addListener(listener)
        app.effects.attach(player.audioSessionId)

        gestures = VideoGestures(
            activity = this,
            playerView = playerView,
            player = { if (::player.isInitialized) player else null },
            indicator = findViewById(R.id.gesture_indicator),
            cancelChildren = { super.dispatchTouchEvent(it) },
        )

        startPlayback(startIndex)
        startPositionSaver()
    }

    private fun buildPlayer(): ExoPlayer {
        val dataSourceFactory = DefaultDataSource.Factory(this, OkHttpDataSource.Factory(app.http.callFactory))
        val renderers = DefaultRenderersFactory(this)
            .setEnableDecoderFallback(true)
            // 휴대폰 하드웨어 디코더를 먼저 쓰고, 지원하지 않는 코덱(AC3/DTS 등)만 FFmpeg 로 처리
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        return ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setLoadControl(Buffering.videoLoadControl())
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setPreferredTextLanguage("ko")
                    .setSelectUndeterminedTextLanguage(true)
                    .build()
            }
    }

    private fun item(url: String, subs: List<MediaItem.SubtitleConfiguration>): MediaItem =
        MediaItem.Builder()
            .setUri(url)
            .setMediaId(url)
            .setSubtitleConfigurations(subs)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(nameOf(url)).build())
            .build()

    private fun nameOf(url: String) = runCatching { url.toHttpUrl().fileName() }.getOrDefault(url)

    private suspend fun subtitlesFor(url: String): List<MediaItem.SubtitleConfiguration> {
        val subs = subtitleUrls.mapNotNull { runCatching { it.toHttpUrl() }.getOrNull() }
        val matched = Subtitles.matchFor(nameOf(url), subs)
        if (matched.isEmpty()) return emptyList()
        return Subtitles.prepare(this, app.http, matched)
    }

    private fun startPlayback(startIndex: Int) {
        lifecycleScope.launch {
            val items = urls.map { item(it, emptyList()) }.toMutableList()
            val first = urls[startIndex]
            items[startIndex] = item(first, subtitlesFor(first))

            val resumeAt = app.resume.get(first)
            currentUrl = first
            titleView.text = MediaTypes.baseName(nameOf(first))
            player.setMediaItems(items, startIndex, resumeAt)
            player.prepare()
            player.playWhenReady = true
            if (resumeAt > 0) toast("이어서 재생: ${formatTime(resumeAt)}")

            // 나머지 영상의 자막은 다음 화부터 순서대로 미리 준비
            val order = (startIndex + 1 until urls.size) + (0 until startIndex)
            for (i in order) {
                val subs = subtitlesFor(urls[i])
                if (subs.isNotEmpty() && i < player.mediaItemCount && i != player.currentMediaItemIndex) {
                    player.replaceMediaItem(i, item(urls[i], subs))
                }
            }
        }
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val previous = currentUrl
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && previous != null) {
                app.resume.clear(previous) // 끝까지 본 영상은 기록 삭제
            }
            val url = mediaItem?.mediaId ?: return
            currentUrl = url
            titleView.text = MediaTypes.baseName(nameOf(url))
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                val pos = app.resume.get(url)
                if (pos > 0) {
                    player.seekTo(pos)
                    toast("이어서 재생: ${formatTime(pos)}")
                }
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) currentUrl?.let { app.resume.clear(it) }
        }

        override fun onPlayerError(error: PlaybackException) {
            val hint = when (error.errorCode) {
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "서버가 파일 전송을 거부했어요 (권한 확인)."
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "네트워크 연결이 끊겼어요."
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES -> "이 기기가 지원하지 않는 코덱이에요."
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> "지원하지 않는 파일 형식이에요."
                else -> error.errorCodeName
            }
            Toast.makeText(this@VideoPlayerActivity, "재생 오류: $hint", Toast.LENGTH_LONG).show()
        }
    }

    private fun startPositionSaver() {
        lifecycleScope.launch {
            while (true) {
                delay(5_000)
                if (player.isPlaying) savePosition()
            }
        }
    }

    private fun savePosition() {
        val url = player.currentMediaItem?.mediaId ?: return
        app.resume.save(url, player.currentPosition, player.duration)
    }

    override fun onStop() {
        super.onStop()
        if (::player.isInitialized) {
            savePosition()
            player.pause()
        }
    }

    override fun onDestroy() {
        if (::player.isInitialized) {
            player.removeListener(listener)
            app.effects.detach(player.audioSessionId)
            player.release()
        }
        super.onDestroy()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val g = gestures
        if (g != null && g.onTouch(ev)) return true
        return super.dispatchTouchEvent(ev)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    companion object {
        const val EXTRA_URLS = "urls"
        const val EXTRA_INDEX = "index"
        const val EXTRA_SUBS = "subs"
    }
}
