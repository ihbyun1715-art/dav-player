package app.davplayer.media

import android.content.Context
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import kotlin.math.ln

/**
 * 음장 조절: 이퀄라이저 + 저음 강화 + 공간감(가상 서라운드).
 * 음악 서비스와 영상 플레이어의 오디오 세션에 같은 설정을 적용하고, 설정은 저장해 둡니다.
 */
class AudioEffects(context: Context) {

    private class Effects(val eq: Equalizer?, val bass: BassBoost?, val virt: Virtualizer?)

    private val prefs = context.getSharedPreferences("audio_effects", Context.MODE_PRIVATE)
    private val sessions = linkedMapOf<Int, Effects>()

    var enabled by mutableStateOf(prefs.getBoolean(K_ENABLED, false))
        private set
    /** 기기 이퀄라이저 밴드의 중심 주파수(Hz). 재생이 시작되어야 알 수 있음. */
    var bands by mutableStateOf<List<Int>>(emptyList())
        private set
    /** 밴드 조절 범위 (밀리벨, 보통 -1500..1500 = ±15dB) */
    var levelRange by mutableStateOf(-1500..1500)
        private set
    var levels by mutableStateOf<List<Int>>(emptyList())
        private set
    var bassStrength by mutableIntStateOf(prefs.getInt(K_BASS, 0))
        private set
    var virtualizerStrength by mutableIntStateOf(prefs.getInt(K_VIRT, 0))
        private set
    var presetName by mutableStateOf(prefs.getString(K_PRESET, FLAT) ?: FLAT)
        private set
    var bassSupported by mutableStateOf(true)
        private set
    var virtualizerSupported by mutableStateOf(true)
        private set
    var devicePresets by mutableStateOf<List<String>>(emptyList())
        private set

    val presetNames: List<String> get() = CURVES.keys.toList() + devicePresets.map { DEVICE_PREFIX + it }

    fun attach(sessionId: Int) {
        if (sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId == 0 || sessions.containsKey(sessionId)) return
        val eq = runCatching { Equalizer(0, sessionId) }.getOrNull()
        val bass = runCatching { BassBoost(0, sessionId) }.getOrNull()
        val virt = runCatching { Virtualizer(0, sessionId) }.getOrNull()
        val e = Effects(eq, bass, virt)
        sessions[sessionId] = e

        if (eq != null && bands.isEmpty()) {
            runCatching {
                val n = eq.numberOfBands.toInt()
                bands = (0 until n).map { eq.getCenterFreq(it.toShort()) / 1000 }
                val r = eq.bandLevelRange
                levelRange = r[0].toInt()..r[1].toInt()
                devicePresets = (0 until eq.numberOfPresets.toInt()).map { eq.getPresetName(it.toShort()) }
                val saved = prefs.getString(K_LEVELS, null)?.split(',')?.mapNotNull { it.toIntOrNull() }
                levels = if (saved != null && saved.size == n) saved else curveLevels(presetName) ?: List(n) { 0 }
            }
        }
        bassSupported = bass?.strengthSupported == true
        virtualizerSupported = virt?.strengthSupported == true
        apply(e)
    }

    fun detach(sessionId: Int) {
        sessions.remove(sessionId)?.let { e ->
            runCatching { e.eq?.release() }
            runCatching { e.bass?.release() }
            runCatching { e.virt?.release() }
        }
    }

    fun updateEnabled(on: Boolean) {
        enabled = on
        save(); applyAll()
    }

    fun updateLevel(band: Int, millibel: Int) {
        if (band !in levels.indices) return
        levels = levels.toMutableList().also { it[band] = millibel.coerceIn(levelRange) }
        presetName = CUSTOM
        save(); applyAll()
    }

    fun updateBass(strength: Int) {
        bassStrength = strength.coerceIn(0, 1000)
        save(); applyAll()
    }

    fun updateVirtualizer(strength: Int) {
        virtualizerStrength = strength.coerceIn(0, 1000)
        save(); applyAll()
    }

    fun selectPreset(name: String) {
        val newLevels = if (name.startsWith(DEVICE_PREFIX)) deviceLevels(name.removePrefix(DEVICE_PREFIX)) else curveLevels(name)
        if (newLevels != null) levels = newLevels
        presetName = name
        if (!enabled) enabled = true
        save(); applyAll()
    }

    private fun applyAll() = sessions.values.forEach(::apply)

