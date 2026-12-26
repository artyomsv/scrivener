import { type ComponentType, type ReactNode, useState } from "react";
import { Button } from "../design/primitives/Button";
import { type TextFunction, useText } from "../i18n/useText";
import type { CameraEnd } from "./camera";
import type { QrScannerProps } from "./QrScanner";
import styles from "./useKeyScan.module.css";

type ScanNote = CameraEnd | "LOOKING" | "OTHER";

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
  }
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
  const [isOn, setOn] = useState(false);
  const [note, setNote] = useState<ScanNote | null>(null);
  const [loaded, setLoaded] = useState<{
    Scanner: ComponentType<QrScannerProps>;
  }>();

  function finish(why: CameraEnd): void {
    setOn(false);
    setNote(why);
  }

  async function start(): Promise<void> {
    setOn(true);
    setNote("LOOKING");
    try {
      const { QrScanner } = await import("./QrScanner");
      setLoaded({ Scanner: QrScanner });
    } catch {
      finish("FAILED");
    }
  }

  return {
    button: (
      <Button
        icon={isOn ? "stop" : "photo"}
        onPress={() => {
          if (isOn) finish("STOPPED");
          else void start();
        }}
      >
        {isOn ? text("recovery_key.scan_stop") : label}
      </Button>
    ),
    view: (
      <div className={styles["scan"]}>
        {isOn && loaded !== undefined && (
          <loaded.Scanner
            onKey={onKey}
            onOther={() => {
              setNote("OTHER");
            }}
            onEnd={finish}
          />
        )}
        <p role="status">{note === null ? "" : noteText(text, note)}</p>
      </div>
    ),
    end: () => {
      setOn(false);
      setNote(null);
    },
    forget: () => {
      if (!isOn) setNote(null);
    },
  };
}
