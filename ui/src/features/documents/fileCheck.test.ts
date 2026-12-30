import { describe, expect, it } from "vitest";
import type { PublicLimits } from "../../api/generated";
import { checkFiles } from "./fileCheck";

const LIMITS: PublicLimits = {
  fileBytes: 2000,
  filePages: 1,
  filesPerUpload: 3,
  idleSeconds: 1,
  parallelUploads: 1,
  totalSeconds: 1,
  warningSeconds: 1,
};

/** Each character is one byte. */
function fileOf(content: string, name = "TEST-file"): File {
  return new File(
    [Uint8Array.from(content, (letter) => letter.charCodeAt(0))],
    name,
  );
}

async function resultOf(file: File): Promise<string | undefined> {
  const [chosen] = (await checkFiles([file], LIMITS)) ?? [];
  if (chosen === undefined) throw new Error("The file is not in the list");
  return "problem" in chosen ? chosen.problem.code : chosen.mediaType;
}

const PNG = "\x89PNG\r\n\x1a\n";

describe("T-UPL-01 the check before the first request", () => {
  it.each([
    ["a PDF", "%PDF-1.7", "application/pdf"],
    [
      "a PDF with other bytes before",
      `${"x".repeat(1019)}%PDF-`,
      "application/pdf",
    ],
    [
      "a mark that ends after 1024 bytes",
      `${"x".repeat(1020)}%PDF-`,
      "file_type_refused",
    ],
    ["a JPEG", "\xff\xd8\xff\xe0", "image/jpeg"],
    ["a PNG", PNG, "image/png"],
    ["half a PNG mark", PNG.slice(0, 7), "file_type_refused"],
    ["a mark that is not at the start", `x${PNG}`, "file_type_refused"],
    ["a HEIC photo", "\0\0\0\x18ftypheic", "file_heic"],
    ["a HEIC photo with a general name", "\0\0\0\x0aftypmif1", "file_heic"],
    ["a film", "\0\0\0\x18ftypisom", "file_type_refused"],
    ["an empty file", "", "file_empty"],
    ["the largest file", "%PDF-".padEnd(2000), "application/pdf"],
    ["one byte more", "%PDF-".padEnd(2001), "file_too_large"],
  ])("%s", async (_title, content, expected) => {
    await expect(resultOf(fileOf(content))).resolves.toBe(expected);
  });

  it("does not believe the name or the type that the device gives", async () => {
    const file = new File(["TEST"], "TEST.pdf", { type: "application/pdf" });
    await expect(resultOf(file)).resolves.toBe("file_type_refused");
  });

  it("a file that the device cannot read any more", async () => {
    const file = fileOf("%PDF-");
    file.slice = () => {
      throw new DOMException("CANARY-name", "NotFoundError");
    };
    await expect(resultOf(file)).resolves.toBe("file_changed");
  });

  it("keeps the order, and a bad file stops no other one", async () => {
    const files = [fileOf("TEST"), fileOf("%PDF-"), fileOf("")];
    const chosen = await checkFiles(files, LIMITS);
    expect(chosen?.map(({ file }) => file)).toEqual(files);
    expect(chosen?.map((each) => "problem" in each)).toEqual([
      true,
      false,
      true,
    ]);
  });

  it("takes none of too many files", async () => {
    const files = Array.from({ length: 4 }, () => fileOf("%PDF-"));
    await expect(checkFiles(files.slice(1), LIMITS)).resolves.toHaveLength(3);
    await expect(checkFiles(files, LIMITS)).resolves.toBeNull();
  });
});
