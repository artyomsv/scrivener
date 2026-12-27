import { act, fireEvent, screen, within } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import type { PublicLimits } from "../../api/generated";
import { connectSession } from "../../api/sessionPort";
import { LiveRegions } from "../../design/primitives/LiveRegions";
import type { Language } from "../../i18n/language";
import { endPageLock } from "../../session/lockedPage";
import { openPeriod } from "../../session/openPeriod";
import { dropPendingFiles, sendFiles } from "../../session/pendingFiles";
import { contentCalls, fakeUploads } from "../../test/fakeUploads";
import { renderWithText } from "../../test/renderWithText";
import { UploadPanel } from "./UploadPanel";

const LIMITS: PublicLimits = {
  fileBytes: 50_000_000,
  filePages: 200,
  filesPerUpload: 5,
  idleSeconds: 1,
  parallelUploads: 3,
  totalSeconds: 1,
  warningSeconds: 1,
};
const onClose = vi.fn();
/** Each code that the announcement can get. Undefined: the service takes it. */
let refusal: string | undefined;

beforeEach(() => {
  fakeUploads();
  connectSession({ openPeriod });
  endPageLock();
  onClose.mockReset();
  refusal = undefined;
  vi.stubGlobal("fetch", (address: string) => {
    if (address === "/api/me") {
      return Promise.resolve(Response.json({ loginMark: "TEST-mark" }));
    }
    const headers = { "Content-Type": "application/problem+json" };
    return Promise.resolve(
      refusal === undefined
        ? Response.json({ id: "TEST-upload" })
        : Response.json({ code: refusal }, { status: 422, headers }),
    );
  });
});

afterEach(() => {
  dropPendingFiles();
});

async function open(
  language: Language = "en",
  limits: PublicLimits = LIMITS,
): Promise<void> {
  await renderWithText(
    <LiveRegions>
      <UploadPanel
        isOpen
        onClose={onClose}
        limits={limits}
        loginMark="TEST-mark"
      />
    </LiveRegions>,
    language,
  );
}

function pdf(name: string, size = 5): File {
  const file = new File(["%PDF-"], name);
  Object.defineProperty(file, "size", { value: size });
  return file;
}

