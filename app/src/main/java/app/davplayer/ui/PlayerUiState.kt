package app.davplayer.ui

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.media3.common.Player
import app.davplayer.App
import app.davplayer.media.PlaybackErrors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** MediaController 상태를 Compose 가 관찰할 수 있게 옮겨 담은 것. */
class PlayerUiState {
    var hasMedia by mutableStateOf(false)
    var title by mutableStateOf("")
    var subtitle by mutableStateOf("")
    var artworkData by mutableStateOf<ByteArray?>(null)
    var artworkUri by mutableStateOf<Uri?>(null)
    var isPlaying by mutableStateOf(false)
    var buffering by mutableStateOf(false)
    var position by mutableLongStateOf(0L)
    var duration by mutableLongStateOf(0L)
    var shuffle by mutableStateOf(false)
    var repeatMode by mutableIntStateOf(Player.REPEAT_MODE_OFF)
    var currentIndex by mutableIntStateOf(0)
    var queue by mutableStateOf<List<String>>(emptyList())
    var error by mutableStateOf<String?>(null)

    fun update(p: Player) {
        val md = p.mediaMetadata
        hasMedia = p.mediaItemCount > 0
        title = (md.title ?: md.displayTitle ?: "").toString()
        subtitle = listOfNotNull(md.artist, md.albumTitle).joinToString(" · ")
        if (!md.artworkData.contentEquals(artworkData)) artworkData = md.artworkData
        artworkUri = md.artworkUri
        isPlaying = p.isPlaying
        buffering = p.playbackState == Player.STATE_BUFFERING
        shuffle = p.shuffleModeEnabled
        repeatMode = p.repeatMode
        currentIndex = p.currentMediaItemIndex
        queue = (0 until p.mediaItemCount).map { i ->
            val m = p.getMediaItemAt(i).mediaMetadata
            (m.title ?: m.displayTitle ?: "").toString()
        }
        error = p.playerError?.let { "재생 오류: ${PlaybackErrors.describe(it)}" }
        position = p.currentPosition
        duration = p.duration.coerceAtLeast(0L)
    }

    fun reset() {
        hasMedia = false
        queue = emptyList()
    }
}

@Composable
fun rememberPlayerUiState(player: Player?): PlayerUiState {
    val state = remember { PlayerUiState() }
    DisposableEffect(player) {
        if (player == null) {
            state.reset()
            onDispose { }
        } else {
            val listener = object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) = state.update(player)
            }
            state.update(player)
            player.addListener(listener)
            onDispose { player.removeListener(listener) }
        }
    }
    LaunchedEffect(player) {
        while (player != null) {
            state.position = player.currentPosition
            state.duration = player.duration.coerceAtLeast(0L)
            delay(500)
        }
    }
    return state
}

fun Player.togglePlayPause() {
    when {
        playbackState == Player.STATE_ENDED -> {
            seekToDefaultPosition(0)
            play()
        }
        playbackState == Player.STATE_IDLE -> {
            prepare()
            play()
        }
        isPlaying -> pause()
        else -> play()
    }
}

/** 음원에 들어있는 앨범아트 → 없으면 폴더의 cover.jpg → 없으면 음표 아이콘. */
@Composable
fun Artwork(data: ByteArray?, uri: Uri?, modifier: Modifier = Modifier) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, data, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = data ?: uri?.let { App.instance.http.fetchBytes(it.toString()) }
                bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
            }.getOrNull()
        }
    }
    val bmp = bitmap
    if (bmp != null) {
        Image(bmp, contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
    } else {
        Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
            Icon(
                Icons.Filled.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxSize(0.4f),
            )
        }
    }
}
