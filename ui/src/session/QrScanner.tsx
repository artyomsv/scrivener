import { decodeQR } from "qr/decode.js";
import { type ReactElement, useEffect, useEffectEvent, useRef } from "react";
import { useText } from "../i18n/useText";
import { type CameraEnd, watchCamera } from "./camera";
import { groupsOfKeyCode } from "./keyCode";
import styles from "./QrScanner.module.css";

export interface QrScannerProps {
  /** Ended: the scan is over, and the camera goes off or never on. */
  signal: AbortSignal;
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
  signal,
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
    if (view === null || signal.aborted) return undefined;
    const off = new AbortController();
    const stop = (): void => {
      off.abort();
    };
    signal.addEventListener("abort", stop, { signal: off.signal });
    void watchCamera(view, (picture) => isFound(picture), off.signal).then(
      (why) => {
        if (!off.signal.aborted) ended(why);
      },
    );
    return stop;
  }, [signal]);

  return (
    <video
      ref={video}
      className={styles["camera"]}
      aria-label={text("recovery_key.camera")}
      // A picture is no control. Firefox makes each video a stop of the Tab key, and a playing one two
      // stops: the second one is inside the video and shows no focus ring.
      tabIndex={-1}
      muted
      playsInline
    />
  );
}
