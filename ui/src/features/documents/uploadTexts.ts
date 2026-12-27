import type { PublicLimits } from "../../api/generated";
import { errorText } from "../../i18n/codeText";
import type { TextFunction } from "../../i18n/useText";
import type { PendingFile } from "../../session/pendingFiles";

/** Whole MB, as the limits of the service are. */
export function megabytesOf({ fileBytes }: PublicLimits): number {
  return Math.floor(fileBytes / 1_000_000);
}

/** The same question as in UploadPanel.module.css: only then the panel has the button "Take a photo". */
function hasPhotoButton(): boolean {
  return window.matchMedia("(pointer: coarse)").matches;
}

/** One reason. The codes "file_..." without a text of the service are only of this page. */
function reasonOf(
  text: TextFunction,
  limits: PublicLimits,
  { problem }: PendingFile,
): string {
  switch (problem?.code) {
    case "file_too_large":
      return text("upload.too_large", { megabytes: megabytesOf(limits) });
    case "file_empty":
      return text("upload.file_empty");
    case "file_heic":
      return text(
        hasPhotoButton() ? "upload.file_heic_camera" : "upload.file_heic",
      );
    case "file_changed":
      return text("upload.file_changed");
    default:
      return errorText(text, problem ?? { code: "internal_error" }).sentence;
  }
}

/** Never 100 before the service has said that the file is stored. */
export function percentOf({ file, sentBytes }: PendingFile): number {
  const percent = Math.floor((100 * sentBytes) / Math.max(1, file.size));
  return Math.min(99, percent);
}

/** The state of one file in words. */
export function stateText(
  text: TextFunction,
  limits: PublicLimits,
  each: PendingFile,
): string {
  switch (each.state) {
    case "WAITING":
      return text("upload.waits", { files: limits.parallelUploads });
    case "SENDING":
      return text("upload.sending", { percent: percentOf(each) });
    case "LOST":
      return text("upload.lost");
    case "SENT":
      return text("upload.stored");
    case "REFUSED":
      return text("upload.refused", { reason: reasonOf(text, limits, each) });
  }
}
