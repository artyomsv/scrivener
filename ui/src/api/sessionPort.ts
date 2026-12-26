// The only way from api to session (part 08, section 2.2). app connects both at the start.

/** The time from one unlock to the next lock (part 08, section 4). */
export interface OpenPeriod {
  /** Grows with each lock. */
  number: number;
  /** Aborted at the end of this period. */
  signal: AbortSignal;
  /**
   * There after a lock that the service has not confirmed. Until it ends, no opened data may be read: the
   * service still gives it, and a page that stays would show it again.
   */
  mayRead?: Promise<void> | undefined;
}

export interface SessionPort {
  openPeriod: () => OpenPeriod;
}

let connected: SessionPort | null = null;

export function connectSession(port: SessionPort): void {
  connected = port;
}

export function openPeriod(): OpenPeriod {
  // Without the session, an answer of an old period could reach a page.
  if (connected === null) throw new Error("app has not connected the session");
  return connected.openPeriod();
}
