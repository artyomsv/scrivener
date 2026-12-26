// The end times of the vault are server times (part 08, section 3.7). A wrong clock of the device must not
// change what the page says about them.

let ahead = 0;

/** Takes the header "Date" of an answer. It has full seconds only. */
export function noteServerTime(date: string | null): void {
  const time = date === null ? NaN : Date.parse(date);
  if (!Number.isNaN(time)) ahead = time - Date.now();
}

/** Milliseconds since 1970. Before the first answer, it is the clock of the device. */
export function serverNow(): number {
  return Date.now() + ahead;
}
