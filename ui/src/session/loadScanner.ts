import type { ComponentType } from "react";
import { QrScanner, type QrScannerProps } from "./QrScanner";

/** Loads the camera part in its own file. Only a press of the person may call it. */
export function loadScanner(): Promise<ComponentType<QrScannerProps>> {
  return Promise.resolve(QrScanner);
}
