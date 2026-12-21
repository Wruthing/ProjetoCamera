package br.com.projetocamera.studio

import android.content.ContentValues
import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.opengl.GLES30
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import android.provider.MediaStore
import android.view.Surface
import br.com.projetocamera.color.InputCurve
import br.com.projetocamera.color.LookAdjust
import br.com.projetocamera.color.LookCatalog
import br.com.projetocamera.color.LutFactory
import br.com.projetocamera.color.LutStack
import br.com.projetocamera.color.StackStep
import br.com.projetocamera.color.StackEntry
import br.com.projetocamera.gallery.ItemMeta
import br.com.projetocamera.gallery.ItemType
import br.com.projetocamera.gallery.MediaRegistry
import br.com.projetocamera.gl.EglCore
import br.com.projetocamera.gl.Gl
import br.com.projetocamera.gl.LookPipeline
import br.com.projetocamera.gl.LookSettings
import br.com.projetocamera.gl.LookShader
import br.com.projetocamera.ui.br
import java.nio.ByteBuffer
import kotlin.math.roundToLong

@kotlinx.serialization.Serializable
data class ExportSettings(
    val lookId: String = LookCatalog.default.id,
    val intensity: Double = LookCatalog.default.intensity,
    val adjust: LookAdjust = LookAdjust(),
    val input: InputCurve = InputCurve.SAMSUNG_LOG,
    val exposureEv: Double = 0.0,
    val fullRangeYuv: Boolean = false,
    /** 2.4 = Rec.709/BT.1886 (default), 2.2 = phone variant */
    val gamma: Double = 2.4,
    /** null = keep source timestamps; otherwise conform to constant fps */
    val targetFps: Double? = null,
    /** null = automatic (0.25 bit/pixel/frame, capped by the encoder) */
    val bitrateMbps: Int? = null,
    val allIntra: Boolean = false,
    val tenBit: Boolean = true,
    /** user LUT stack, already loaded (N2); rebuilt from [stackEntries] when a saved queue resumes */
    @kotlinx.serialization.Transient val stack: List<StackStep> = emptyList(),
    /** ids of the stack, kept as Gallery metadata (N3) */
    val stackEntries: List<StackEntry> = emptyList(),
    /** exported piece (P3.1): from [trimStartUs] to [trimEndUs] (null = to the end); timestamps restart at 0 */
    val trimStartUs: Long = 0,
    val trimEndUs: Long? = null,
    /** longest side of the output (P3.3); null = like the source */
    val maxSide: Int? = null,
    /** SAF folder (tree URI) or null = Movies/ProjetoCamera; file name from [namePattern] (P3.3) */
    val outputTree: String? = null,
    val namePattern: String = NamePattern.DEFAULT,
)

data class ExportResult(
    val uri: Uri,
    val frames: Int,
    val seconds: Double,
    val realtimeFactor: Double,
    val tenBitUsed: Boolean,
    val bitrate: Int,
    val warnings: List<String>,
)

class ExportCancelled : Exception("cancelado")

/** Cancellation flag shared between the queue and the running transcoder (no Context inside). */
class CancelToken { @Volatile var cancelled = false }

/**
 * Own export pipeline (D2/D6): MediaExtractor -> MediaCodec decoder -> SurfaceTexture (OES)
 * -> LookPipeline (65³ LUT) -> HEVC encoder input Surface (EGL RGBA1010102 when possible)
 * -> MediaMuxer, with the source audio copied as-is. Runs entirely on the calling thread.
 */
class Transcoder(context: Context, private val token: CancelToken = CancelToken()) {
    private val ctx = context.applicationContext
    private val cancelled get() = token.cancelled

