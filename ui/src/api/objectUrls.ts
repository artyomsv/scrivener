import { clearAtLock } from "./openedData";

// The only place that makes "blob:" addresses. The browser keeps the file of such an address until
// somebody takes the address back, so a lock takes all of them back (part 08, section 4, step 4).

const living = new Set<string>();

export function makeObjectUrl(file: Blob): string {
  const url = URL.createObjectURL(file);
  living.add(url);
  return url;
}

export function dropObjectUrl(url: string): void {
  URL.revokeObjectURL(url);
  living.delete(url);
}

/** Safari reads the address some time after the click. A lock takes it back earlier. */
const SAVE_MILLISECONDS = 10_000;

/**
 * Saves a file on the device, and never shows it (part 08, section 3.6). The browser gets the name only
 * here, in the page: it is in no address and in no header.
 */
export function saveFile(file: Blob, name: string): void {
  const url = makeObjectUrl(file);
  const link = document.createElement("a");
  link.href = url;
  link.download = name;
  link.click();
  // PLANTED FAULT 4: the address is forgotten and never given back.
  setTimeout(() => {
    living.delete(url);
  }, SAVE_MILLISECONDS);
}

clearAtLock(() => {
  living.forEach(dropObjectUrl);
});
