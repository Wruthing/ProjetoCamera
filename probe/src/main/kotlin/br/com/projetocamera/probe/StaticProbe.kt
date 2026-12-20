package br.com.projetocamera.probe

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.params.DynamicRangeProfiles
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.opengl.EGL14
import android.opengl.GLES30
import android.os.Build
import android.os.PowerManager
import br.com.projetocamera.gl.EglCore
import br.com.projetocamera.gl.Gl

/** Everything that can be read without opening a camera. Each block is isolated: one failure never stops the rest. */
object StaticProbe {

    fun device() = Device(Build.MANUFACTURER, Build.MODEL, Build.VERSION.SDK_INT, Build.DISPLAY, runCatching { Build.SOC_MODEL }.getOrDefault(""))

    fun profileName(p: Long): String = when (p) {
        DynamicRangeProfiles.STANDARD -> "STANDARD"
        DynamicRangeProfiles.HLG10 -> "HLG10"
        DynamicRangeProfiles.HDR10 -> "HDR10"
        DynamicRangeProfiles.HDR10_PLUS -> "HDR10_PLUS"
        DynamicRangeProfiles.DOLBY_VISION_10B_HDR_REF -> "DV_10B_REF"
        DynamicRangeProfiles.DOLBY_VISION_10B_HDR_REF_PO -> "DV_10B_REF_PO"
        DynamicRangeProfiles.DOLBY_VISION_10B_HDR_OEM -> "DV_10B_OEM"
        DynamicRangeProfiles.DOLBY_VISION_10B_HDR_OEM_PO -> "DV_10B_OEM_PO"
        DynamicRangeProfiles.DOLBY_VISION_8B_HDR_REF -> "DV_8B_REF"
        DynamicRangeProfiles.DOLBY_VISION_8B_HDR_OEM -> "DV_8B_OEM"
        else -> "0x${p.toString(16)}"
    }

    private val CAP_NAMES = mapOf(
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE to "BACKWARD_COMPATIBLE",
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR to "MANUAL_SENSOR",
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING to "MANUAL_POST_PROCESSING",
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW to "RAW",
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_READ_SENSOR_SETTINGS to "READ_SENSOR_SETTINGS",
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_BURST_CAPTURE to "BURST_CAPTURE",
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_DEPTH_OUTPUT to "DEPTH_OUTPUT",
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO to "CONSTRAINED_HIGH_SPEED_VIDEO",
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA to "LOGICAL_MULTI_CAMERA",
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR to "ULTRA_HIGH_RESOLUTION_SENSOR",
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT to "DYNAMIC_RANGE_TEN_BIT",
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_STREAM_USE_CASE to "STREAM_USE_CASE",
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_COLOR_SPACE_PROFILES to "COLOR_SPACE_PROFILES",
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_REMOSAIC_REPROCESSING to "REMOSAIC_REPROCESSING",
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_PRIVATE_REPROCESSING to "PRIVATE_REPROCESSING",
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_YUV_REPROCESSING to "YUV_REPROCESSING",
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MOTION_TRACKING to "MOTION_TRACKING",
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_SECURE_IMAGE_DATA to "SECURE_IMAGE_DATA",
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_SYSTEM_CAMERA to "SYSTEM_CAMERA",
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_OFFLINE_PROCESSING to "OFFLINE_PROCESSING",
    )

    private fun level(l: Int?) = when (l) {
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
        else -> "?"
    }

    private fun facing(f: Int?) = when (f) {
        CameraMetadata.LENS_FACING_BACK -> "traseira"
        CameraMetadata.LENS_FACING_FRONT -> "frontal"
        CameraMetadata.LENS_FACING_EXTERNAL -> "externa"
        else -> "?"
    }

    /** All camera IDs: the public list plus every physical sub-camera of logical cameras. */
    fun cameraIds(cm: CameraManager): List<Pair<String, String?>> {
        val out = LinkedHashMap<String, String?>()
        for (id in runCatching { cm.cameraIdList.toList() }.getOrDefault(emptyList())) {
            out.putIfAbsent(id, null)
            runCatching { cm.getCameraCharacteristics(id).physicalCameraIds }.getOrNull()?.forEach { out.putIfAbsent(it, id) }
        }
        return out.map { it.key to it.value }
    }

