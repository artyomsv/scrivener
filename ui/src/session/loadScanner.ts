import type { ComponentType } from "react";
import type { QrScannerProps } from "./QrScanner";

/** Loads the camera part in its own file. Only a press of the person may call it. */
export async function loadScanner(): Promise<ComponentType<QrScannerProps>> {
  const { QrScanner } = await import("./QrScanner");
  return QrScanner;
}
