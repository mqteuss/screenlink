export type AudioDeviceLite = {
  kind: string;
  deviceId: string;
  label: string;
};

export type VoiceMicErrorKind = 'denied' | 'aborted' | 'unavailable';

export type AcquireVoiceStreamSuccess = {
  ok: true;
  stream: MediaStream;
  usedFallback: boolean;
  deviceLabel: string;
  notice: string | null;
};

export type AcquireVoiceStreamFailure = {
  ok: false;
  errorKind: VoiceMicErrorKind;
  message: string;
};

export type AcquireVoiceStreamResult = AcquireVoiceStreamSuccess | AcquireVoiceStreamFailure;

export type AcquireVoiceStreamParams = {
  preferredDeviceId?: string | null;
  availableDevices?: readonly AudioDeviceLite[];
  getUserMedia: (constraints: MediaStreamConstraints) => Promise<MediaStream>;
};

const FALLBACK_NOTICE = 'Microfone selecionado indisponível; usando o padrão do sistema.';

function getErrorName(error: unknown): string {
  if (!error || typeof error !== 'object') return '';
  const name = (error as { name?: unknown }).name;
  return typeof name === 'string' ? name : '';
}

function resolveTrackLabel(
  stream: MediaStream,
  preferredDeviceId: string | null,
  availableDevices: readonly AudioDeviceLite[]
): string {
  try {
    const trackLabel = stream.getAudioTracks?.()[0]?.label?.trim();
    if (trackLabel) return trackLabel;
  } catch {
    // Ignore track inspection failures on partial mocks.
  }
  if (preferredDeviceId) {
    const matched = availableDevices.find(
      device => device.kind === 'audioinput' && device.deviceId === preferredDeviceId && device.label?.trim()
    );
    if (matched) return matched.label.trim();
  }
  return '';
}

function mapMicError(error: unknown): AcquireVoiceStreamFailure {
  const name = getErrorName(error);
  if (name === 'NotAllowedError' || name === 'PermissionDeniedError') {
    return {
      ok: false,
      errorKind: 'denied',
      message: 'Permita o acesso ao microfone para gravar áudio.'
    };
  }
  if (name === 'AbortError') {
    return {
      ok: false,
      errorKind: 'aborted',
      message: 'Acesso ao microfone cancelado.'
    };
  }
  if (name === 'NotFoundError' || name === 'OverconstrainedError') {
    return {
      ok: false,
      errorKind: 'unavailable',
      message: 'Nenhum microfone disponível neste dispositivo.'
    };
  }
  return {
    ok: false,
    errorKind: 'unavailable',
    message: 'Não foi possível acessar o microfone.'
  };
}

export async function acquireVoiceRecordingStream({
  preferredDeviceId,
  availableDevices = [],
  getUserMedia
}: AcquireVoiceStreamParams): Promise<AcquireVoiceStreamResult> {
  const cleanedPreferred = typeof preferredDeviceId === 'string' ? preferredDeviceId.trim() : '';
  const useSpecificDevice = Boolean(cleanedPreferred && cleanedPreferred !== 'default');

  if (useSpecificDevice) {
    try {
      const stream = await getUserMedia({
        audio: { deviceId: { exact: cleanedPreferred } }
      });
      return {
        ok: true,
        stream,
        usedFallback: false,
        deviceLabel: resolveTrackLabel(stream, cleanedPreferred, availableDevices),
        notice: null
      };
    } catch (error) {
      const name = getErrorName(error);
      if (name === 'NotAllowedError' || name === 'PermissionDeniedError' || name === 'AbortError') {
        return mapMicError(error);
      }
      if (name !== 'OverconstrainedError' && name !== 'NotFoundError') {
        return mapMicError(error);
      }

      // Selected microphone unplugged or unavailable: fall back once to system default.
      try {
        const fallbackStream = await getUserMedia({ audio: true });
        return {
          ok: true,
          stream: fallbackStream,
          usedFallback: true,
          deviceLabel: resolveTrackLabel(fallbackStream, null, availableDevices) || 'Microfone padrão',
          notice: FALLBACK_NOTICE
        };
      } catch (fallbackError) {
        return mapMicError(fallbackError);
      }
    }
  }

  try {
    const stream = await getUserMedia({ audio: true });
    return {
      ok: true,
      stream,
      usedFallback: false,
      deviceLabel: resolveTrackLabel(stream, null, availableDevices),
      notice: null
    };
  } catch (error) {
    return mapMicError(error);
  }
}
