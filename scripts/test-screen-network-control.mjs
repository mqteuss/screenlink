import assert from 'node:assert/strict';
import {
  ADAPTIVE_NETWORK_PROFILES,
  SCREEN_AUDIO_BITRATE_BPS,
  SCREEN_AUDIO_CONSTRAINTS,
  SCREEN_VIDEO_START_BITRATE_KBPS,
  adaptiveTargetBitrateMbps,
  enhanceScreenMediaSdp,
  extractPeerNetworkMetrics,
  updateAdaptiveNetworkLevel
} from '../src/screenNetworkControl.ts';

function makeStatsReport(entries) {
  return {
    forEach(callback) {
      for (const entry of entries) callback(entry);
    }
  };
}

function makeVideoStats({
  timestamp,
  bytesSent,
  packetsSent,
  packetsLost,
  remoteTimestamp = timestamp,
  availableOutgoingBitrate = 5_000_000,
  rttSeconds = 0.01,
  qualityLimitationReason = 'none',
  ssrc = 123456,
  outboundId = 'OTV01',
  remoteId = 'RIV01',
  active = true
}) {
  const stats = [
    {
      id: 'T01',
      type: 'transport',
      selectedCandidatePairId: 'CP01'
    },
    {
      id: 'CP01',
      type: 'candidate-pair',
      selected: true,
      nominated: true,
      state: 'succeeded',
      currentRoundTripTime: rttSeconds,
      availableOutgoingBitrate
    },
    {
      id: outboundId,
      type: 'outbound-rtp',
      isRemote: false,
      kind: 'video',
      mediaType: 'video',
      active,
      ssrc,
      remoteId,
      timestamp,
      bytesSent,
      packetsSent,
      qualityLimitationReason
    }
  ];

  if (packetsLost !== null && packetsLost !== undefined) {
    stats.push({
      id: remoteId,
      type: 'remote-inbound-rtp',
      kind: 'video',
      mediaType: 'video',
      ssrc,
      localId: outboundId,
      timestamp: remoteTimestamp,
      packetsLost,
      roundTripTime: rttSeconds
    });
  }

  return makeStatsReport(stats);
}

// 1. Packet loss math (Validation #4)
{
  const state = { networkLevel: 0, poorNetworkSamples: 0, healthyNetworkSamples: 0 };
  let snapshot = null;

  // Baseline sample: no deltas yet
  const s0 = extractPeerNetworkMetrics(
    makeVideoStats({ timestamp: 1_000, bytesSent: 100_000, packetsSent: 500, packetsLost: 10 }),
    snapshot
  );
  assert.equal(s0.metrics.packetLoss, null);
  assert.equal(s0.metrics.outboundMbps, null);
  snapshot = s0.snapshot;

  // Sample 1: 100 sent, 6 lost -> exact 6% (0.06), first poor sample does not degrade yet
  const s1 = extractPeerNetworkMetrics(
    makeVideoStats({ timestamp: 3_000, bytesSent: 350_000, packetsSent: 600, packetsLost: 16 }),
    snapshot
  );
  assert.equal(s1.metrics.packetLoss, 0.06);
  snapshot = s1.snapshot;
  const target = adaptiveTargetBitrateMbps(720, 30, 1, state.networkLevel);
  assert.equal(updateAdaptiveNetworkLevel(state, s1.metrics, target), false);
  assert.equal(state.networkLevel, 0);
  assert.equal(state.poorNetworkSamples, 1);

  // Sample 2: another 100 sent, 6 lost -> exact 6% (0.06), second poor sample triggers level reduction
  const s2 = extractPeerNetworkMetrics(
    makeVideoStats({ timestamp: 5_000, bytesSent: 600_000, packetsSent: 700, packetsLost: 22 }),
    snapshot
  );
  assert.equal(s2.metrics.packetLoss, 0.06);
  snapshot = s2.snapshot;
  assert.equal(updateAdaptiveNetworkLevel(state, s2.metrics, target), true);
  assert.equal(state.networkLevel, 1);

  // Zero-packet interval (ΔpacketsSent = 0) with 0 lost and with delayed ΔpacketsLost = 2 -> null, no degradation
  const sZero0 = extractPeerNetworkMetrics(
    makeVideoStats({ timestamp: 7_000, bytesSent: 600_000, packetsSent: 700, packetsLost: 22 }),
    snapshot
  );
  assert.equal(sZero0.metrics.packetLoss, null);
  assert.equal(updateAdaptiveNetworkLevel(state, sZero0.metrics, target), false);
  assert.equal(state.networkLevel, 1);

  const sZeroDelayed = extractPeerNetworkMetrics(
    makeVideoStats({ timestamp: 9_000, bytesSent: 600_000, packetsSent: 700, packetsLost: 24 }),
    sZero0.snapshot
  );
  assert.equal(sZeroDelayed.metrics.packetLoss, null);
  assert.equal(updateAdaptiveNetworkLevel(state, sZeroDelayed.metrics, target), false);
  assert.equal(state.networkLevel, 1);
}

