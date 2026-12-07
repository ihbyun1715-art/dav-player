package app.davplayer.media

import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl

/**
 * NAS 원격 스트리밍용 버퍼 설정 (ExoPlayer 기본값보다 넉넉하게).
 * - 재생 중 최대 3분까지 미리 받아 둠 → 순간적인 속도 저하를 흡수
 * - 끊긴 뒤에는 10초를 모은 다음 다시 재생 → 1~2초마다 멈추는 '찔끔 재생' 방지
 * - 지나간 30초는 버리지 않음 → 조금 뒤로 감기 시 다시 받지 않음
 */
object Buffering {
    fun videoLoadControl(): LoadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            /* minBufferMs = */ 60_000,
            /* maxBufferMs = */ 180_000,
            /* bufferForPlaybackMs = */ 2_500,
            /* bufferForPlaybackAfterRebufferMs = */ 10_000,
        )
        .setTargetBufferBytes(160 * 1024 * 1024) // 고화질 영상도 충분히 담도록 최대 160MB
        .setPrioritizeTimeOverSizeThresholds(true)
        .setBackBuffer(30_000, true)
        .build()

    fun audioLoadControl(): LoadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(60_000, 300_000, 1_500, 5_000)
        .setBackBuffer(30_000, true)
        .build()
}
