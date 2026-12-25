/** Both load the app again, so nothing of the old page stays in memory. */
export function loadAgain(): void {
  window.location.reload();
}

export function openPath(path: `/${string}`): void {
  window.location.assign(path);
}

function isReadable(path: string): boolean {
  try {
    decodeURIComponent(path);
    return !path.startsWith("//");
  } catch {
    return false;
  }
}

/**
 * For the start, before the router reads the address. The router would write a path with a broken "%" to
 * the console. No page has the new path, so the user sees "Page not found".
 */
export function dropBrokenPath(): void {
  if (!isReadable(window.location.pathname)) {
    window.history.replaceState(null, "", "/not-found");
  }
}