async function choose(...files: File[]): Promise<void> {
  const input = document.querySelector("input[type=file][multiple]");
  if (input === null) throw new Error("There is no field for files");
  await act(async () => {
    fireEvent.change(input, { target: { files } });
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
}

function rows(): (string | null)[] {
  return within(screen.getByRole("list"))
    .queryAllByRole("listitem")
    .map((row) => row.textContent);
}

it("FR-20: shows the limits of the service before the first file", async () => {
  await open();
  screen.getByText(
    "PDF, JPEG, PNG. Max 50 MB and 200 pages per file, 5 files at once.",
  );
  expect(rows()).toEqual([]);
});

it.each([
  [
    "en",
    "PDF, JPEG, PNG. Max 50 MB and 1 page per file, 1 file at once.",
    "Waits. 1 file is sent at the same time",
    "Max 1 file at once. No file was taken.",
  ],
  [
    "de",
    "PDF, JPEG, PNG. Höchstens 50 MB und 1 Seite pro Datei, 1 Datei auf einmal.",
    "Wartet. 1 Datei wird gleichzeitig gesendet",
    "Höchstens 1 Datei auf einmal. Keine Datei wurde übernommen.",
  ],
] as const)(
  "has the right words for a limit of 1: %s",
  async (language, limits, waits, tooMany) => {
    const one = { filePages: 1, filesPerUpload: 1, parallelUploads: 1 };
    await open(language, { ...LIMITS, ...one });
    screen.getByText(limits);
    // The page itself always sends 3 at the same time, so the fourth one waits.
    for (const number of [1, 2, 3, 4]) {
      await choose(pdf(`TEST-${String(number)}.pdf`));
    }
    await screen.findByText(waits);
    await choose(pdf("TEST-5.pdf"), pdf("TEST-6.pdf"));
    await screen.findByText(tooMany);
  },
);

it("sends good files, and each bad one stays with one reason", async () => {
  await open();
  await choose(
    pdf("TEST-1.pdf"),
    pdf("TEST-2.pdf", 50_000_001),
    new File(["TEST"], "TEST-3.txt"),
    pdf("TEST-4.pdf"),
    new File([], "TEST-5.pdf"),
  );
  await vi.waitFor(() => {
    expect(contentCalls()).toHaveLength(2);
  });
  for (const reason of [
    "Not sent. This file is larger than 50 MB.",
    "Not sent. Only PDF, JPEG and PNG are possible.",
    "Not sent. This file is empty.",
  ]) {
    screen.getByText(reason);
  }
  screen.getByText("0 of 2 sent. 3 not sent.");
  act(() => {
    contentCalls()[0]?.move(3);
  });
  screen.getByText("Sending, 60%");
  act(() => {
    for (const call of contentCalls()) call.answer(200, { id: "TEST-upload" });
  });
  await screen.findByText("2 of 2 sent. 3 not sent.");
  expect(screen.getAllByText("Stored. Not read yet")).toHaveLength(2);
});

it.each([
  ["en", false, "Not sent. This is a HEIC photo. Send a PDF or a JPEG."],
  [
    "en",
    true,
    'Not sent. This is a HEIC photo. Take the photo with "Take a photo" on this page, or send a PDF or a JPEG.',
  ],
  [
    "de",
    false,
    "Nicht gesendet. Das ist ein HEIC-Foto. Senden Sie ein PDF oder JPEG.",
  ],
  [
    "de",
    true,
    "Nicht gesendet. Das ist ein HEIC-Foto. Nehmen Sie es mit «Foto aufnehmen» auf dieser Seite auf, oder senden Sie ein PDF oder JPEG.",
  ],
] as const)(
  "T-UPL-01: a HEIC photo names only a button that is there: %s, touch %s",
  async (language, isTouch, sentence) => {
    vi.stubGlobal("matchMedia", () => ({ matches: isTouch }));
    await open(language);
    await choose(new File(["\0\0\0\x18ftypheic"], "TEST.heic"));
    await screen.findByText(sentence);
  },
);

it("takes no file of too many, and says the limit at the top", async () => {
  await open();
  await choose(...Array.from({ length: 6 }, () => pdf("TEST.pdf")));
  await screen.findByText("Max 5 files at once. No file was taken.");
  expect(rows()).toEqual([]);
  // The next good choice takes the text away.
  await choose(pdf("TEST.pdf"));
  await vi.waitFor(() => {
    expect(rows()).toHaveLength(1);
  });
  expect(
    screen.queryByText("Max 5 files at once. No file was taken."),
  ).toBeNull();
});

it("a full vault stands at the top and beside its file", async () => {
  refusal = "vault_full";
  await open();
  await choose(pdf("TEST.pdf"));
  const sentence =
    "Your vault is full. Delete documents, or export and delete old years.";
  await screen.findByText(`Not sent. ${sentence}`);
  screen.getByText(sentence, { selector: "strong" });
});

it("removes a file and keeps the focus in the list", async () => {
  await open();
  await choose(pdf("TEST-1.pdf"), new File([], "TEST-2.pdf"));
  fireEvent.click(
    await screen.findByRole("button", { name: "Remove TEST-2.pdf" }),
  );
  expect(document.activeElement).toBe(screen.getByRole("list"));
  fireEvent.click(
    await screen.findByRole("button", { name: "Cancel TEST-1.pdf" }),
  );
  expect(rows()).toEqual([]);
});

it("NFR-11: says that files were removed after another login, without a name", async () => {
  sendFiles(
    [{ file: pdf("CANARY-name.pdf"), mediaType: "application/pdf" }],
    "TEST-other",
  );
  await open();
  await screen.findByText("Files were removed because the login changed.");
  expect(document.body.textContent).not.toContain("CANARY-name");
  await choose(pdf("TEST.pdf"));
  await vi.waitFor(() => {
    expect(
      screen.queryByText("Files were removed because the login changed."),
    ).toBeNull();
  });
});

it("closes with Done", async () => {
  await open();
  fireEvent.click(screen.getByRole("button", { name: "Done" }));
  expect(onClose).toHaveBeenCalledOnce();
});