// 2. Counter resets (packetsSent decrease, packetsLost decrease, SSRC change)
{
  const base = extractPeerNetworkMetrics(
    makeVideoStats({ timestamp: 1_000, bytesSent: 200_000, packetsSent: 1_000, packetsLost: 20 }),
    null
  ).snapshot;

  const sentReset = extractPeerNetworkMetrics(
    makeVideoStats({ timestamp: 3_000, bytesSent: 50_000, packetsSent: 100, packetsLost: 22 }),
    base
  );
  assert.equal(sentReset.metrics.packetLoss, null);
  assert.equal(sentReset.metrics.outboundMbps, null);

  const afterSentReset = extractPeerNetworkMetrics(
    makeVideoStats({ timestamp: 5_000, bytesSent: 150_000, packetsSent: 200, packetsLost: 25 }),
    sentReset.snapshot
  );
  assert.equal(afterSentReset.metrics.packetLoss, 3 / 100);

  const lostReset = extractPeerNetworkMetrics(
    makeVideoStats({ timestamp: 7_000, bytesSent: 250_000, packetsSent: 300, packetsLost: 2 }),
    afterSentReset.snapshot
  );
  assert.equal(lostReset.metrics.packetLoss, null);

  const afterLostReset = extractPeerNetworkMetrics(
    makeVideoStats({ timestamp: 9_000, bytesSent: 350_000, packetsSent: 400, packetsLost: 6 }),
    lostReset.snapshot
  );
  assert.equal(afterLostReset.metrics.packetLoss, 4 / 100);

  const ssrcChanged = extractPeerNetworkMetrics(
    makeVideoStats({ timestamp: 11_000, bytesSent: 500_000, packetsSent: 500, packetsLost: 10, ssrc: 999999 }),
    afterLostReset.snapshot
  );
  assert.equal(ssrcChanged.metrics.packetLoss, null);
  assert.equal(ssrcChanged.metrics.outboundMbps, null);

  const afterSsrcChange = extractPeerNetworkMetrics(
    makeVideoStats({ timestamp: 13_000, bytesSent: 700_000, packetsSent: 700, packetsLost: 14, ssrc: 999999 }),
    ssrcChanged.snapshot
  );
  assert.equal(afterSsrcChange.metrics.packetLoss, 4 / 200);
}

