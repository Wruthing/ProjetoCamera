package br.com.projetocamera.camera

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.view.Surface
import br.com.projetocamera.ui.ErrorLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.log10

/** A video format the probe proved (or the camera declared, when there is no probe yet). */
data class VideoFormat(val width: Int, val height: Int, val fps: Int, val hlg: Boolean, val proven: Boolean) {
    val label: String get() {
        val res = when { width >= 7680 -> "8K"; width >= 3840 -> "4K"; width >= 1920 && height >= 1080 -> "1080p"; else -> "${height}p" }
        val aspect = if (kotlin.math.abs(width.toDouble() / height - 4.0 / 3) < 0.02) " 4:3" else ""
        return "$res$aspect $fps${if (hlg) " HLG" else ""}"
    }

    /** ~0.25 bit/pixel/frame for HEVC 10-bit, 0.18 for 8-bit, capped later by the encoder. */
    val bitrate: Int get() = (width.toLong() * height * fps * (if (hlg) 0.25 else 0.18)).toLong().coerceIn(8_000_000, 400_000_000).toInt()
}

/**
 * HEVC (Main10 HLG or Main SDR) + AAC 48 kHz 256 kb/s into MP4. The camera writes straight into a
 * persistent encoder input surface (zero copy); audio comes from AudioRecord with level meters.
 */
class VideoRecorder(private val ctx: Context, val format: VideoFormat, val surface: Surface, private val timestampRealtime: Boolean) {
    private var video: MediaCodec? = null
    private var audio: MediaCodec? = null
    private var record: AudioRecord? = null
    private var muxer: MediaMuxer? = null
    private var pfd: android.os.ParcelFileDescriptor? = null
    var uri: Uri? = null
        private set
    @Volatile private var running = false
    private var vTrack = -1; private var aTrack = -1
    private var muxStarted = false
    private val lock = Object()
    private var firstPtsUs = -1L
    private var threads = ArrayList<Thread>()
    var bitrateUsed = 0
        private set
    var audioOk = false
        private set

    private val _levels = MutableStateFlow(floatArrayOf(-90f, -90f))
    /** peak dBFS per channel (L, R) */
    val levels: StateFlow<FloatArray> = _levels

