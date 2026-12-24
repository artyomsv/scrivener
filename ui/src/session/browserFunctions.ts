export type BrowserFunction = "encryption" | "tabMessages";

/** The functions that the app needs and that this browser does not have (screen X6). */
export function missingFunctions(): BrowserFunction[] {
  const missing: BrowserFunction[] = [];
  // A page without TLS has no "subtle" either.
  if (typeof crypto === "undefined" || !("subtle" in crypto)) {
    missing.push("encryption");
  }
  if (typeof BroadcastChannel === "undefined") missing.push("tabMessages");
  return missing;
}
