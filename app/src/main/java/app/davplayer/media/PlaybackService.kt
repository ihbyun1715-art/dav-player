package app.davplayer.media

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import app.davplayer.App
import app.davplayer.ui.MainActivity
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import java.util.concurrent.Executors

/**
 * 음악 재생 서비스. 앱을 닫거나 화면을 꺼도 계속 재생되고,
 * 알림창·잠금화면·블루투스 버튼으로 제어할 수 있습니다.
 */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val app = application as App
        val dataSourceFactory = DefaultDataSource.Factory(this, OkHttpDataSource.Factory(app.http.callFactory))

        val renderers = DefaultRenderersFactory(this)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        val player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setLoadControl(Buffering.audioLoadControl())
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true) // 이어폰 뽑으면 일시정지
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        // 이퀄라이저 등 음장 효과 연결
        app.effects.attach(player.audioSessionId)
        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) = app.effects.attach(audioSessionId)
        })

        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        // cover.jpg 같은 앨범아트도 NAS 인증을 거쳐 불러오도록 같은 데이터소스 사용
        val bitmapLoader = DataSourceBitmapLoader(
            MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor()),
            dataSourceFactory,
        )

        session = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            .setBitmapLoader(bitmapLoader)
            .setCallback(object : MediaSession.Callback {
                // 컨트롤러가 보낸 MediaItem 은 URI 가 빠져 있으므로 mediaId(=주소)로 복원
                override fun onAddMediaItems(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    mediaItems: MutableList<MediaItem>,
                ): ListenableFuture<MutableList<MediaItem>> =
                    Futures.immediateFuture(
                        mediaItems.map { it.buildUpon().setUri(it.mediaId).build() }.toMutableList()
                    )
            })
            .build()

        setMediaNotificationProvider(object : DefaultMediaNotificationProvider(this) {
            // 태그가 없는 파일은 파일 이름을 제목으로 표시
            override fun getNotificationContentTitle(metadata: MediaMetadata): CharSequence? =
                metadata.title ?: metadata.displayTitle
        })
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        session?.run {
            (application as App).effects.detach((player as ExoPlayer).audioSessionId)
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
