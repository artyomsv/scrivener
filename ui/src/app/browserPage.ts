/** Both load the app again, so nothing of the old page stays in memory. */
export function loadAgain(): void {
  window.location.reload();
}

export function openPath(path: `/${string}`): void {
  window.location.assign(path);
}
