package ca.skyfury.game.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Fully synthesized audio: zero audio assets, zero licensing risk.
 *  - SFX: PCM buffers rendered mathematically at startup (laser sweeps,
 *    noise explosions, cryo shimmer, EMP zap, pickup chimes...), played
 *    through a small pool of static AudioTracks.
 *  - Music + engine: a streaming AudioTrack fed by a step-sequencer
 *    (bass / arp / hats in A minor) whose tempo and intensity follow the
 *    game mode, mixed with a continuous jet-engine hum.
 * Separate gain stages for music, SFX and engine, per the settings screen.
 */
class AudioEngine {
    companion object {
        const val SR = 22050
        const val MODE_OFF = 0
        const val MODE_MENU = 1
        const val MODE_GAME = 2
        const val MODE_BOSS = 3
    }

    @Volatile var musicVolume = 0.7f
    @Volatile var sfxVolume = 0.9f
    @Volatile var engineVolume = 0.5f
    @Volatile var musicMode = MODE_OFF

    private val sfxTracks = HashMap<String, AudioTrack>()
    private var streamTrack: AudioTrack? = null
    private var synthThread: Thread? = null
    @Volatile private var running = false
    private val rnd = Random(7)

    // ------------------------------------------------------------ lifecycle

    fun start() {
        if (running) return
        // Audio must never take the game down: any device quirk here just
        // leaves the game silent.
        try {
            buildSfx()
            val minBuf = AudioTrack.getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(SR).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(maxOf(minBuf, SR / 2))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            streamTrack = track
            running = true
            track.play()
            synthThread = Thread({ synthLoop(track) }, "skyfury-audio").apply { isDaemon = true; start() }
        } catch (e: Exception) {
            running = false
        }
    }

    fun stop() {
        running = false
        try { synthThread?.join(300) } catch (e: InterruptedException) { }
        synthThread = null
        streamTrack?.let { try { it.stop() } catch (e: Exception) { }; it.release() }
        streamTrack = null
        for ((_, t) in sfxTracks) { try { it_release(t) } catch (e: Exception) { } }
        sfxTracks.clear()
    }

    private fun it_release(t: AudioTrack) { t.stop(); t.release() }

    // ------------------------------------------------------------ SFX synth

    private fun putSfx(id: String, make: () -> ShortArray) {
        try { sfxTracks[id] = staticTrack(make()) } catch (e: Exception) { /* skip this sound */ }
    }

    private fun buildSfx() {
        putSfx("laser") { renderLaser() }
        putSfx("plasma") { renderPlasma() }
        putSfx("explosion") { renderExplosion(0.55f, 1f) }
        putSfx("explosion_big") { renderExplosion(1.05f, 1f) }
        putSfx("freeze") { renderFreeze() }
        putSfx("emp") { renderEmp() }
        putSfx("lightning") { renderLightning() }
        putSfx("pickup") { renderPickup() }
        putSfx("hit") { renderHit() }
        putSfx("dash") { renderDash() }
        putSfx("ui") { renderUi() }
        putSfx("alarm") { renderAlarm() }
        putSfx("victory") { renderMelody(floatArrayOf(440f, 554f, 659f, 880f), 0.16f) }
        putSfx("defeat") { renderMelody(floatArrayOf(392f, 330f, 262f, 196f), 0.22f) }
    }

