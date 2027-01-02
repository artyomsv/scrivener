import type { QueryClient } from "@tanstack/react-query";

// The browser loads another page in the place of this one: the page of the logout, or the welcome page after the
// logout of another tab. Until it is there, this page still gets answers and can even go to the welcome page by
// itself. But the notes of returnPath.ts are for the next page then, so this one keeps and deletes none. And it
// asks the service nothing again: the login is over, so the answer would be a fault.

/** Longer than the service waits for the end of the vault sessions (L04), with the way over the login service. */
export const LONGEST_LOGOUT = 20_000;

/** For each page that is being left: what it does if it stays. */
const left = new WeakMap<QueryClient, Set<() => void>>();

export function isLeaving(client: QueryClient): boolean {
  return left.has(client);
}

/**
 * No event says that a page load has failed or was stopped. Only this page is still there after some time, and
 * then it stays.
 */
export function startLeaving(client: QueryClient): void {
  const steps = left.get(client) ?? new Set();
  left.set(client, steps);
  setTimeout(() => {
    left.delete(client);
    for (const step of steps) step();
    steps.clear();
  }, LONGEST_LOGOUT);
}

/** At once, or later if the load of the other page fails. Returns the end of the wait. */
export function whenStaying(client: QueryClient, step: () => void): () => void {
  const steps = left.get(client);
  if (steps === undefined) {
    step();
    return () => undefined;
  }
  steps.add(step);
  return () => {
    steps.delete(step);
  };
}
