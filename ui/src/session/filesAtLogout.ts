// The queue of the files (pendingFiles.ts) comes with the page that needs it, so that the start stays small
// (part 08, section 20). A page that never loaded it has no file.

let drop: () => void = () => undefined;

/** The queue says here how its files go away. */
export function onLogout(dropFiles: () => void): void {
  drop = dropFiles;
}

/** The next user of this tab must not send or see the files that wait. */
export function dropFilesAtLogout(): void {
  drop();
}