    private fun staticTrack(pcm: ShortArray): AudioTrack {
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(SR).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(pcm.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        track.write(pcm, 0, pcm.size)
        return track
    }

    fun playSfx(id: String) {
        if (!running) return
        val t = sfxTracks[id] ?: return
        try {
            t.setVolume(sfxVolume.coerceIn(0f, 1f))
            if (t.playState == AudioTrack.PLAYSTATE_PLAYING) {
                t.pause()
                t.flush()
                t.setPlaybackHeadPosition(0)
            }
            t.play()
        } catch (e: Exception) { /* audio is best-effort */ }
    }

    private fun env(i: Int, n: Int, attack: Float = 0.01f): Float {
        val t = i.toFloat() / n
        return if (t < attack) t / attack else exp(-4.5f * (t - attack)).toFloat()
    }

    private fun toPcm(samples: FloatArray, gain: Float): ShortArray {
        val out = ShortArray(samples.size)
        for (i in samples.indices) {
            out[i] = (samples[i].coerceIn(-1f, 1f) * gain * 32767f).toInt().toShort()
        }
        return out
    }

    private fun renderLaser(): ShortArray {
        val n = (SR * 0.10f).toInt()
        val s = FloatArray(n)
        var phase = 0.0
        for (i in 0 until n) {
            val f = 920.0 - 640.0 * (i.toDouble() / n)
            phase += 2.0 * PI * f / SR
            val sq = if (sin(phase) > 0) 0.55 else -0.55
            s[i] = (sq * 0.6 + sin(phase) * 0.4).toFloat() * env(i, n)
        }
        return toPcm(s, 0.5f)
    }

    private fun renderPlasma(): ShortArray {
        val n = (SR * 0.16f).toInt()
        val s = FloatArray(n)
        var phase = 0.0
        for (i in 0 until n) {
            val f = 300.0 - 200.0 * (i.toDouble() / n)
            phase += 2.0 * PI * f / SR
            s[i] = (sin(phase) * 0.8 + sin(phase * 2.01) * 0.3).toFloat() * env(i, n)
        }
        return toPcm(s, 0.55f)
    }

    private fun renderExplosion(dur: Float, gain: Float): ShortArray {
        val n = (SR * dur).toInt()
        val s = FloatArray(n)
        var lp = 0f
        var phase = 0.0
        for (i in 0 until n) {
            val t = i.toFloat() / n
            val noise = (rnd.nextFloat() * 2f - 1f)
            lp += (noise - lp) * (0.28f - 0.2f * t)
            val f = 68.0 - 34.0 * t
            phase += 2.0 * PI * f / SR
            s[i] = (lp * 1.1f + sin(phase).toFloat() * 0.55f) * exp(-3.2f * t)
        }
        return toPcm(s, 0.8f * gain)
    }

    private fun renderFreeze(): ShortArray {
        val n = (SR * 0.5f).toInt()
        val s = FloatArray(n)
        var phase = 0.0
        for (i in 0 until n) {
            val t = i.toFloat() / n
            val f = 2500.0 - 1400.0 * t
            phase += 2.0 * PI * f / SR
            val shimmer = sin(phase * 1.5 + sin(i * 0.05) * 2.0)
            s[i] = (sin(phase) * 0.5 + shimmer * 0.22).toFloat() * env(i, n, 0.02f)
        }
        return toPcm(s, 0.5f)
    }

    private fun renderEmp(): ShortArray {
        val n = (SR * 0.42f).toInt()
        val s = FloatArray(n)
        var phase = 0.0
        for (i in 0 until n) {
            val t = i.toFloat() / n
            val f = 420.0 - 360.0 * t
            phase += 2.0 * PI * f / SR
            val saw = (2.0 * (phase / (2.0 * PI) - kotlin.math.floor(phase / (2.0 * PI) + 0.5))).toFloat()
            s[i] = saw * 0.5f * env(i, n) + sin(phase * 3.7).toFloat() * 0.16f * env(i, n)
        }
        return toPcm(s, 0.55f)
    }

    private fun renderLightning(): ShortArray {
        val n = (SR * 0.28f).toInt()
        val s = FloatArray(n)
        var prev = 0f
        for (i in 0 until n) {
            val noise = rnd.nextFloat() * 2f - 1f
            val hp = noise - prev
            prev = noise
            s[i] = hp * 0.8f * env(i, n, 0.005f)
        }
        return toPcm(s, 0.6f)
    }

    private fun renderPickup(): ShortArray {
        val n = (SR * 0.16f).toInt()
        val s = FloatArray(n)
        for (i in 0 until n) {
            val f = if (i < n / 2) 660.0 else 990.0
            s[i] = sin(2.0 * PI * f * i / SR).toFloat() * env(i, n, 0.02f)
        }
        return toPcm(s, 0.5f)
    }

    private fun renderHit(): ShortArray {
        val n = (SR * 0.16f).toInt()
        val s = FloatArray(n)
        var phase = 0.0
        for (i in 0 until n) {
            phase += 2.0 * PI * 130.0 / SR
            val noise = (rnd.nextFloat() * 2f - 1f) * 0.4f
            s[i] = (sin(phase).toFloat() * 0.7f + noise) * env(i, n, 0.005f)
        }
        return toPcm(s, 0.6f)
    }

    private fun renderDash(): ShortArray {
        val n = (SR * 0.22f).toInt()
        val s = FloatArray(n)
        var lp = 0f
        for (i in 0 until n) {
            val t = i.toFloat() / n
            val noise = rnd.nextFloat() * 2f - 1f
            lp += (noise - lp) * (0.05f + 0.5f * t)
            s[i] = lp * env(i, n, 0.15f) * 1.4f
        }
        return toPcm(s, 0.5f)
    }

    private fun renderUi(): ShortArray {
        val n = (SR * 0.06f).toInt()
        val s = FloatArray(n)
        for (i in 0 until n) s[i] = sin(2.0 * PI * 740.0 * i / SR).toFloat() * env(i, n, 0.01f)
        return toPcm(s, 0.4f)
    }

    private fun renderAlarm(): ShortArray {
        val n = (SR * 0.55f).toInt()
        val s = FloatArray(n)
        for (i in 0 until n) {
            val f = if ((i * 4 / SR) % 2 == 0) 520.0 else 392.0
            val sq = if (sin(2.0 * PI * f * i / SR) > 0) 0.4 else -0.4
            s[i] = sq.toFloat() * env(i, n, 0.01f)
        }
        return toPcm(s, 0.45f)
    }

    private fun renderMelody(notes: FloatArray, noteDur: Float): ShortArray {
        val per = (SR * noteDur).toInt()
        val n = per * notes.size
        val s = FloatArray(n)
        for (k in notes.indices) {
            for (i in 0 until per) {
                val idx = k * per + i
                s[idx] = (sin(2.0 * PI * notes[k] * i / SR) * 0.7 +
                    sin(2.0 * PI * notes[k] * 2.0 * i / SR) * 0.2).toFloat() * env(i, per, 0.02f)
            }
        }
        return toPcm(s, 0.5f)
    }

    // ------------------------------------------------------------ music + engine stream

    private val bassRoots = doubleArrayOf(55.0, 43.65, 65.41, 49.0) // A1 F1 C2 G1
    private val arpNotes = doubleArrayOf(220.0, 261.63, 329.63, 440.0, 523.25, 659.25)
    private val arpPattern = intArrayOf(0, 2, 4, 3, 5, 4, 2, 1, 0, 2, 4, 5, 4, 2, 3, 1)

    private fun synthLoop(track: AudioTrack) {
        val chunk = 1024
        val buf = ShortArray(chunk)
        var samplePos = 0L
        var enginePhase = 0.0
        var noiseLp = 0f
        val seqRnd = Random(99)
        var lastBar = -1
        var arpSeed = 0
        while (running) {
            val mode = musicMode
            val bpm = when (mode) { MODE_BOSS -> 142.0; MODE_GAME -> 128.0; MODE_MENU -> 104.0; else -> 0.0 }
            for (i in 0 until chunk) {
                val t = samplePos.toDouble() / SR
                var v = 0.0
                // engine hum (only in game modes)
                if (mode == MODE_GAME || mode == MODE_BOSS) {
                    val ef = 54.0 + sin(t * 1.4) * 4.0
                    enginePhase += 2.0 * PI * ef / SR
                    val saw = 2.0 * (enginePhase / (2.0 * PI) - kotlin.math.floor(enginePhase / (2.0 * PI) + 0.5))
                    noiseLp += ((seqRnd.nextFloat() * 2f - 1f) - noiseLp) * 0.06f
                    v += (saw * 0.16 + noiseLp * 0.10) * engineVolume
                }
                if (bpm > 0.0 && musicVolume > 0.001f) {
                    val stepsPerSec = bpm / 60.0 * 4.0 // 16th notes
                    val stepPos = t * stepsPerSec
                    val step = stepPos.toInt()
                    val stepFrac = stepPos - step
                    val bar = (step / 16) % 4
                    if (bar != lastBar) { lastBar = bar; arpSeed = seqRnd.nextInt(6) }
                    val root = bassRoots[bar]
                    // bass on 8ths
                    if (step % 2 == 0) {
                        val bt = stepFrac * 0.5
                        v += sin(2.0 * PI * root * 2.0 * bt) * exp(-bt * 5.0) * 0.34 * musicVolume
                    }
                    // arp on 16ths
                    val arpIdx = arpPattern[step % 16]
                    val note = arpNotes[(arpIdx + arpSeed) % arpNotes.size] * if (bar >= 2) 1.0 else 1.0
                    val at = stepFrac / stepsPerSec
                    val arpGain = when (mode) { MODE_MENU -> 0.10; MODE_BOSS -> 0.20; else -> 0.15 }
                    v += sin(2.0 * PI * note * at) * exp(-at * 9.0) * arpGain * musicVolume
                    // hat on off-8ths
                    if (step % 4 == 2) {
                        val ht = stepFrac / stepsPerSec
                        val nz = (seqRnd.nextFloat() * 2f - 1f)
                        v += nz * exp(-ht * 60.0) * 0.05 * musicVolume
                    }
                }
                buf[i] = (v.coerceIn(-1.0, 1.0) * 32767.0).toInt().toShort()
                samplePos++
            }
            try {
                var off = 0
                while (off < chunk && running) {
                    val written = track.write(buf, off, chunk - off)
                    if (written <= 0) break
                    off += written
                }
            } catch (e: Exception) { break }
        }
    }
}