    private fun apply(e: Effects) {
        runCatching {
            e.eq?.let { eq ->
                if (enabled) levels.forEachIndexed { i, l -> eq.setBandLevel(i.toShort(), l.toShort()) }
                eq.enabled = enabled
            }
        }
        runCatching {
            e.bass?.let { b ->
                if (b.strengthSupported) b.setStrength(bassStrength.toShort())
                b.enabled = enabled && bassStrength > 0
            }
        }
        runCatching {
            e.virt?.let { v ->
                if (v.strengthSupported) v.setStrength(virtualizerStrength.toShort())
                v.enabled = enabled && virtualizerStrength > 0
            }
        }
    }

    private fun save() {
        prefs.edit()
            .putBoolean(K_ENABLED, enabled)
            .putString(K_LEVELS, levels.joinToString(","))
            .putInt(K_BASS, bassStrength)
            .putInt(K_VIRT, virtualizerStrength)
            .putString(K_PRESET, presetName)
            .apply()
    }

    private fun deviceLevels(name: String): List<Int>? {
        val eq = sessions.values.firstNotNullOfOrNull { it.eq } ?: return null
        val idx = devicePresets.indexOf(name).takeIf { it >= 0 } ?: return null
        return runCatching {
            eq.usePreset(idx.toShort())
            bands.indices.map { eq.getBandLevel(it.toShort()).toInt() }
        }.getOrNull()
    }

    /** 주파수별 dB 곡선을 이 기기의 밴드 중심 주파수에 맞게 보간 (로그 주파수 기준). */
    private fun curveLevels(name: String): List<Int>? {
        val curve = CURVES[name] ?: return null
        if (bands.isEmpty()) return null
        return bands.map { hz ->
            val db = interpolate(curve, hz.toDouble())
            (db * 100).toInt().coerceIn(levelRange)
        }
    }

    private fun interpolate(points: List<Pair<Int, Double>>, hz: Double): Double {
        if (hz <= points.first().first) return points.first().second
        if (hz >= points.last().first) return points.last().second
        for (i in 0 until points.lastIndex) {
            val (f1, d1) = points[i]
            val (f2, d2) = points[i + 1]
            if (hz in f1.toDouble()..f2.toDouble()) {
                val t = (ln(hz) - ln(f1.toDouble())) / (ln(f2.toDouble()) - ln(f1.toDouble()))
                return d1 + (d2 - d1) * t
            }
        }
        return 0.0
    }

    companion object {
        const val FLAT = "플랫"
        const val CUSTOM = "사용자 설정"
        private const val DEVICE_PREFIX = "기기: "
        private const val K_ENABLED = "enabled"
        private const val K_LEVELS = "levels"
        private const val K_BASS = "bass"
        private const val K_VIRT = "virtualizer"
        private const val K_PRESET = "preset"

        /** 앱 기본 프리셋: (주파수 Hz, dB) */
        private val CURVES: Map<String, List<Pair<Int, Double>>> = linkedMapOf(
            FLAT to listOf(60 to 0.0, 14000 to 0.0),
            "저음 강조" to listOf(40 to 6.0, 100 to 5.0, 250 to 2.0, 1000 to 0.0, 4000 to 0.0, 14000 to 1.0),
            "중저음 + 또렷한 보컬" to listOf(50 to 4.0, 150 to 4.0, 400 to 1.0, 1000 to 0.0, 2500 to 2.5, 5000 to 1.0, 14000 to 0.0),
            "보컬 강조" to listOf(60 to -2.0, 250 to 0.0, 1000 to 2.0, 2500 to 4.0, 6000 to 1.0, 14000 to 0.0),
            "고음 부드럽게" to listOf(60 to 1.0, 1000 to 0.0, 3000 to -1.0, 8000 to -4.0, 14000 to -5.0),
            "작은 볼륨 (라우드니스)" to listOf(40 to 6.0, 120 to 4.0, 500 to 0.0, 3000 to 0.0, 10000 to 3.0, 14000 to 4.0),
            "락" to listOf(60 to 4.0, 250 to 2.0, 1000 to -1.0, 3000 to 2.0, 8000 to 3.0, 14000 to 3.0),
            "클래식" to listOf(60 to 3.0, 250 to 1.0, 1000 to 0.0, 4000 to 1.0, 14000 to 3.0),
        )
    }
}
