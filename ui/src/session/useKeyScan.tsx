import {
  type ComponentType,
  type ReactNode,
  useEffect,
  useRef,
  useState,
} from "react";
import { Button } from "../design/primitives/Button";
import { type TextFunction, useText } from "../i18n/useText";
import type { CameraEnd } from "./camera";
import { loadScanner } from "./loadScanner";
import type { QrScannerProps } from "./QrScanner";
import { listenForStop } from "./scanStop";
import styles from "./useKeyScan.module.css";

type ScanEnd = CameraEnd | "NOT_LOADED";
type ScanNote = ScanEnd | "LOOKING" | "OTHER";

/** None of them holds a part of the code. */
function noteText(text: TextFunction, note: ScanNote): string {
  switch (note) {
    case "LOOKING":
      return text("recovery_key.scan_help");
    case "OTHER":
      return text("recovery_key.scan_other");
    case "FOUND":
      return text("recovery_key.scan_found");
    case "STOPPED":
      return text("recovery_key.scan_stopped");
    case "HIDDEN":
      return text("recovery_key.scan_hidden");
    case "TIME_OVER":
      return text("recovery_key.scan_time_over");
    case "REFUSED":
      return text("recovery_key.scan_refused");
    case "NO_CAMERA":
      return text("recovery_key.scan_no_camera");
    case "FAILED":
      return text("recovery_key.scan_failed");
    case "NOT_LOADED":
      return text("recovery_key.scan_not_loaded");
  }
}

/** From the press to the end of the camera. */
interface Scan {
  signal: AbortSignal;
  /** Only the first call counts. */
  stop: (why: ScanEnd) => void;
  /** Undefined while it loads. */
  Scanner?: ComponentType<QrScannerProps>;
}

export interface KeyScan {
  /** One button that turns the camera on and off, so the focus stays on it. */
  button: ReactNode;
  /** The picture of the camera, and one sentence. */
  view: ReactNode;
  /** The camera goes off, and its sentence goes away. */
  end: () => void;
  /** The person types, so the last sentence is old. A camera that is on stays on. */
  forget: () => void;
}

/** The camera beside the 9 fields (part 08, section 5). Without a camera, the fields work as before. */
export function useKeyScan(
  label: string,
  onKey: (groups: string[]) => void,
): KeyScan {
  const text = useText();
  const [scan, setScan] = useState<Scan>();
  const [note, setNote] = useState<ScanNote | null>(null);
  const last = useRef<AbortController>(null);
  const isOn = scan !== undefined;

  // The page goes away.
  useEffect(
    () => () => {
      last.current?.abort();
    },
    [],
  );

  async function start(): Promise<void> {
    const off = new AbortController();
    const { signal } = off;
    last.current = off;
    const stop = (why: ScanEnd): void => {
      if (signal.aborted) return;
      off.abort();
      setScan(undefined);
      setNote(why);
    };
    setScan({ signal, stop });
    setNote("LOOKING");
    listenForStop(stop, signal);
    try {
      const Scanner = await loadScanner();
      // A lock or Escape came first, so nobody wants the camera any more.
      if (!signal.aborted) setScan({ signal, stop, Scanner });
    } catch {
      stop("NOT_LOADED");
    }
  }

  return {
    button: (
      <Button
        icon={isOn ? "stop" : "photo"}
        onPress={() => {
          if (scan === undefined) void start();
          else scan.stop("STOPPED");
        }}
      >
        {isOn ? text("recovery_key.scan_stop") : label}
      </Button>
    ),
    view: (
      <div className={styles["scan"]}>
        {scan?.Scanner !== undefined && (
          <scan.Scanner
            signal={scan.signal}
            onKey={onKey}
            onOther={() => {
              setNote("OTHER");
            }}
            onEnd={scan.stop}
          />
        )}
        <p role="status">{note === null ? "" : noteText(text, note)}</p>
      </div>
    ),
    end: () => {
      scan?.stop("STOPPED");
      setNote(null);
    },
    forget: () => {
      if (!isOn) setNote(null);
    },
  };
}
