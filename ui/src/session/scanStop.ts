import { openPeriod } from "./openPeriod";

/**
 * Everything outside of the button that ends a scan (part 08, section 5). It counts from the press on, also
 * while the camera part still loads. "signal" ends the listening.
 */
export function listenForStop(
  stop: (why: "STOPPED" | "HIDDEN") => void,
  signal: AbortSignal,
): void {
  window.addEventListener(
    "keydown",
    (event) => {
      if (event.key !== "Escape") return;
      // Else the same key would also shut the dialog around the fields.
      event.preventDefault();
      event.stopPropagation();
      stop("STOPPED");
    },
    { capture: true, signal },
  );
  document.addEventListener(
    "visibilitychange",
    () => {
      if (document.hidden) stop("HIDDEN");
    },
    { signal },
  );
  // A lock.
  openPeriod().signal.addEventListener(
    "abort",
    () => {
      stop("STOPPED");
    },
    { signal },
  );
  if (document.hidden) stop("HIDDEN");
}