// 3. Same-stream matching & inactive stream filtering
{
  const mismatchedReport = makeStatsReport([
    { id: 'T01', type: 'transport', selectedCandidatePairId: 'CP01' },
    { id: 'CP01', type: 'candidate-pair', selected: true, currentRoundTripTime: 0.01, availableOutgoingBitrate: 5_000_000 },
    { id: 'OV1', type: 'outbound-rtp', isRemote: false, kind: 'video', active: true, ssrc: 111, timestamp: 1_000, bytesSent: 100_000, packetsSent: 500 },
    { id: 'RI2', type: 'remote-inbound-rtp', kind: 'video', ssrc: 222, timestamp: 1_000, packetsLost: 50, roundTripTime: 0.02 }
  ]);
  const r0 = extractPeerNetworkMetrics(mismatchedReport, null);
  assert.equal(r0.metrics.packetLoss, null);

  const mismatchedReport2 = makeStatsReport([
    { id: 'T01', type: 'transport', selectedCandidatePairId: 'CP01' },
    { id: 'CP01', type: 'candidate-pair', selected: true, currentRoundTripTime: 0.01, availableOutgoingBitrate: 5_000_000 },
    { id: 'OV1', type: 'outbound-rtp', isRemote: false, kind: 'video', active: true, ssrc: 111, timestamp: 3_000, bytesSent: 200_000, packetsSent: 600 },
    { id: 'RI2', type: 'remote-inbound-rtp', kind: 'video', ssrc: 222, timestamp: 3_000, packetsLost: 60, roundTripTime: 0.02 }
  ]);
  const r1 = extractPeerNetworkMetrics(mismatchedReport2, r0.snapshot);
  assert.equal(r1.metrics.packetLoss, null);

  // Inactive old SSRC with higher packetsSent should be ignored in favor of active SSRC
  const multiSsrc1 = makeStatsReport([
    { id: 'T01', type: 'transport', selectedCandidatePairId: 'CP01' },
    { id: 'CP01', type: 'candidate-pair', selected: true, currentRoundTripTime: 0.01, availableOutgoingBitrate: 5_000_000 },
    { id: 'OV_OLD', type: 'outbound-rtp', isRemote: false, kind: 'video', active: false, ssrc: 111, remoteId: 'RI_OLD', timestamp: 1_000, bytesSent: 9_000_000, packetsSent: 9_000 },
    { id: 'RI_OLD', type: 'remote-inbound-rtp', kind: 'video', ssrc: 111, localId: 'OV_OLD', timestamp: 1_000, packetsLost: 900, roundTripTime: 0.01 },
    { id: 'OV_NEW', type: 'outbound-rtp', isRemote: false, kind: 'video', active: true, ssrc: 222, remoteId: 'RI_NEW', timestamp: 1_000, bytesSent: 100_000, packetsSent: 100 },
    { id: 'RI_NEW', type: 'remote-inbound-rtp', kind: 'video', ssrc: 222, localId: 'OV_NEW', timestamp: 1_000, packetsLost: 1, roundTripTime: 0.01 }
  ]);
  const m0 = extractPeerNetworkMetrics(multiSsrc1, null);
  assert.equal(m0.snapshot?.streamKey, 'ssrc:222');

  const multiSsrc2 = makeStatsReport([
    { id: 'T01', type: 'transport', selectedCandidatePairId: 'CP01' },
    { id: 'CP01', type: 'candidate-pair', selected: true, currentRoundTripTime: 0.01, availableOutgoingBitrate: 5_000_000 },
    { id: 'OV_OLD', type: 'outbound-rtp', isRemote: false, kind: 'video', active: false, ssrc: 111, remoteId: 'RI_OLD', timestamp: 3_000, bytesSent: 9_000_000, packetsSent: 9_000 },
    { id: 'RI_OLD', type: 'remote-inbound-rtp', kind: 'video', ssrc: 111, localId: 'OV_OLD', timestamp: 3_000, packetsLost: 900, roundTripTime: 0.01 },
    { id: 'OV_NEW', type: 'outbound-rtp', isRemote: false, kind: 'video', active: true, ssrc: 222, remoteId: 'RI_NEW', timestamp: 3_000, bytesSent: 200_000, packetsSent: 200 },
    { id: 'RI_NEW', type: 'remote-inbound-rtp', kind: 'video', ssrc: 222, localId: 'OV_NEW', timestamp: 3_000, packetsLost: 4, roundTripTime: 0.01 }
  ]);
  const m1 = extractPeerNetworkMetrics(multiSsrc2, m0.snapshot);
  assert.equal(m1.metrics.packetLoss, 3 / 100);
}