    /** Configures the encoder on the persistent surface (call before the capture session exists). */
    fun prepare(maxBitrate: Int) {
        val mime = MediaFormat.MIMETYPE_VIDEO_HEVC
        bitrateUsed = minOf(format.bitrate, maxBitrate)
        val f = MediaFormat.createVideoFormat(mime, format.width, format.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateUsed)
            setInteger(MediaFormat.KEY_FRAME_RATE, format.fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            if (format.hlg) {
                setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10)
                setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT2020)
                setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_HLG)
            } else {
                setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.HEVCProfileMain)
                setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
                setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            }
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
        }
        video = MediaCodec.createEncoderByType(mime).also {
            it.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            it.setInputSurface(surface)
        }
    }

    @SuppressLint("MissingPermission")
    fun start(name: String) {
        val v = video ?: error(ctx.getString(R.string.vid_err_encoder))
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/ProjetoCamera")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        uri = ctx.contentResolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: error(ctx.getString(R.string.vid_err_file))
        pfd = ctx.contentResolver.openFileDescriptor(uri!!, "rw")
        muxer = MediaMuxer(pfd!!.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        // audio
        runCatching {
            val rate = 48000
            val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT)
            record = AudioRecord(MediaRecorder.AudioSource.CAMCORDER, rate, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf * 4, 32768))
            val af = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 2).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 256_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            }
            audio = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).also { it.configure(af, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE) }
            audioOk = record?.state == AudioRecord.STATE_INITIALIZED
        }.onFailure { ErrorLog.record("video.audio", it); audioOk = false }
        if (!audioOk) { record?.release(); record = null; audio?.release(); audio = null }
        running = true
        v.start()
        threads += Thread({ drainVideo() }, "VideoEnc").apply { start() }
        if (audioOk) {
            audio!!.start(); record!!.startRecording()
            threads += Thread({ audioLoop() }, "AudioEnc").apply { start() }
        }
    }

    private fun maybeStartMuxer() {
        if (muxStarted) return
        if (vTrack >= 0 && (aTrack >= 0 || !audioOk)) { muxer!!.start(); muxStarted = true; lock.notifyAll() }
    }

    private fun write(track: Int, buf: java.nio.ByteBuffer, info: MediaCodec.BufferInfo) {
        synchronized(lock) {
            while (!muxStarted && running) lock.wait(50)
            if (!muxStarted) return
            if (firstPtsUs < 0) firstPtsUs = info.presentationTimeUs
            val pts = info.presentationTimeUs - firstPtsUs
            if (pts < 0) return
            info.presentationTimeUs = pts
            muxer!!.writeSampleData(track, buf, info)
        }
    }

    private fun drainVideo() {
        val v = video!!
        val info = MediaCodec.BufferInfo()
        while (true) {
            val i = v.dequeueOutputBuffer(info, 10_000)
            when {
                i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> synchronized(lock) { vTrack = muxer!!.addTrack(v.outputFormat); maybeStartMuxer() }
                i >= 0 -> {
                    val b = v.getOutputBuffer(i)!!
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (info.size > 0) { b.position(info.offset); b.limit(info.offset + info.size); write(vTrack, b, info) }
                    v.releaseOutputBuffer(i, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
                !running && i == MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
            }
        }
    }

    private fun audioLoop() {
        val a = audio!!; val r = record!!
        val pcm = ByteArray(8192)
        val info = MediaCodec.BufferInfo()
        // the camera stamps frames with BOOTTIME (REALTIME source) or MONOTONIC; align audio to it
        val offsetNs = if (timestampRealtime) SystemClock.elapsedRealtimeNanos() - System.nanoTime() else 0L
        var eos = false
        var totalFrames = 0L
        var startNs = -1L
        while (true) {
            if (!eos) {
                val n = r.read(pcm, 0, pcm.size)
                if (n > 0) {
                    if (startNs < 0) startNs = System.nanoTime() + offsetNs
                    meter(pcm, n)
                    val ii = a.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val ib = a.getInputBuffer(ii)!!
                        ib.clear(); ib.put(pcm, 0, minOf(n, ib.remaining()))
                        val pts = (startNs + totalFrames * 1_000_000_000L / 48000) / 1000
                        totalFrames += n / 4
                        a.queueInputBuffer(ii, 0, minOf(n, ib.capacity()), pts, if (!running) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                        if (!running) eos = true
                    }
                } else if (!running) {
                    val ii = a.dequeueInputBuffer(10_000)
                    if (ii >= 0) { a.queueInputBuffer(ii, 0, 0, (startNs + totalFrames * 1_000_000_000L / 48000) / 1000, MediaCodec.BUFFER_FLAG_END_OF_STREAM); eos = true }
                }
            }
            val o = a.dequeueOutputBuffer(info, 5_000)
            when {
                o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> synchronized(lock) { aTrack = muxer!!.addTrack(a.outputFormat); maybeStartMuxer() }
                o >= 0 -> {
                    val b = a.getOutputBuffer(o)!!
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (info.size > 0) { b.position(info.offset); b.limit(info.offset + info.size); write(aTrack, b, info) }
                    a.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    private fun meter(pcm: ByteArray, n: Int) {
        var pl = 0; var pr = 0
        var i = 0
        while (i + 3 < n) {
            val l = kotlin.math.abs(((pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 0xff)).toShort().toInt())
            val r = kotlin.math.abs(((pcm[i + 3].toInt() shl 8) or (pcm[i + 2].toInt() and 0xff)).toShort().toInt())
            if (l > pl) pl = l; if (r > pr) pr = r
            i += 4
        }
        fun db(p: Int) = if (p <= 0) -90f else (20 * log10(p / 32768.0)).toFloat()
        _levels.value = floatArrayOf(db(pl), db(pr))
    }

    /** Stops, finalizes the MP4 and publishes it. Returns the MediaStore URI (or null on failure). */
    fun stop(): Uri? {
        running = false
        runCatching { video?.signalEndOfInputStream() }
        threads.forEach { it.join(4000) }
        runCatching { record?.stop() }; runCatching { record?.release() }
        runCatching { audio?.stop() }; runCatching { audio?.release() }
        runCatching { video?.stop() }; runCatching { video?.release() }
        val ok = runCatching { if (muxStarted) muxer?.stop() }.isSuccess && muxStarted
        runCatching { muxer?.release() }
        runCatching { pfd?.close() }
        val u = uri ?: return null
        return if (ok) {
            ctx.contentResolver.update(u, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null); u
        } else {
            runCatching { ctx.contentResolver.delete(u, null, null) }; null
        }
    }

    fun release() { runCatching { video?.release() } }

    companion object {
        fun timestampIsRealtime(chars: CameraCharacteristics) =
            chars.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE) == CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME

        fun maxBitrate(): Int = runCatching {
            android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos
                .filter { it.isEncoder && MediaFormat.MIMETYPE_VIDEO_HEVC in it.supportedTypes }
                .maxOf { it.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_HEVC).videoCapabilities?.bitrateRange?.upper ?: 0 }
        }.getOrDefault(200_000_000)
    }
}
