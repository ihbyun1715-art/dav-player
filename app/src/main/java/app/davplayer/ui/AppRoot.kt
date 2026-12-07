package app.davplayer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.media3.common.Player
import app.davplayer.media.MediaKind
import app.davplayer.webdav.DavEntry
import okhttp3.HttpUrl

@Composable
fun AppRoot(
    vm: MainViewModel,
    player: Player?,
    onPlayAudio: (List<DavEntry>, DavEntry?) -> Unit,
    onPlayVideo: (List<DavEntry>, DavEntry) -> Unit,
    onPlayFolder: (HttpUrl) -> Unit,
    onUnsupported: (DavEntry) -> Unit,
) {
    val ps = rememberPlayerUiState(player)
    val servers by vm.servers.collectAsState()
    var viewer by remember { mutableStateOf<Pair<List<DavEntry>, Int>?>(null) }

    BackHandler(enabled = vm.canGoBack()) { vm.back() }

    Box(Modifier.fillMaxSize()) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().navigationBarsPadding()) {
                Box(Modifier.weight(1f)) {
                    when (val s = vm.screen) {
                        Screen.Servers -> ServersScreen(
                            servers = servers,
                            onOpen = vm::openServer,
                            onSave = vm::saveServer,
                            onDelete = vm::deleteServer,
                        )
                        is Screen.Browser -> BrowserScreen(
                            title = vm.titleOf(s),
                            path = vm.pathOf(s),
                            entries = vm.entries,
                            loading = vm.loading,
                            refreshing = vm.refreshing,
                            error = vm.error,
                            onBack = vm::back,
                            onHome = vm::goHome,
                            onRefresh = vm::refresh,
                            collectStatus = vm.collectStatus,
                            onCancelCollect = vm::cancelCollect,
                            onPlayAll = if (vm.entries.any { it.kind == MediaKind.AUDIO || it.isDir }) {
                                { onPlayFolder(s.url) }
                            } else null,
                            onPlayFolder = { e -> onPlayFolder(e.url) },
                            onOpen = { e ->
                                when (e.kind) {
                                    MediaKind.FOLDER -> vm.openFolder(e)
                                    MediaKind.AUDIO -> onPlayAudio(vm.entries, e)
                                    MediaKind.VIDEO -> onPlayVideo(vm.entries, e)
                                    MediaKind.IMAGE -> {
                                        val images = vm.entries.filter { it.kind == MediaKind.IMAGE }
                                        viewer = images to images.indexOf(e)
                                        Unit
                                    }
                                    else -> onUnsupported(e)
                                }
                            },
                        )
                    }
                }
                if (player != null && ps.hasMedia) {
                    MiniPlayer(ps, player, onOpen = { vm.showNowPlaying = true })
                }
            }
        }

        if (player != null && ps.hasMedia && vm.showNowPlaying) {
            NowPlayingScreen(ps, player, onClose = { vm.showNowPlaying = false })
        }

        viewer?.let { (images, index) ->
            ImageViewer(images, index, onClose = { viewer = null })
        }
    }
}