// 4. Stale RTCP report preserves baseline and aligns next interval
{
  const s0 = extractPeerNetworkMetrics(
    makeVideoStats({ timestamp: 1_000, remoteTimestamp: 1_000, bytesSent: 100_000, packetsSent: 100, packetsLost: 1 }),
    null
  );
  // Stale RTCP RR (remoteTimestamp unchanged at 1_000, packetsLost unchanged at 1), while outbound advanced to 200
  const sStale = extractPeerNetworkMetrics(
    makeVideoStats({ timestamp: 3_000, remoteTimestamp: 1_000, bytesSent: 200_000, packetsSent: 200, packetsLost: 1 }),
    s0.snapshot
  );
  assert.equal(sStale.metrics.packetLoss, null);

  // Next RTCP RR arrives at 5_000 with 5 total lost -> delta is (5 - 1) / (300 - 100) = 4 / 200 = 0.02
  const sFresh = extractPeerNetworkMetrics(
    makeVideoStats({ timestamp: 5_000, remoteTimestamp: 5_000, bytesSent: 300_000, packetsSent: 300, packetsLost: 5 }),
    sStale.snapshot
  );
  assert.equal(sFresh.metrics.packetLoss, 4 / 200);
}

// 5. Adaptive control: bandwidthLimited with headroom stays at level 0 and recovers from level 3
{
  // 3 viewers at 720p/30 -> target = 3.6 Mb/s
  const target3 = adaptiveTargetBitrateMbps(720, 30, 3, 0);
  assert.equal(target3, 3.6);

  const peer2 = { networkLevel: 0, poorNetworkSamples: 0, healthyNetworkSamples: 0 };
  const peer3 = { networkLevel: 0, poorNetworkSamples: 0, healthyNetworkSamples: 0 };
  for (let i = 0; i < 6; i += 1) {
    assert.equal(
      updateAdaptiveNetworkLevel(
        peer2,
        { rttMs: 1, packetLoss: 0, availableOutgoingMbps: 5.14, outboundMbps: 3.4, bandwidthLimited: true },
        target3
      ),
      false
    );
    assert.equal(
      updateAdaptiveNetworkLevel(
        peer3,
        { rttMs: 1, packetLoss: 0, availableOutgoingMbps: 4.67, outboundMbps: 3.4, bandwidthLimited: true },
        target3
      ),
      false
    );
  }
  assert.equal(peer2.networkLevel, 0);
  assert.equal(peer3.networkLevel, 0);

  // Recovery from level 3 -> 2 -> 1 -> 0 even while bandwidthLimited === true when headroom is sustained
  const recovering = { networkLevel: 3, poorNetworkSamples: 0, healthyNetworkSamples: 0 };
  for (let step = 0; step < 15; step += 1) {
    const currentTarget = adaptiveTargetBitrateMbps(720, 30, 3, recovering.networkLevel);
    const recoveryTarget = adaptiveTargetBitrateMbps(720, 30, 3, Math.max(0, recovering.networkLevel - 1));
    updateAdaptiveNetworkLevel(
      recovering,
      { rttMs: 1, packetLoss: 0, availableOutgoingMbps: 5.0, outboundMbps: 3.5, bandwidthLimited: true },
      currentTarget,
      recoveryTarget
    );
  }
  assert.equal(recovering.networkLevel, 0);
}

// 6. Dynamic targets across peer counts and resolutions
{
  const target6Peers = adaptiveTargetBitrateMbps(720, 30, 6, 0); // 18 / 6 = 3.0 Mb/s
  assert.equal(target6Peers, 3.0);
  const state6 = { networkLevel: 0, poorNetworkSamples: 0, healthyNetworkSamples: 0 };
  for (let i = 0; i < 4; i += 1) {
    assert.equal(
      updateAdaptiveNetworkLevel(
        state6,
        { rttMs: 20, packetLoss: 0, availableOutgoingMbps: 3.2, outboundMbps: 2.9, bandwidthLimited: true },
        target6Peers
      ),
      false
    );
  }
  assert.equal(state6.networkLevel, 0);

  const target480 = adaptiveTargetBitrateMbps(480, 30, 1, 0); // 1.6 Mb/s
  assert.equal(target480, 1.6);
  const target1080_60 = adaptiveTargetBitrateMbps(1080, 60, 2, 0); // min(14.0, 9.0) = 9.0 Mb/s
  assert.equal(target1080_60, 9.0);
}

