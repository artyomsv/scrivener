// The end times of the vault are server times (part 08, section 3.7). A wrong clock of the device must not
// change what the page says about them.

interface Anchor {
  server: number;
  device: number;
  running: number;
}

/** Of the last answer. Undefined before the first one. */
let anchor: Anchor | undefined;

/** Takes the header "Date" of an answer. It has full seconds only. */
export function noteServerTime(date: string | null): void {
  const server = date === null ? NaN : Date.parse(date);
  if (Number.isNaN(server)) return;
  anchor = { server, device: Date.now(), running: performance.now() };
}

/** Milliseconds since 1970. Before the first answer, it is the clock of the device. */
export function serverNow(): number {
  if (anchor === undefined) return Date.now();
  // The running time can stand still while the device sleeps, and somebody can set the clock back. The longer
  // one of both is right in each of these cases, so an end never comes too late.
  const passed = Math.max(
    Date.now() - anchor.device,
    performance.now() - anchor.running,
  );
  return anchor.server + passed;
}
