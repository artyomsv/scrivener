// What a page keeps in the memory of its own module after a lock: the files that wait (pendingFiles.ts) and
// the plan of an export (preparedExport.ts). Each of them comes with the page that needs it, so that the
// start stays small (part 08, section 20). A module that nobody loaded has nothing to drop.

const drops = new Set<() => void>();

/** The module says here how its data goes away. */
export function onLogout(drop: () => void): void {
  drops.add(drop);
}

/** The next user of this tab must not send or see what the person before left here. */
export function dropFilesAtLogout(): void {
  for (const drop of drops) drop();
}
