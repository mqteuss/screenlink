package org.webrtc

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaCrypto
import android.media.MediaFormat
import android.os.Build
import android.util.Log
import android.view.Surface

/**
 * Hardware-first VideoEncoderFactory that unlocks Android Codec2 hardware encoders
 * (such as Qualcomm c2.qti.avc.encoder, MediaTek c2.mtk.*, Samsung c2.exynos.*, Google c2.google.*)
 * which upstream WebRTC's legacy HardwareVideoEncoderFactory rejects because it only checks
 * OMX.qcom. and OMX.Exynos. prefixes.
 */
class Codec2HardwareVideoEncoderFactory(
    sharedContext: EglBase.Context,
    private val enableH264HighProfile: Boolean = true
) : VideoEncoderFactory {

    private val sharedEgl14Context: EglBase14.Context? = sharedContext as? EglBase14.Context
    private val softwareFactory = SoftwareVideoEncoderFactory()
    private val codecWrapperFactory = LowLatencyMediaCodecWrapperFactory()
    private val cachedHardwareCodecs: List<HardwareCodecEntry>

    private data class HardwareCodecEntry(
        val mimeType: VideoCodecMimeType,
        val mediaCodecInfo: MediaCodecInfo,
        val videoCodecInfo: VideoCodecInfo
    )

    init {
        cachedHardwareCodecs = discoverHardwareEncoders()
        val summary = cachedHardwareCodecs.joinToString { "${it.videoCodecInfo.name}(${it.mediaCodecInfo.name})" }
        Log.i(TAG, "Discovered hardware video encoders: ${summary.ifBlank { "none (software fallback)" }}")
    }

    override fun createEncoder(info: VideoCodecInfo): VideoEncoder? {
        val hwEntry = findMatchingHardwareEntry(info)
        val hwEncoder = hwEntry?.let { buildHardwareEncoder(it, info) }
        val swEncoder = softwareFactory.createEncoder(info)
        return when {
            hwEncoder != null && swEncoder != null -> {
                Log.i(TAG, "Creating HW encoder ${hwEntry.mediaCodecInfo.name} for ${info.name} (with SW fallback)")
                VideoEncoderFallback(swEncoder, hwEncoder)
            }
            hwEncoder != null -> {
                Log.i(TAG, "Creating HW encoder ${hwEntry.mediaCodecInfo.name} for ${info.name}")
                hwEncoder
            }
            else -> {
                if (swEncoder != null) {
                    Log.w(TAG, "Falling back to SW encoder for ${info.name}")
                }
                swEncoder
            }
        }
    }

    override fun getSupportedCodecs(): Array<VideoCodecInfo> {
        val ordered = LinkedHashSet<VideoCodecInfo>()
        // Hardware codecs FIRST so H.264 hardware is prioritized over software VP8/AV1
        for (entry in cachedHardwareCodecs) {
            ordered.add(entry.videoCodecInfo)
        }
        ordered.addAll(softwareFactory.supportedCodecs)
        return ordered.toTypedArray()
    }

    private fun discoverHardwareEncoders(): List<HardwareCodecEntry> {
        val allCodecs = runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        }.getOrElse { emptyArray() }

        val entries = mutableListOf<HardwareCodecEntry>()
        val preferredTypes = listOf(
            VideoCodecMimeType.H264,
            VideoCodecMimeType.VP8,
            VideoCodecMimeType.VP9
        )

        for (type in preferredTypes) {
            val bestInfo = findBestHardwareEncoder(allCodecs, type) ?: continue
            val name = type.name
            if (type == VideoCodecMimeType.H264) {
                if (enableH264HighProfile && supportsH264HighProfile(bestInfo)) {
                    entries.add(
                        HardwareCodecEntry(
                            mimeType = type,
                            mediaCodecInfo = bestInfo,
                            videoCodecInfo = VideoCodecInfo(name, MediaCodecUtils.getCodecProperties(type, true), emptyList())
                        )
                    )
                }
                entries.add(
                    HardwareCodecEntry(
                        mimeType = type,
                        mediaCodecInfo = bestInfo,
                        videoCodecInfo = VideoCodecInfo(name, MediaCodecUtils.getCodecProperties(type, false), emptyList())
                    )
                )
            } else {
                entries.add(
                    HardwareCodecEntry(
                        mimeType = type,
                        mediaCodecInfo = bestInfo,
                        videoCodecInfo = VideoCodecInfo(name, MediaCodecUtils.getCodecProperties(type, false), emptyList())
                    )
                )
            }
        }
        return entries
    }

    private fun findBestHardwareEncoder(
        allCodecs: Array<MediaCodecInfo>,
        type: VideoCodecMimeType
    ): MediaCodecInfo? {
        val candidates = allCodecs.filter { info ->
            if (!info.isEncoder) return@filter false
            if (!MediaCodecUtils.codecSupportsType(info, type)) return@filter false
            if (!isTrueHardwareEncoder(info)) return@filter false
            val caps = runCatching { info.getCapabilitiesForType(type.mimeType()) }.getOrNull() ?: return@filter false
            val surfaceFmt = MediaCodecUtils.selectColorFormat(MediaCodecUtils.TEXTURE_COLOR_FORMATS, caps)
            val yuvFmt = MediaCodecUtils.selectColorFormat(MediaCodecUtils.ENCODER_COLOR_FORMATS, caps)
            surfaceFmt != null && yuvFmt != null
        }
        if (candidates.isEmpty()) return null
        // Prefer low-latency / Codec2 vendor encoders over legacy OMX wrappers
        return candidates.sortedBy { info ->
            val n = info.name.lowercase()
            when {
                n.contains("low_latency") -> 0
                n.startsWith("c2.qti.") || n.startsWith("c2.qcom.") -> 1
                n.startsWith("c2.exynos.") || n.startsWith("c2.mtk.") || n.startsWith("c2.google.") -> 2
                n.startsWith("c2.") -> 3
                n.startsWith("omx.qcom.") || n.startsWith("omx.exynos.") -> 4
                else -> 5
            }
        }.first()
    }

    private fun isTrueHardwareEncoder(info: MediaCodecInfo): Boolean {
        val name = info.name
        if (name.startsWith("OMX.google.", ignoreCase = true) ||
            name.startsWith("c2.android.", ignoreCase = true) ||
            name.contains(".sw.", ignoreCase = true)
        ) {
            return false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (info.isSoftwareOnly) return false
            if (info.isAlias) return false
            return info.isHardwareAccelerated
        }
        return MediaCodecUtils.isHardwareAccelerated(info)
    }

    private fun supportsH264HighProfile(info: MediaCodecInfo): Boolean {
        val caps = runCatching {
            info.getCapabilitiesForType(VideoCodecMimeType.H264.mimeType())
        }.getOrNull() ?: return false
        return caps.profileLevels.any {
            it.profile == MediaCodecInfo.CodecProfileLevel.AVCProfileHigh
        }
    }

    private fun findMatchingHardwareEntry(requested: VideoCodecInfo): HardwareCodecEntry? {
        val requestedType = runCatching { VideoCodecMimeType.valueOf(requested.name) }.getOrNull() ?: return null
        val sameType = cachedHardwareCodecs.filter { it.mimeType == requestedType }
        if (sameType.isEmpty()) return null
        if (requestedType == VideoCodecMimeType.H264) {
            val wantHigh = H264Utils.isSameH264Profile(
                requested.params,
                MediaCodecUtils.getCodecProperties(VideoCodecMimeType.H264, true)
            )
            return sameType.firstOrNull { entry ->
                H264Utils.isSameH264Profile(entry.videoCodecInfo.params, requested.params)
            } ?: sameType.firstOrNull { entry ->
                val isHigh = entry.videoCodecInfo.params["profile-level-id"]?.startsWith("64") == true
                isHigh == wantHigh
            } ?: sameType.last()
        }
        return sameType.first()
    }

    private fun buildHardwareEncoder(entry: HardwareCodecEntry, requested: VideoCodecInfo): VideoEncoder? {
        val caps = runCatching {
            entry.mediaCodecInfo.getCapabilitiesForType(entry.mimeType.mimeType())
        }.getOrNull() ?: return null
        val surfaceColorFormat = MediaCodecUtils.selectColorFormat(MediaCodecUtils.TEXTURE_COLOR_FORMATS, caps)
        val yuvColorFormat = MediaCodecUtils.selectColorFormat(MediaCodecUtils.ENCODER_COLOR_FORMATS, caps)
        if (surfaceColorFormat == null || yuvColorFormat == null) return null

        val codecName = entry.mediaCodecInfo.name
        val bitrateAdjuster: BitrateAdjuster = when {
            codecName.startsWith("OMX.Exynos.", ignoreCase = true) && entry.mimeType == VideoCodecMimeType.H264 ->
                FramerateBitrateAdjuster()
            codecName.startsWith("OMX.Exynos.", ignoreCase = true) && entry.mimeType == VideoCodecMimeType.VP8 ->
                DynamicBitrateAdjuster()
            else -> BaseBitrateAdjuster()
        }

        // Request a keyframe every 4 seconds (balances fast viewer recovery with low bandwidth spikes)
        val keyFrameIntervalSec = 4
        val forcedKeyFrameIntervalMs = 0

        return HardwareVideoEncoder(
            codecWrapperFactory,
            codecName,
            entry.mimeType,
            surfaceColorFormat,
            yuvColorFormat,
            requested.params,
            keyFrameIntervalSec,
            forcedKeyFrameIntervalMs,
            bitrateAdjuster,
            sharedEgl14Context
        )
    }

    private class LowLatencyMediaCodecWrapperFactory : MediaCodecWrapperFactory {
        private val delegateFactory = MediaCodecWrapperFactoryImpl()

        override fun createByCodecName(name: String): MediaCodecWrapper {
            val delegate = delegateFactory.createByCodecName(name)
            return LowLatencyMediaCodecWrapper(name, delegate)
        }
    }

    private class LowLatencyMediaCodecWrapper(
        private val codecName: String,
        private val delegate: MediaCodecWrapper
    ) : MediaCodecWrapper by delegate {
        override fun configure(
            format: MediaFormat,
            surface: Surface?,
            crypto: MediaCrypto?,
            flags: Int
        ) {
            val lowLatencySupported = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching {
                    val mime = format.getString(MediaFormat.KEY_MIME)
                    if (mime != null) {
                        delegate.codecInfo
                            .getCapabilitiesForType(mime)
                            .isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency)
                    } else false
                }.getOrDefault(false)
            } else false

            // Clone tuning parameters onto format for smooth real-time screen encoding
            val enhanced = MediaFormat(format).apply {
                setInteger(MediaFormat.KEY_PRIORITY, 0) // 0 = realtime priority
                setInteger(MediaFormat.KEY_OPERATING_RATE, 60)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && lowLatencySupported) {
                    setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
                }
            }
            try {
                delegate.configure(enhanced, surface, crypto, flags)
                Log.i(TAG, "Configured HW codec $codecName realtime (operatingRate=60, lowLatency=$lowLatencySupported)")
            } catch (err: Throwable) {
                Log.w(TAG, "Realtime MediaFormat hints rejected by $codecName (${err.message}); using standard config")
                delegate.configure(format, surface, crypto, flags)
            }
        }
    }

    private companion object {
        const val TAG = "ScreenLinkHW"
    }
}