    fun camera(cm: CameraManager, id: String, parent: String?): CameraCaps {
        val c = cm.getCameraCharacteristics(id)
        val caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.map { CAP_NAMES[it] ?: "CAP_$it" } ?: emptyList()
        val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val mapMax = runCatching { c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION) }.getOrNull()
        fun sizes(fmt: Int, m: android.hardware.camera2.params.StreamConfigurationMap? = map) =
            runCatching { m?.getOutputSizes(fmt)?.sortedByDescending { it.width * it.height }?.map { listOf(it.width, it.height) } }.getOrNull() ?: emptyList()
        val videoSizes = runCatching { map?.getOutputSizes(android.media.MediaRecorder::class.java)?.sortedByDescending { it.width * it.height }?.map { listOf(it.width, it.height) } }.getOrNull() ?: emptyList()
        val hs = runCatching {
            map?.highSpeedVideoSizes?.flatMap { s -> map.getHighSpeedVideoFpsRangesFor(s).map { "${s.width}x${s.height}@${it.lower}-${it.upper}" } }
        }.getOrNull() ?: emptyList()
        val drp = runCatching { c.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES)?.supportedProfiles?.map { profileName(it) } }.getOrNull() ?: emptyList()
        val rec10 = runCatching { c.get(CameraCharacteristics.REQUEST_RECOMMENDED_TEN_BIT_DYNAMIC_RANGE_PROFILE)?.let { profileName(it) } }.getOrNull() ?: ""
        val arr = c.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
        val arrMax = runCatching { c.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE_MAXIMUM_RESOLUTION) }.getOrNull()
        val phys = runCatching { c.physicalCameraIds.toList() }.getOrDefault(emptyList())
        val cfa = when (c.get(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT)) {
            0 -> "RGGB"; 1 -> "GRBG"; 2 -> "GBRG"; 3 -> "BGGR"; 4 -> "RGB"; 5 -> "MONO"; 6 -> "NIR"; else -> "?"
        }
        val vendor = c.keys.map { it.name }.filterNot { it.startsWith("android.") }
        return CameraCaps(
            id = id, logical = phys.isNotEmpty(), parentId = parent, physicalIds = phys,
            facing = facing(c.get(CameraCharacteristics.LENS_FACING)),
            hardwareLevel = level(c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)),
            focalLengths = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.toList() ?: emptyList(),
            apertures = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.toList() ?: emptyList(),
            sensorSizeMm = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)?.let { listOf(it.width, it.height) } ?: emptyList(),
            pixelArray = arr?.let { listOf(it.width, it.height) } ?: emptyList(),
            pixelArrayMaxRes = arrMax?.let { listOf(it.width, it.height) } ?: emptyList(),
            capabilities = caps,
            isoRange = c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)?.let { listOf(it.lower, it.upper) } ?: emptyList(),
            exposureRangeNs = c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)?.let { listOf(it.lower, it.upper) } ?: emptyList(),
            maxFrameDurationNs = c.get(CameraCharacteristics.SENSOR_INFO_MAX_FRAME_DURATION) ?: 0,
            fpsRanges = c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.map { listOf(it.lower, it.upper) } ?: emptyList(),
            videoSizes = videoSizes,
            yuvSizes = sizes(ImageFormat.YUV_420_888),
            jpegSizes = sizes(ImageFormat.JPEG),
            rawSizes = sizes(ImageFormat.RAW_SENSOR),
            maxResRawSizes = sizes(ImageFormat.RAW_SENSOR, mapMax),
            maxResJpegSizes = sizes(ImageFormat.JPEG, mapMax),
            highSpeed = hs,
            dynamicRangeProfiles = drp,
            recommendedTenBit = rec10,
            stabilizationModes = c.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)?.map {
                when (it) { 0 -> "OFF"; 1 -> "ON"; 2 -> "PREVIEW_STABILIZATION"; else -> "$it" }
            } ?: emptyList(),
            oisModes = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)?.map { if (it == 1) "ON" else "OFF" } ?: emptyList(),
            afModes = c.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)?.map { "$it" } ?: emptyList(),
            awbModes = c.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES)?.map { "$it" } ?: emptyList(),
            minFocusDistance = c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f,
            whiteLevel = c.get(CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL) ?: 0,
            blackLevel = c.get(CameraCharacteristics.SENSOR_BLACK_LEVEL_PATTERN)?.let { b -> listOf(b.getOffsetForIndex(0, 0), b.getOffsetForIndex(1, 0), b.getOffsetForIndex(0, 1), b.getOffsetForIndex(1, 1)) } ?: emptyList(),
            cfa = cfa,
            sensorOrientation = c.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0,
            zoomRatioRange = c.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)?.let { listOf(it.lower, it.upper) } ?: emptyList(),
            requestKeys = c.availableCaptureRequestKeys.size,
            resultKeys = c.availableCaptureResultKeys.size,
            vendorKeys = vendor,
        )
    }

    /** Full dump of every characteristics key as text (for the shared report). */
    fun dumpAllKeys(cm: CameraManager, id: String): String = buildString {
        val c = cm.getCameraCharacteristics(id)
        for (k in c.keys.sortedBy { it.name }) {
            val v = runCatching { stringify(c.get(k)) }.getOrElse { "<erro: ${it.message}>" }
            append(k.name).append(" = ").append(v).append('\n')
        }
        append("-- chaves de CaptureRequest disponíveis (").append(c.availableCaptureRequestKeys.size).append(")\n")
        c.availableCaptureRequestKeys.sortedBy { it.name }.forEach { append("  req ").append(it.name).append('\n') }
        append("-- chaves de CaptureResult disponíveis (").append(c.availableCaptureResultKeys.size).append(")\n")
        c.availableCaptureResultKeys.sortedBy { it.name }.forEach { append("  res ").append(it.name).append('\n') }
        runCatching { c.availablePhysicalCameraRequestKeys }.getOrNull()?.let { keys ->
            append("-- chaves por câmera física (").append(keys.size).append(")\n")
            keys.sortedBy { it.name }.forEach { append("  phy ").append(it.name).append('\n') }
        }
    }

    fun stringify(v: Any?): String = when {
        v == null -> "null"
        v.javaClass.isArray -> (0 until java.lang.reflect.Array.getLength(v)).joinToString(", ", "[", "]") { stringify(java.lang.reflect.Array.get(v, it)) }
        else -> v.toString().replace('\n', ' ')
    }

    fun codecs(): List<CodecCaps> {
        val wanted = setOf("video/hevc", "video/avc", "video/av01", "video/apv", "video/x-vnd.on2.vp9", "audio/mp4a-latm", "audio/flac", "audio/opus")
        return MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.flatMap { info ->
            info.supportedTypes.filter { it.lowercase() in wanted }.mapNotNull { mime ->
                runCatching {
                    val ci = info.getCapabilitiesForType(mime)
                    val vc = ci.videoCapabilities
                    val ec = ci.encoderCapabilities
                    val profiles = ci.profileLevels.map { "p${it.profile}/l${it.level}" }.distinct()
                    val main10 = mime == "video/hevc" && ci.profileLevels.any {
                        it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 || it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10
                    } || mime == "video/apv" || (mime == "video/av01" && ci.profileLevels.any { it.profile == MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10 })
                    fun fps(w: Int, h: Int) = runCatching { if (vc != null && vc.isSizeSupported(w, h)) vc.getSupportedFrameRatesFor(w, h).upper else 0.0 }.getOrDefault(0.0)
                    CodecCaps(
                        name = info.name, mime = mime, encoder = info.isEncoder, hardware = info.isHardwareAccelerated,
                        profiles = profiles, main10 = main10,
                        bitrateMax = vc?.bitrateRange?.upper ?: ci.audioCapabilities?.bitrateRange?.upper ?: 0,
                        maxWidth = vc?.supportedWidths?.upper ?: 0, maxHeight = vc?.supportedHeights?.upper ?: 0,
                        fps4k = fps(3840, 2160), fps8k = fps(7680, 4320),
                        bitrateModes = if (ec != null) listOfNotNull(
                            "CQ".takeIf { ec.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CQ) },
                            "VBR".takeIf { ec.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR) },
                            "CBR".takeIf { ec.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR) },
                        ) else emptyList(),
                        surfaceInput = ci.colorFormats.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface),
                        p010 = ci.colorFormats.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUVP010),
                    )
                }.getOrNull()
            }
        }
    }

    fun gl(): GlCaps = runCatching {
        val egl = EglCore()
        val pb = egl.createPbuffer(1, 1)
        egl.makeCurrent(pb)
        val ext = Gl.glExtensions()
        val r = GlCaps(
            renderer = GLES30.glGetString(GLES30.GL_RENDERER) ?: "",
            version = GLES30.glGetString(GLES30.GL_VERSION) ?: "",
            y2y = ext.contains("GL_EXT_YUV_target"),
            floatTex = ext.contains("GL_EXT_color_buffer_float") || ext.contains("GL_EXT_color_buffer_half_float"),
            tenBitEgl = runCatching { EglCore(tenBit = true, recordable = true).let { e -> val ok = e.isTenBit; e.release(); ok } }.getOrDefault(false),
            extensions = ext,
        )
        EGL14.eglMakeCurrent(egl.display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        egl.releaseSurface(pb)
        egl.release()
        r
    }.getOrElse { GlCaps(renderer = "erro: ${it.message}") }

    fun thermal(ctx: Context): Thermal {
        val pm = ctx.getSystemService(PowerManager::class.java)
        return Thermal(pm.currentThermalStatus, runCatching { pm.getThermalHeadroom(10) }.getOrDefault(Float.NaN))
    }
}
