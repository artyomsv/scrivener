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

clearAtLock(() => {
  living.forEach(dropObjectUrl);
});
