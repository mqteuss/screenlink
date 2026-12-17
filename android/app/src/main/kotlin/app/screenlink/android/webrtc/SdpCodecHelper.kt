package app.screenlink.android.webrtc

object SdpCodecHelper {
    private val RTPMAP_REGEX = Regex("^a=rtpmap:(\\d+)\\s+([A-Za-z0-9_-]+)/\\d+", RegexOption.IGNORE_CASE)
    private val FMTP_APT_REGEX = Regex("^a=fmtp:(\\d+)\\s+.*\\bapt=(\\d+)", RegexOption.IGNORE_CASE)
    private val FMTP_LINE_REGEX = Regex("^a=fmtp:(\\d+)\\s+(.*)$", RegexOption.IGNORE_CASE)

    /**
     * Reorders the video m-line payload types in an SDP so H.264 (preferring packetization-mode=1)
     * and its associated RTX payload types come first, keeping VP9/AV1/VP8 as automatic fallbacks.
     */
    fun preferVideoCodec(sdp: String, preferredCodec: String = "H264"): String {
        val separator = if (sdp.contains("\r\n")) "\r\n" else "\n"
        val lines = sdp.split(separator).toMutableList()
        val videoIndex = lines.indexOfFirst { it.startsWith("m=video ") }
        if (videoIndex == -1) return sdp

        val nextMediaIndex = ((videoIndex + 1) until lines.size)
            .firstOrNull { lines[it].startsWith("m=") }
            ?: lines.size

        val h264Payloads = mutableListOf<String>()
        val rtxByApt = mutableMapOf<String, MutableList<String>>()
        val fmtpByPayload = mutableMapOf<String, String>()

        for (i in (videoIndex + 1) until nextMediaIndex) {
            val line = lines[i]
            val rtpmap = RTPMAP_REGEX.find(line)
            if (rtpmap != null) {
                val pt = rtpmap.groupValues[1]
                val codec = rtpmap.groupValues[2]
                if (codec.equals(preferredCodec, ignoreCase = true)) {
                    h264Payloads.add(pt)
                }
            }
            val apt = FMTP_APT_REGEX.find(line)
            if (apt != null) {
                val rtxPt = apt.groupValues[1]
                val targetPt = apt.groupValues[2]
                rtxByApt.getOrPut(targetPt) { mutableListOf() }.add(rtxPt)
            }
            val fmtp = FMTP_LINE_REGEX.find(line)
            if (fmtp != null) {
                fmtpByPayload[fmtp.groupValues[1]] = fmtp.groupValues[2]
            }
        }

        if (h264Payloads.isEmpty()) return sdp

        val mParts = lines[videoIndex].split(" ")
        if (mParts.size <= 3) return sdp
        val header = mParts.subList(0, 3)
        val existingPayloads = mParts.subList(3, mParts.size)

        val sortedPreferred = h264Payloads
            .filter { it in existingPayloads }
            .sortedBy { pt ->
                val fmtp = fmtpByPayload[pt].orEmpty()
                if (fmtp.contains("packetization-mode=1")) 0 else 1
            }

        val prioritized = LinkedHashSet<String>()
        for (pt in sortedPreferred) {
            prioritized.add(pt)
            rtxByApt[pt]?.filter { it in existingPayloads }?.forEach { prioritized.add(it) }
        }
        val remaining = existingPayloads.filterNot { it in prioritized }
        lines[videoIndex] = (header + prioritized + remaining).joinToString(" ")
        return lines.joinToString(separator)
    }
}
