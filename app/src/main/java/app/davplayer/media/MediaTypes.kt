package app.davplayer.media

enum class MediaKind { FOLDER, AUDIO, VIDEO, SUBTITLE, IMAGE, OTHER }

object MediaTypes {
    private val AUDIO = setOf("mp3", "flac", "m4a", "aac", "ogg", "oga", "opus", "wav", "mka", "alac", "aiff", "aif")
    private val VIDEO = setOf("mp4", "m4v", "mkv", "webm", "mov", "avi", "ts", "m2ts", "mts", "3gp", "flv", "wmv", "mpg", "mpeg")
    private val SUBTITLE = setOf("srt", "smi", "sami", "ass", "ssa", "vtt")
    private val IMAGE = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif")
    private val COVER_NAMES = setOf("cover", "folder", "front", "album", "albumart", "albumartsmall")

    fun ext(name: String): String = name.substringAfterLast('.', "").lowercase()

    fun baseName(name: String): String = if ('.' in name) name.substringBeforeLast('.') else name

    fun kindOf(name: String, isDir: Boolean): MediaKind = when {
        isDir -> MediaKind.FOLDER
        ext(name) in AUDIO -> MediaKind.AUDIO
        ext(name) in VIDEO -> MediaKind.VIDEO
        ext(name) in SUBTITLE -> MediaKind.SUBTITLE
        ext(name) in IMAGE -> MediaKind.IMAGE
        else -> MediaKind.OTHER
    }

    fun isCoverImage(name: String): Boolean =
        kindOf(name, false) == MediaKind.IMAGE && baseName(name).lowercase() in COVER_NAMES
}