// 7. Genuine congestion drops and recovers; missing/degraded metrics still trigger poor
{
  const congested = { networkLevel: 0, poorNetworkSamples: 0, healthyNetworkSamples: 0 };
  // Available 1.2 Mb/s on 3.6 Mb/s target -> drops all the way to level 3 without oscillation
  for (let i = 0; i < 10; i += 1) {
    const currentTarget = adaptiveTargetBitrateMbps(720, 30, 1, congested.networkLevel);
    const recoveryTarget = adaptiveTargetBitrateMbps(720, 30, 1, Math.max(0, congested.networkLevel - 1));
    updateAdaptiveNetworkLevel(
      congested,
      { rttMs: 40, packetLoss: 0.01, availableOutgoingMbps: 1.2, outboundMbps: 1.0, bandwidthLimited: true },
      currentTarget,
      recoveryTarget
    );
  }
  assert.equal(congested.networkLevel, ADAPTIVE_NETWORK_PROFILES.length - 1);

  // Restriction lifted (5.0 Mb/s) -> recovers back to 0
  for (let i = 0; i < 15; i += 1) {
    const currentTarget = adaptiveTargetBitrateMbps(720, 30, 1, congested.networkLevel);
    const recoveryTarget = adaptiveTargetBitrateMbps(720, 30, 1, Math.max(0, congested.networkLevel - 1));
    updateAdaptiveNetworkLevel(
      congested,
      { rttMs: 12, packetLoss: 0, availableOutgoingMbps: 5.0, outboundMbps: 3.5, bandwidthLimited: false },
      currentTarget,
      recoveryTarget
    );
  }
  assert.equal(congested.networkLevel, 0);

  // bandwidthLimited with null availableOutgoingMbps, elevated RTT (250 ms), or 3% loss still counts as poor
  for (const badMetrics of [
    { rttMs: 10, packetLoss: 0, availableOutgoingMbps: null, outboundMbps: 1.5, bandwidthLimited: true },
    { rttMs: 250, packetLoss: 0, availableOutgoingMbps: 5.0, outboundMbps: 2.0, bandwidthLimited: true },
    { rttMs: 10, packetLoss: 0.03, availableOutgoingMbps: 5.0, outboundMbps: 2.0, bandwidthLimited: true }
  ]) {
    const peer = { networkLevel: 0, poorNetworkSamples: 0, healthyNetworkSamples: 0 };
    assert.equal(updateAdaptiveNetworkLevel(peer, badMetrics, 3.6), false);
    assert.equal(updateAdaptiveNetworkLevel(peer, badMetrics, 3.6), true);
    assert.equal(peer.networkLevel, 1);
  }
}

// 8. Application-limited (ALR) high-FPS stream (1080p60) must not falsely degrade or deadlock recovery
{
  const target1080p60 = adaptiveTargetBitrateMbps(1080, 60, 1, 0); // 14.0 Mb/s
  assert.equal(target1080p60, 14.0);
  const alrPeer = { networkLevel: 0, poorNetworkSamples: 0, healthyNetworkSamples: 0 };
  for (let i = 0; i < 8; i += 1) {
    assert.equal(
      updateAdaptiveNetworkLevel(
        alrPeer,
        { rttMs: 12, packetLoss: 0, availableOutgoingMbps: 5.7, outboundMbps: 2.6, bandwidthLimited: false },
        target1080p60
      ),
      false
    );
  }
  assert.equal(alrPeer.networkLevel, 0);

  // If an ALR stream did drop temporarily, it must recover back to level 0 when sending well below target with ample headroom
  const recoveringAlr = { networkLevel: 2, poorNetworkSamples: 0, healthyNetworkSamples: 0 };
  for (let i = 0; i < 10; i += 1) {
    const currentTarget = adaptiveTargetBitrateMbps(1080, 60, 1, recoveringAlr.networkLevel);
    const recoveryTarget = adaptiveTargetBitrateMbps(1080, 60, 1, Math.max(0, recoveringAlr.networkLevel - 1));
    updateAdaptiveNetworkLevel(
      recoveringAlr,
      { rttMs: 10, packetLoss: 0, availableOutgoingMbps: 6.5, outboundMbps: 2.6, bandwidthLimited: false },
      currentTarget,
      recoveryTarget
    );
  }
  assert.equal(recoveringAlr.networkLevel, 0);

  // A genuinely capped 2.0 Mb/s link at level 2 (target 1.73 Mb/s, outbound 1.5 Mb/s) must NOT oscillate upward
  const cappedLink = { networkLevel: 2, poorNetworkSamples: 0, healthyNetworkSamples: 0 };
  for (let i = 0; i < 10; i += 1) {
    const currentTarget = adaptiveTargetBitrateMbps(720, 30, 1, cappedLink.networkLevel);
    const recoveryTarget = adaptiveTargetBitrateMbps(720, 30, 1, Math.max(0, cappedLink.networkLevel - 1));
    assert.equal(
      updateAdaptiveNetworkLevel(
        cappedLink,
        { rttMs: 25, packetLoss: 0, availableOutgoingMbps: 2.0, outboundMbps: 1.5, bandwidthLimited: false },
        currentTarget,
        recoveryTarget
      ),
      false
    );
  }
  assert.equal(cappedLink.networkLevel, 2);
}

