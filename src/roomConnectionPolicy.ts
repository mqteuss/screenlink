export type RoomConnectionPhase = 'joining' | 'recovering';

export const ROOM_CONNECTION_LIMIT_MS: Record<RoomConnectionPhase, number> = {
  joining: 25_000,
  recovering: 30_000
};

/** Logical room attempt, independent of the lifetime/number of replaced sockets. */
export class RoomConnectionWindow {
  private active: { phase: RoomConnectionPhase; endsAt: number } | null = null;

  private readonly now: () => number;

  constructor(now: () => number = () => performance.now()) {
    this.now = now;
  }

  begin(phase: RoomConnectionPhase): number {
    if (this.active?.phase !== phase) {
      this.active = { phase, endsAt: this.now() + ROOM_CONNECTION_LIMIT_MS[phase] };
    }
    return this.remaining()!;
  }

  remaining(): number | null {
    return this.active ? Math.max(0, this.active.endsAt - this.now()) : null;
  }

  reset() { this.active = null; }
}

export function isTerminalRoomFailure(code: string, joined: boolean, owner: boolean): boolean {
  if (code === 'ROOM_NOT_FOUND' && joined && !owner) return false;
  return !joined || code === 'ROOM_NOT_FOUND' || code === 'HOST_OFFLINE' || code === 'ROOM_FULL';
}

export type IncomingInviteJoin = { id: string; roomId: string; ownerId: string; generation: number };

export function canStartRoom(hasSession: boolean, leaving: boolean): boolean {
  return !hasSession && !leaving;
}

export function isConfirmedInviteJoin(
  pending: IncomingInviteJoin | null,
  ownerId: string | null,
  generation: number,
  roomId: string
): pending is IncomingInviteJoin {
  return !!pending && pending.ownerId === ownerId && pending.generation === generation && pending.roomId === roomId;
}
