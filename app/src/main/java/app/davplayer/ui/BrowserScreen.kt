@file:OptIn(ExperimentalMaterial3Api::class)

package app.davplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.davplayer.media.MediaKind
import app.davplayer.util.formatSize
import app.davplayer.webdav.DavEntry

@Composable
fun BrowserScreen(
    title: String,
    path: String,
    entries: List<DavEntry>,
    loading: Boolean,
    refreshing: Boolean,
    error: String?,
    onBack: () -> Unit,
    onHome: () -> Unit,
    onRefresh: () -> Unit,
    collectStatus: String?,
    onCancelCollect: () -> Unit,
    onPlayAll: (() -> Unit)?,
    onPlayFolder: (DavEntry) -> Unit,
    onOpen: (DavEntry) -> Unit,
) {
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            path,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "뒤로") }
                },
                actions = {
                    if (onPlayAll != null) IconButton(onClick = onPlayAll) { Icon(Icons.Filled.PlayArrow, "이 폴더 전체 재생 (하위 폴더 포함)") }
                    IconButton(onClick = onRefresh) { Icon(Icons.Filled.Refresh, "새로고침") }
                    IconButton(onClick = onHome) { Icon(Icons.Filled.Home, "서버 목록") }
                },
            )
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            when {
                loading -> Column(
                    Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator()
                    Text(
                        "NAS에서 목록을 받는 중…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                error != null && entries.isEmpty() -> Column(
                    Modifier.align(Alignment.Center).padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(error, textAlign = TextAlign.Center)
                    Button(onClick = onRefresh) { Text("다시 시도") }
                }
                entries.isEmpty() -> Text("빈 폴더예요", Modifier.align(Alignment.Center))
                else -> Column(Modifier.fillMaxSize()) {
                    if (refreshing) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
                    if (collectStatus != null) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.secondaryContainer)
                                .padding(start = 16.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                collectStatus,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onCancelCollect) { Text("그만 찾기") }
                        }
                    }
                    if (error != null) {
                        Text(
                            error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.errorContainer)
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(entries, key = { it.url.toString() }) { e ->
                            EntryRow(e, onPlayFolder = if (e.isDir) ({ onPlayFolder(e) }) else null) { onOpen(e) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EntryRow(e: DavEntry, onPlayFolder: (() -> Unit)?, onClick: () -> Unit) {
    val playable = e.kind == MediaKind.FOLDER || e.kind == MediaKind.AUDIO ||
        e.kind == MediaKind.VIDEO || e.kind == MediaKind.IMAGE
    ListItem(
        headlineContent = { Text(e.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = if (e.isDir || e.size < 0) null else {
            { Text(formatSize(e.size)) }
        },
        leadingContent = { Icon(iconFor(e.kind), contentDescription = null) },
        trailingContent = if (onPlayFolder != null) {
            {
                IconButton(onClick = onPlayFolder) {
                    Icon(Icons.Filled.PlayCircleOutline, "이 폴더 전체 재생 (하위 폴더 포함)")
                }
            }
        } else null,
        modifier = Modifier
            .clickable(onClick = onClick)
            .alpha(if (playable) 1f else 0.5f),
    )
}

private fun iconFor(kind: MediaKind): ImageVector = when (kind) {
    MediaKind.FOLDER -> Icons.Filled.Folder
    MediaKind.AUDIO -> Icons.Filled.MusicNote
    MediaKind.VIDEO -> Icons.Filled.Movie
    MediaKind.SUBTITLE -> Icons.Filled.Subtitles
    MediaKind.IMAGE -> Icons.Filled.Image
    MediaKind.OTHER -> Icons.Filled.Description
}