// 9. Screen audio constraints & SDP enhancement (stereo 128k only on 2nd m=audio + video start bitrate)
{
  assert.deepEqual(SCREEN_AUDIO_CONSTRAINTS, {
    echoCancellation: false,
    noiseSuppression: false,
    autoGainControl: false,
    channelCount: 2
  });
  assert.equal(SCREEN_AUDIO_BITRATE_BPS, 128_000);
  assert.equal(SCREEN_VIDEO_START_BITRATE_KBPS, 1800);

  const sampleSdp = [
    'v=0',
    'o=- 1 2 IN IP4 127.0.0.1',
    's=-',
    't=0 0',
    'm=audio 9 UDP/TLS/RTP/SAVPF 111',
    'a=rtpmap:111 opus/48000/2',
    'a=fmtp:111 minptime=10;useinbandfec=1',
    'm=video 9 UDP/TLS/RTP/SAVPF 96 97 98',
    'a=rtpmap:96 H264/90000',
    'a=fmtp:96 level-asymmetry-allowed=1;packetization-mode=1;profile-level-id=42e01f',
    'a=rtpmap:97 rtx/90000',
    'a=fmtp:97 apt=96',
    'a=rtpmap:98 VP8/90000',
    'm=audio 9 UDP/TLS/RTP/SAVPF 111',
    'a=rtpmap:111 opus/48000/2',
    'a=fmtp:111 minptime=10;useinbandfec=1',
    ''
  ].join('\r\n');

  const enhanced = enhanceScreenMediaSdp(sampleSdp);
  const sections = enhanced.split(/(?=^m=)/m);
  const voiceAudio = sections.find(s => s.startsWith('m=audio'));
  const screenVideo = sections.find(s => s.startsWith('m=video'));
  const screenAudio = sections.filter(s => s.startsWith('m=audio'))[1];

  // Voice m=audio (section 0) must stay untouched (no stereo=1)
  assert.ok(voiceAudio && !voiceAudio.includes('stereo=1'));
  assert.ok(voiceAudio.includes('a=fmtp:111 minptime=10;useinbandfec=1'));

  // Screen m=audio (section 1) must have stereo=1, sprop-stereo=1, maxaveragebitrate=128000
  assert.ok(screenAudio && screenAudio.includes('stereo=1'));
  assert.ok(screenAudio.includes('sprop-stereo=1'));
  assert.ok(screenAudio.includes('maxaveragebitrate=128000'));
  assert.ok(screenAudio.includes('useinbandfec=1'));

  // Video m=video must set x-google-start-bitrate=1800 on H264 and VP8, never on RTX
  assert.ok(screenVideo && screenVideo.includes('a=fmtp:96 level-asymmetry-allowed=1;packetization-mode=1;profile-level-id=42e01f;x-google-start-bitrate=1800'));
  assert.ok(screenVideo.includes('a=fmtp:98 x-google-start-bitrate=1800'));
  assert.ok(!screenVideo.includes('a=fmtp:97 apt=96;x-google-start-bitrate'));

  // Idempotent if called twice
  assert.equal(enhanceScreenMediaSdp(enhanced), enhanced);
}

console.log('ALL screenNetworkControl tests passed.');