    fun run(info: MediaInfo, s: ExportSettings, progress: (Float, String) -> Unit): ExportResult {
        val warnings = ArrayList<String>()
        val pm = ctx.getSystemService(PowerManager::class.java)
        val t0 = SystemClock.elapsedRealtime()

        // ---------------------------------------------------------------- output file (MediaStore)
        val lookShort = LookCatalog.byId(s.lookId).nome.substringBefore(' ').ifBlank { s.lookId.take(24) }
        val outName = NamePattern.apply(s.namePattern, info.name, lookShort)
        // a folder chosen by the owner (SAF), else Movies/ProjetoCamera through the MediaStore
        val treeUri = s.outputTree?.let { t ->
            runCatching {
                val tree = android.net.Uri.parse(t)
                android.provider.DocumentsContract.createDocument(ctx.contentResolver,
                    android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, android.provider.DocumentsContract.getTreeDocumentId(tree)), "video/mp4", outName)
            }.onFailure { warnings += ctx.getString(R.string.tc_folder_failed) }.getOrNull()
        }
        val inMediaStore = treeUri == null
        val outUri = treeUri ?: run {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, outName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/ProjetoCamera")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            ctx.contentResolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
        } ?: error(ctx.getString(R.string.tc_out_create))
        val pfd = ctx.contentResolver.openFileDescriptor(outUri, "rw") ?: error(ctx.getString(R.string.tc_out_create))

