package app.davplayer.media

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import app.davplayer.webdav.DavEntry

object AudioQueue {
    /** 폴더의 음악 파일들로 재생목록을 만듭니다. cover.jpg / folder.jpg 가 있으면 앨범아트로 사용. */
    fun build(entries: List<DavEntry>): List<MediaItem> {
        val cover = entries.firstOrNull { MediaTypes.isCoverImage(it.name) }?.url?.toString()
        return entries.filter { it.kind == MediaKind.AUDIO }.map { e ->
            val url = e.url.toString()
            MediaItem.Builder()
                .setMediaId(url)
                .setUri(url)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        // title 은 비워 둬서 음원 태그(ID3 등)의 제목이 우선되도록 함
                        .setDisplayTitle(MediaTypes.baseName(e.name))
                        .apply { if (cover != null) setArtworkUri(Uri.parse(cover)) }
                        .build()
                )
                .build()
        }
    }
}
