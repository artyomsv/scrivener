import { addressOf, type ApiPath, type CallOptions } from "./apiFetch";

/**
 * Gives a download to the browser, which writes it to the disk by itself (part 08, section 3.6). The page
 * never hears of its end or of its fault, so the caller first asks if the file can come.
 *
 * The attribute "download" has no name: the file gets the one of the answer. So an answer with an error
 * never looks like the file that the person wanted, and it never takes the place of this page.
 */
export function startDownload(
  path: ApiPath,
  ids: NonNullable<CallOptions["ids"]>,
): void {
  const link = document.createElement("a");
  link.href = addressOf(path, { ids });
  link.download = "";
  link.click();
}
