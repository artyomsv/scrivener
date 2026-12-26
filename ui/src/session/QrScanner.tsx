import { decodeQR } from "qr/decode.js";
import { type ReactElement, useEffect, useEffectEvent, useRef } from "react";
import { useText } from "../i18n/useText";
import { type CameraEnd, watchCamera } from "./camera";
import { groupsOfKeyCode } from "./keyCode";
import { openPeriod } from "./openPeriod";
import styles from "./QrScanner.module.css";

export interface QrScannerProps {
  /** The 9 groups of the key. They are not checked yet. */
  onKey: (groups: string[]) => void;
  /** A code that is no recovery key was in the picture. */
  onOther: () => void;
  onEnd: (why: CameraEnd) => void;
}

function readCode(picture: ImageData): string | null {
  try {
    return decodeQR(picture);
  } catch {
    // The library throws if the picture has no code. Its message goes nowhere.
    return null;
  }
}

/**
 * Reads the QR code of the paper with the camera (part 08, section 5). The camera is on as long as this
 * component is on the page, or shorter. Only a press loads this file.
 */
export function QrScanner({
  onKey,
  onOther,
  onEnd,
}: QrScannerProps): ReactElement {
  const text = useText();
  const video = useRef<HTMLVideoElement>(null);

  const isFound = useEffectEvent((picture: ImageData): boolean => {
    const scanned = readCode(picture);
    if (scanned === null) return false;
    const groups = groupsOfKeyCode(scanned);
    if (groups === null) {
      onOther();
      return false;
    }
    onKey(groups);
    return true;
  });
  const ended = useEffectEvent(onEnd);

  useEffect(() => {
    const view = video.current;
    if (view === null) return undefined;
    const off = new AbortController();
    const { signal } = off;
    const stop = (why: CameraEnd): void => {
      if (signal.aborted) return;
      off.abort();
      ended(why);
    };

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
    const work = document.hidden
      ? Promise.resolve<CameraEnd>("HIDDEN")
      : watchCamera(view, (picture) => isFound(picture), signal);
    void work.then(stop);
    return () => {
      off.abort();
    };
  }, []);

  return (
    <video
      ref={video}
      className={styles["camera"]}
      aria-label={text("recovery_key.camera")}
      muted
      playsInline
    />
  );
}
