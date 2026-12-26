// Who keeps data of the open vault outside of the query cache says here how it goes away.

const clearers = new Set<() => void>();

/** Runs at each lock. Returns the end of the registration. */
export function clearAtLock(clear: () => void): () => void {
  clearers.add(clear);
  return () => {
    clearers.delete(clear);
  };
}

export function clearOpenedData(): void {
  for (const clear of clearers) clear();
}