        val vEx = MediaExtractor(); val aEx = MediaExtractor()
        var decoder: MediaCodec? = null; var encoder: MediaCodec? = null; var muxer: MediaMuxer? = null
        var egl: EglCore? = null; var pipeline: LookPipeline? = null
        var st: SurfaceTexture? = null; var decSurface: Surface? = null; var encSurface: Surface? = null
        val cbThread = HandlerThread("ExportFrames").apply { start() }
        var ok = false
        var resultTenBit = false
        var resultBitrate = 0
        try {
            vEx.setDataSource(ctx, info.uri, null)
            val vTrack = (0 until vEx.trackCount).firstOrNull { vEx.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
                ?: error(ctx.getString(R.string.tc_no_video))
            vEx.selectTrack(vTrack)
            val inFormat = vEx.getTrackFormat(vTrack)
            // trim (P3.1): decode from the keyframe before the start; frames before it are dropped
            if (s.trimStartUs > 0) vEx.seekTo(s.trimStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            var audioFormat: MediaFormat? = null
            if (info.hasAudio) {
                aEx.setDataSource(ctx, info.uri, null)
                val at = (0 until aEx.trackCount).firstOrNull { aEx.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                if (at != null) {
                    aEx.selectTrack(at)
                    if (s.trimStartUs > 0) aEx.seekTo(s.trimStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    audioFormat = aEx.getTrackFormat(at)
                    val am = audioFormat.getString(MediaFormat.KEY_MIME)
                    if (am != MediaFormat.MIMETYPE_AUDIO_AAC) { warnings += ctx.getString(R.string.tc_audio_not_aac, am ?: "?") }
                }
            }

            // ---------------------------------------------------------------- EGL + encoder
            egl = EglCore(tenBit = s.tenBit, recordable = true)
            var tenBit = s.tenBit && egl.isTenBit
            if (s.tenBit && !tenBit) warnings += ctx.getString(R.string.tc_no_egl10)
            // longest side (P3.3): scale down keeping the aspect, even sizes for the encoder
            val k = s.maxSide?.let { m -> minOf(1.0, m.toDouble() / maxOf(info.displayWidth, info.displayHeight)) } ?: 1.0
            val outW = (info.displayWidth * k).toInt() and 1.inv()
            val outH = (info.displayHeight * k).toInt() and 1.inv()
            val fps = s.targetFps ?: info.measuredFps.takeIf { it > 0 } ?: info.frameRate.takeIf { it > 0 } ?: 30.0
            var videoMime = MediaFormat.MIMETYPE_VIDEO_HEVC
            val encInfo = pickEncoder(outW, outH, tenBit)
                ?: pickEncoder(outW, outH, false)?.also { if (tenBit) { warnings += ctx.getString(R.string.tc_no_main10, outW, outH); tenBit = false } }
                ?: pickEncoder(outW, outH, false, MediaFormat.MIMETYPE_VIDEO_AVC)?.also {
                    // no HEVC encoder at all (some emulators): H.264 High 8-bit instead of failing
                    videoMime = MediaFormat.MIMETYPE_VIDEO_AVC; tenBit = false
                    warnings += ctx.getString(R.string.tc_avc_fallback)
                }
                ?: error(ctx.getString(R.string.tc_no_encoder, outW, outH))
            val maxBr = runCatching { encInfo.getCapabilitiesForType(videoMime).videoCapabilities!!.bitrateRange.upper }.getOrDefault(200_000_000)
            val auto = (0.25 * outW * outH * fps * (if (s.allIntra) 3 else 1)).toLong()
            val bitrate = ((s.bitrateMbps?.toLong()?.times(1_000_000)) ?: auto).coerceAtMost(maxBr.toLong()).toInt()
            val fmt = MediaFormat.createVideoFormat(videoMime, outW, outH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setFloat(MediaFormat.KEY_FRAME_RATE, fps.toFloat())
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, if (s.allIntra) 0 else 1)
                setInteger(MediaFormat.KEY_PROFILE, when { videoMime == MediaFormat.MIMETYPE_VIDEO_AVC -> MediaCodecInfo.CodecProfileLevel.AVCProfileHigh; tenBit -> MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10; else -> MediaCodecInfo.CodecProfileLevel.HEVCProfileMain })
                setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
                setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
                setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
                setInteger(MediaFormat.KEY_PRIORITY, 1)
            }
            encoder = MediaCodec.createByCodecName(encInfo.name)
            try {
                encoder.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            } catch (e: Exception) {
                if (!s.allIntra) throw e
                warnings += ctx.getString(R.string.tc_no_intra)
                fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                encoder.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            }
            encSurface = encoder.createInputSurface()
            encoder.start()
            var win = runCatching { egl!!.createWindowSurface(encSurface) }.getOrNull()
            if (win == null && egl!!.isTenBit) {
                // some drivers refuse a 1010102 window on the encoder surface: retry in 8-bit
                egl!!.release()
                egl = EglCore(tenBit = false, recordable = true)
                win = egl!!.createWindowSurface(encSurface)
                warnings += ctx.getString(R.string.tc_surface8)
            }
            val window = win ?: error(ctx.getString(R.string.tc_no_surface))
            val egl = egl!!
            egl.makeCurrent(window)

            // ---------------------------------------------------------------- GL
            val y2y = info.tenBit && Gl.glExtensions().contains("GL_EXT_YUV_target")
            pipeline = runCatching { LookPipeline(if (y2y) LookShader.Source.OES_Y2Y else LookShader.Source.OES) }
                .getOrElse { LookPipeline(LookShader.Source.OES) }
            progress(0f, ctx.getString(R.string.tc_lut))
            val choice = LookCatalog.byId(s.lookId)
            val (look, base0) = LutStack.build(choice, LutFactory.EXPORT_SIZE, s.gamma, s.adjust, s.stack)
            pipeline.setLuts(look, base0)
            val settings = LookSettings(
                input = s.input, exposureEv = s.exposureEv, intensity = s.intensity,
                fullRangeYuv = s.fullRangeYuv || info.colorRange == MediaFormat.COLOR_RANGE_FULL,
                bt2020Matrix = info.colorStandard != MediaFormat.COLOR_STANDARD_BT709,
            )
            val oes = Gl.createOesTexture()
            st = SurfaceTexture(oes)
            val lock = Object()
            var frameReady = false
            st.setOnFrameAvailableListener({ synchronized(lock) { frameReady = true; lock.notifyAll() } }, Handler(cbThread.looper))
            decSurface = Surface(st)
            val texM = FloatArray(16)
            // The decoder applies KEY_ROTATION to its output Surface, so SurfaceTexture's transform
            // matrix already rotates the frame (same path ExoPlayer uses for the preview). We only
            // letterbox display-oriented dimensions. [precisa de teste no aparelho: vídeo em retrato]
            val srcW = info.displayWidth; val srcH = info.displayHeight
            val mvp = LookPipeline.fitMvp(srcW, srcH, outW, outH, 0)

            decoder = MediaCodec.createDecoderByType(inFormat.getString(MediaFormat.KEY_MIME)!!)
            decoder.configure(inFormat, decSurface, null, 0)
            decoder.start()

            muxer = MediaMuxer(pfd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxStarted = false
            var vOut = -1; var aOut = -1
            val bi = MediaCodec.BufferInfo()
            val aBuf = ByteBuffer.allocateDirect(1 shl 20)
            val aInfo = MediaCodec.BufferInfo()
            var audioDone = audioFormat == null
            var firstSrcPts = -1L
            /** output time zero: the first frame that is exported (trim start or the first frame) */
            var origin = -1L
            val pieceUs = TrimMath.durationUs(s.trimStartUs, s.trimEndUs, info.durationUs).coerceAtLeast(1)
            var lastSlot = -1L
            var framesOut = 0
            var encDone = false
            var lastVideoOutUs = 0L

            fun writeAudioUpTo(limitUs: Long) {
                while (!audioDone && muxStarted) {
                    val t = aEx.sampleTime
                    if (t < 0) { audioDone = true; break }
                    if (s.trimEndUs != null && t >= s.trimEndUs) { audioDone = true; break }
                    val rel = t - maxOf(origin, 0L)
                    if (rel > limitUs) break
                    aBuf.clear()
                    val n = aEx.readSampleData(aBuf, 0)
                    if (n < 0) { audioDone = true; break }
                    if (rel >= 0) {
                        aInfo.set(0, n, rel, if (aEx.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                        muxer.writeSampleData(aOut, aBuf, aInfo)
                    }
                    aEx.advance()
                }
            }

            fun drainEncoder(eos: Boolean) {
                val deadline = SystemClock.elapsedRealtime() + 10_000
                while (true) {
                    val idx = encoder.dequeueOutputBuffer(bi, if (eos) 10_000 else 0)
                    when {
                        idx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!eos) return
                            if (SystemClock.elapsedRealtime() > deadline) { warnings += ctx.getString(R.string.tc_eos); encDone = true; return }
                        }
                        idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            check(!muxStarted)
                            vOut = muxer.addTrack(encoder.outputFormat)
                            audioFormat?.let { aOut = runCatching { muxer.addTrack(it) }.getOrElse { e -> warnings += ctx.getString(R.string.tc_audio_skipped, e.message ?: ""); audioDone = true; -1 } }
                            muxer.start(); muxStarted = true
                        }
                        idx >= 0 -> {
                            val buf = encoder.getOutputBuffer(idx)!!
                            if (bi.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) bi.size = 0
                            if (bi.size > 0 && muxStarted) {
                                buf.position(bi.offset); buf.limit(bi.offset + bi.size)
                                muxer.writeSampleData(vOut, buf, bi)
                                lastVideoOutUs = bi.presentationTimeUs
                                writeAudioUpTo(lastVideoOutUs + 200_000)
                            }
                            encoder.releaseOutputBuffer(idx, false)
                            if (bi.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) { encDone = true; return }
                        }
                    }
                }
            }

            fun renderCurrent(outUs: Long) {
                drainEncoder(false)
                egl.makeCurrent(window)
                GLES30.glViewport(0, 0, outW, outH)
                GLES30.glClearColor(0f, 0f, 0f, 1f)
                GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
                pipeline.draw(oes, texM, settings, srcW, srcH, mvp)
                egl.setPresentationTime(window, outUs * 1000)
                egl.swap(window)
                framesOut++
            }

            var inputDone = false; var decodeDone = false
            var frameCount = 0
            while (!encDone) {
                if (cancelled) throw ExportCancelled()
                if (!inputDone) {
                    val ii = decoder.dequeueInputBuffer(5_000)
                    if (ii >= 0) {
                        val b = decoder.getInputBuffer(ii)!!
                        val n = vEx.readSampleData(b, 0)
                        if (n < 0) { decoder.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                        else { decoder.queueInputBuffer(ii, 0, n, vEx.sampleTime, 0); vEx.advance() }
                    }
                }
                if (!decodeDone) {
                    val oi = decoder.dequeueOutputBuffer(bi, 5_000)
                    if (oi >= 0) {
                        if (bi.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            decoder.releaseOutputBuffer(oi, false)
                            decodeDone = true
                            encoder.signalEndOfInputStream()
                        } else {
                            val pts = bi.presentationTimeUs
                            if (firstSrcPts < 0) firstSrcPts = pts
                            if (!TrimMath.keep(pts, s.trimStartUs, s.trimEndUs)) {
                                decoder.releaseOutputBuffer(oi, false)
                                // past the end of the piece: stop decoding and close the encoder
                                if (s.trimEndUs != null && pts >= s.trimEndUs && !decodeDone) { decodeDone = true; inputDone = true; encoder.signalEndOfInputStream() }
                                continue
                            }
                            if (origin < 0) origin = pts
                            val rel = TrimMath.outUs(pts, origin)
                            if (s.targetFps != null) {
                                val slot = Math.round(rel * s.targetFps / 1e6)
                                if (slot <= lastSlot) {
                                    decoder.releaseOutputBuffer(oi, false) // drop (VFR -> CFR)
                                } else {
                                    // duplicate the previous frame for skipped slots, then show this one
                                    if (lastSlot >= 0) for (k in lastSlot + 1 until slot) renderCurrent((k * 1e6 / s.targetFps).roundToLong())
                                    decoder.releaseOutputBuffer(oi, true)
                                    awaitFrame(lock, { frameReady }, { frameReady = false })
                                    egl.makeCurrent(window); st.updateTexImage(); st.getTransformMatrix(texM)
                                    renderCurrent((slot * 1e6 / s.targetFps).roundToLong())
                                    lastSlot = slot
                                }
                            } else {
                                decoder.releaseOutputBuffer(oi, true)
                                awaitFrame(lock, { frameReady }, { frameReady = false })
                                egl.makeCurrent(window); st.updateTexImage(); st.getTransformMatrix(texM)
                                renderCurrent(rel)
                            }
                            frameCount++
                            if (frameCount % 15 == 0) {
                                val p = (rel.toFloat() / pieceUs).coerceIn(0f, 1f)
                                val el = (SystemClock.elapsedRealtime() - t0) / 1000.0
                                val base = ctx.resources.getQuantityString(R.plurals.tc_progress, framesOut, framesOut, (rel / 1e6 / el.coerceAtLeast(0.001)).br(1))
                                // time left from the speed so far (P3.4)
                                val left = if (p > 0.02f) (el * (1 - p) / p).toLong() else -1L
                                progress(p, if (left >= 0) ctx.getString(R.string.tc_eta, base, "%d:%02d".format(left / 60, left % 60)) else base)
                                if (pm.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) {
                                    val hotMsg = ctx.getString(R.string.tc_thermal_pauses)
                                    if (hotMsg !in warnings) warnings += hotMsg
                                    while (pm.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE && !cancelled) {
                                        // the reason, as the system reports it (P3.4)
                                        val why = ctx.getString(when (pm.currentThermalStatus) {
                                            PowerManager.THERMAL_STATUS_SEVERE -> R.string.tc_hot_severe
                                            PowerManager.THERMAL_STATUS_CRITICAL -> R.string.tc_hot_critical
                                            else -> R.string.tc_hot_emergency
                                        })
                                        progress(p, ctx.getString(R.string.tc_paused_hot_why, why))
                                        Thread.sleep(3000)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    drainEncoder(true)
                }
            }
            writeAudioUpTo(Long.MAX_VALUE)
            if (muxStarted) muxer.stop()
            val secs = (SystemClock.elapsedRealtime() - t0) / 1000.0
            val durS = lastVideoOutUs / 1e6
            ok = framesOut > 0
            resultTenBit = tenBit; resultBitrate = bitrate
            br.com.projetocamera.ui.ExportStats.record(ctx, br.com.projetocamera.ui.ExportStat("video", System.currentTimeMillis(), secs, listOf(
                "$framesOut quadros", "${(durS / secs.coerceAtLeast(0.001)).br(2)}x tempo real", if (tenBit) "10 bits" else "8 bits",
                videoMime, "${bitrate / 1_000_000} Mbit/s", "${outW}x$outH", "avisos: ${warnings.size}",
            )))
            return ExportResult(outUri, framesOut, secs, durS / secs.coerceAtLeast(0.001), tenBit, bitrate, warnings)
        } finally {
            runCatching { decoder?.stop() }; runCatching { decoder?.release() }
            runCatching { encoder?.stop() }; runCatching { encoder?.release() }
            runCatching { muxer?.release() }
            runCatching { pipeline?.release() }
            runCatching { decSurface?.release(); st?.release(); encSurface?.release() }
            runCatching { egl?.release() }
            vEx.release(); aEx.release()
            cbThread.quitSafely()
            runCatching { pfd.close() }
            if (ok && !inMediaStore) {
                // a SAF folder outside the MediaStore: not in the app's Gallery (D24)
            } else if (ok) {
                ctx.contentResolver.update(outUri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                runCatching {
                    MediaRegistry.init(ctx)
                    MediaRegistry.register(outUri, ItemMeta(
                        uri = "", tipo = ItemType.VIDEO_EXPORTADO, lookId = s.lookId, intensidade = s.intensity, ajustes = s.adjust,
                        gama = s.gamma, pilha = s.stackEntries, entrada = s.input.id, origemUri = info.uri.toString(), origemNome = info.name,
                        fps = s.targetFps ?: info.measuredFps.takeIf { it > 0 }, largura = info.displayWidth, altura = info.displayHeight,
                        bits = if (resultTenBit) 10 else 8, bitrate = resultBitrate,
                        relatorio = warnings.toList(), corteInicioUs = s.trimStartUs.takeIf { it > 0 }, corteFimUs = s.trimEndUs,
                    ))
                }
            } else {
                runCatching { ctx.contentResolver.delete(outUri, null, null) }
            }
        }
    }

    private inline fun awaitFrame(lock: Object, ready: () -> Boolean, consume: () -> Unit) {
        synchronized(lock) {
            val deadline = SystemClock.elapsedRealtime() + 2500
            while (!ready()) {
                val left = deadline - SystemClock.elapsedRealtime()
                if (left <= 0) throw IllegalStateException(ctx.getString(R.string.tc_frame_timeout))
                lock.wait(left)
            }
            consume()
        }
    }

    private fun pickEncoder(w: Int, h: Int, tenBit: Boolean, mime: String = MediaFormat.MIMETYPE_VIDEO_HEVC): MediaCodecInfo? {
        val all = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { it.isEncoder && mime in it.supportedTypes.map { t -> t.lowercase() } }
        fun ok(i: MediaCodecInfo) = runCatching {
            val c = i.getCapabilitiesForType(mime)
            c.videoCapabilities?.isSizeSupported(w, h) == true && (!tenBit || c.profileLevels.any { it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 })
        }.getOrDefault(false)
        return all.filter { it.isHardwareAccelerated }.firstOrNull(::ok) ?: all.firstOrNull(::ok)
    }

}
