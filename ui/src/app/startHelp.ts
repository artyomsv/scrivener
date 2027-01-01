import "./startHelp.css";

// The text in index.html for a start that does not come to its end (part 08, section 14.7, X7). CSS shows
// it after some seconds, also without this file. The first picture of the app takes its place.

/** Waits for what the first picture needs. False: it did not come, and the page says so. */
export async function orStartHelp(needed: Promise<void>): Promise<boolean> {
  const help = document.querySelector(".start-help");
  const title = document.querySelector("title");
  function nameTab(): void {
    const parts = [...(help?.querySelectorAll("h1 span") ?? [])];
    if (title !== null) {
      title.textContent = parts.map((part) => part.textContent).join(" ");
    }
  }
  help?.addEventListener("animationstart", nameTab);
  try {
    await needed;
  } catch {
    // The browser has written its own line about the file.
    help?.setAttribute("data-failed", "");
    nameTab();
    return false;
  }
  help?.removeEventListener("animationstart", nameTab);
  // React writes its own one, and the first one in the page would win.
  title?.remove();
  return true;
}
