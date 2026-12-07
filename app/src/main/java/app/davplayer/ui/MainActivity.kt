package app.davplayer.ui

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.davplayer.media.AudioQueue
import app.davplayer.media.MediaKind
import app.davplayer.media.PlaybackService
import app.davplayer.video.VideoPlayerActivity
import app.davplayer.webdav.DavEntry
import com.google.common.util.concurrent.ListenableFuture

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val controller = mutableStateOf<MediaController?>(null)

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        askNotificationPermission()
        setContent {
            DavTheme {
                AppRoot(
                    vm = vm,
                    player = controller.value,
                    onPlayAudio = ::playAudio,
                    onPlayVideo = ::playVideo,
                    onPlayFolder = { url ->
                        if (controller.value == null) toast("플레이어를 준비하는 중이에요. 잠시 후 다시 눌러 주세요.")
                        else vm.playFolderRecursive(url, ::enqueue)
                    },
                    onUnsupported = { toast("재생할 수 없는 파일이에요: ${it.name}") },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        controllerFuture = future
        future.addListener(
            { controller.value = runCatching { future.get() }.getOrNull() },
            ContextCompat.getMainExecutor(this),
        )
    }

    override fun onStop() {
        controller.value = null
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        super.onStop()
    }

    private fun playAudio(entries: List<DavEntry>, start: DavEntry?) {
        val c = controller.value ?: return toast("플레이어를 준비하는 중이에요. 잠시 후 다시 눌러 주세요.")
        val items = AudioQueue.build(entries)
        if (items.isEmpty()) return
        val audio = entries.filter { it.kind == MediaKind.AUDIO }
        val index = start?.let { audio.indexOf(it) }?.coerceAtLeast(0) ?: 0
        c.setMediaItems(items, index, 0L)
        c.repeatMode = if (c.repeatMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_OFF else c.repeatMode
        c.prepare()
        c.play()
    }

    private fun enqueue(items: List<MediaItem>, append: Boolean) {
        val c = controller.value ?: return
        if (append) {
            c.addMediaItems(items)
        } else {
            c.setMediaItems(items, 0, 0L)
            c.prepare()
            c.play()
        }
    }

    private fun playVideo(entries: List<DavEntry>, start: DavEntry) {
        controller.value?.pause() // 음악이 나오고 있으면 멈춤
        val videos = entries.filter { it.kind == MediaKind.VIDEO }
        val subs = entries.filter { it.kind == MediaKind.SUBTITLE }
        startActivity(
            Intent(this, VideoPlayerActivity::class.java)
                .putStringArrayListExtra(VideoPlayerActivity.EXTRA_URLS, ArrayList(videos.map { it.url.toString() }))
                .putExtra(VideoPlayerActivity.EXTRA_INDEX, videos.indexOf(start).coerceAtLeast(0))
                .putStringArrayListExtra(VideoPlayerActivity.EXTRA_SUBS, ArrayList(subs.map { it.url.toString() }))
        )
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
