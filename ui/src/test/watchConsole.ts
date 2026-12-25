import { vi } from "vitest";

/** Collects each line that the code writes to the console from now on, until the end of the test. */
export function watchConsole(): unknown[][] {
  const lines: unknown[][] = [];
  for (const name of ["log", "info", "warn", "error", "debug"] as const) {
    vi.spyOn(console, name).mockImplementation((...line: unknown[]) => {
      lines.push(line);
    });
  }
  return lines;
}
