import type { ApiError } from "../../api/apiError";
import type { PublicLimits } from "../../api/generated";
import type { ChosenFile } from "../../session/pendingFiles";

// What the page can say about a file before the first request (part 08, page P05, and part 05, section 3.1).
// The service checks everything again.

/** A PDF can have other bytes before its mark. */
const HEAD_BYTES = 1024;
const JPEG = [0xff, 0xd8, 0xff];
const PNG = [0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a];
/** The photo of an iPhone: a box "ftyp" with one of these names. */
const HEIC = /^.{4}ftyp(?:hei[cxms]|hev[cxms]|mif1|msf1)/s;

/** Each byte is one character, so a search for text works. */
function textOf(head: Uint8Array): string {
  return String.fromCharCode(...head);
}

function startsWith(head: Uint8Array, mark: readonly number[]): boolean {
  return mark.every((byte, place) => head[place] === byte);
}

/** Undefined: the service takes no such file. */
function mediaTypeOf(head: Uint8Array): string | undefined {
  if (startsWith(head, JPEG)) return "image/jpeg";
  if (startsWith(head, PNG)) return "image/png";
  return textOf(head).includes("%PDF-") ? "application/pdf" : undefined;
}

/** "file_empty" and "file_heic" are only of this page, as "file_changed" is. */
function refused(file: File, code: string): ChosenFile {
  const problem: ApiError = { status: 0, code };
  return { file, problem };
}

async function checkFile(file: File, maxBytes: number): Promise<ChosenFile> {
  if (file.size === 0) return refused(file, "file_empty");
  if (file.size > maxBytes) return refused(file, "file_too_large");
  let head: Uint8Array;
  try {
    head = new Uint8Array(await file.slice(0, HEAD_BYTES).arrayBuffer());
  } catch {
    return refused(file, "file_changed");
  }
  const mediaType = mediaTypeOf(head);
  if (mediaType !== undefined) return { file, mediaType };
  return refused(
    file,
    HEIC.test(textOf(head)) ? "file_heic" : "file_type_refused",
  );
}

/**
 * Each file with its type or with one reason, in the order of the choice. Null: these are too many files for
 * one import, and none of them is taken.
 */
export async function checkFiles(
  files: readonly File[],
  { fileBytes, filesPerUpload }: PublicLimits,
): Promise<ChosenFile[] | null> {
  if (files.length > filesPerUpload) return null;
  return Promise.all(files.map((file) => checkFile(file, fileBytes)));
}
