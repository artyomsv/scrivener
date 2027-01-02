import { act, fireEvent, screen, within } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import type { PublicLimits } from "../../api/generated";
import { connectSession } from "../../api/sessionPort";
import { LiveRegions } from "../../design/primitives/LiveRegions";
import type { Language } from "../../i18n/language";
import { endPageLock } from "../../session/lockedPage";
import { endOpenPeriod, openPeriod } from "../../session/openPeriod";
import {
  dropPendingFiles,
  pendingFiles,
  sendFiles,
} from "../../session/pendingFiles";
import { contentCalls, fakeUploads } from "../../test/fakeUploads";
import { renderWithText } from "../../test/renderWithText";
import { UploadPanel, type UploadPanelProps } from "./UploadPanel";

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
  onDelete?: UploadPanelProps["onDelete"],
): Promise<void> {
  await renderWithText(
    <LiveRegions>
      <UploadPanel
        isOpen
        onClose={onClose}
        limits={limits}
        loginMark="TEST-mark"
        onDelete={onDelete}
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

/** What the browser gives for a dropped folder. */
const FOLDER = {
  kind: "file",
  webkitGetAsEntry: () => ({
    isFile: false,
    isDirectory: true,
    name: "TEST-folder",
  }),
};

function dropped(file: File): object {
  return { kind: "file", getAsFile: () => file };
}

async function drop(...items: object[]): Promise<void> {
  const area = screen.getByRole("heading", { level: 3 }).parentElement;
  if (area === null) throw new Error("There is no drop area");
  await act(async () => {
    fireEvent.drop(area, { dataTransfer: { types: [], items } });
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

it.each([
  [
    "en",
    "Not sent. This file does not fit into your vault any more.",
    "A file does not fit into your vault any more.",
  ],
  [
    "de",
    "Nicht gesendet. Diese Datei passt nicht mehr in Ihren Tresor.",
    "Eine Datei passt nicht mehr in Ihren Tresor.",
  ],
] as const)(
  "a file without room stands at the top and in its row, and nothing calls the vault full: %s",
  async (language, row, top) => {
    refusal = "vault_full";
    await open(language);
    await choose(pdf("TEST.pdf"));
    await screen.findByText(row);
    screen.getByText(top, { selector: "strong" });
    // A smaller file can still fit.
    expect(document.body.textContent).not.toMatch(/is full|ist voll/i);
    // The app cannot delete a year yet, so nothing says "delete, or export" (part 08, P05).
    expect(document.body.textContent).not.toMatch(/delet|export|lösch/i);
  },
);

it("too many open uploads at the service: the row does not name the limit of one choice", async () => {
  refusal = "too_many_files";
  await open();
  await choose(pdf("TEST.pdf"));
  await screen.findByText(
    "Not sent. Too many of your files are still on their way. Choose this file again later.",
  );
  expect(document.body.textContent).not.toMatch(/Max \d+ files at once\./);
});

it("NFR-11: a lock during the read of the first bytes takes no file", async () => {
  await open();
  const read = Promise.withResolvers<ArrayBufferLike>();
  const file = pdf("CANARY-name.pdf");
  Object.defineProperty(file, "slice", {
    value: () => ({ arrayBuffer: () => read.promise }),
  });
  await choose(file);
  // A lock. Another person can unlock in another tab before the device has read the file.
  endOpenPeriod();
  await act(async () => {
    read.resolve(new TextEncoder().encode("%PDF-").buffer);
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(pendingFiles()).toEqual([]);
  expect(document.body.textContent).not.toContain("CANARY-name");
});

it("NFR-11: a lock while the browser still gives the dropped files takes no file", async () => {
  await open();
  const late = pdf("CANARY-late.pdf");
  // The browser gives a dropped file some time after the drop. Until then a lock comes, and another
  // person can unlock in another tab.
  Object.defineProperty(late, "then", {
    value: (give: (file: File) => void) => {
      endOpenPeriod();
      give(pdf("CANARY-name.pdf"));
    },
  });
  await drop(dropped(late));
  expect(pendingFiles()).toEqual([]);
  expect(document.body.textContent).not.toContain("CANARY");
});

it("a dropped file is taken", async () => {
  await open();
  await drop(dropped(pdf("TEST-1.pdf")));
  await vi.waitFor(() => {
    expect(rows()).toHaveLength(1);
  });
  expect(rows()[0]).toContain("TEST-1.pdf");
});

it.each([
  ["en", "Nothing was taken. Only files can be put here, no folders."],
  [
    "de",
    "Nichts wurde übernommen. Hier sind nur Dateien möglich, keine Ordner.",
  ],
] as const)(
  "a drop of only a folder says that nothing was taken: %s",
  async (language, sentence) => {
    await open(language);
    await drop(FOLDER);
    await screen.findByText(sentence);
    expect(rows()).toEqual([]);
    // A folder beside a file is left out without a word, and the next good choice takes the text away.
    await drop(FOLDER, dropped(pdf("TEST-1.pdf")));
    await vi.waitFor(() => {
      expect(rows()).toHaveLength(1);
    });
    expect(screen.queryByText(sentence)).toBeNull();
  },
);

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

it("keeps the focus on the button of a file that is stored just now", async () => {
  const onDelete = vi.fn();
  await open("en", LIMITS, onDelete);
  await choose(pdf("TEST-1.pdf"));
  const cancel = await screen.findByRole("button", {
    name: "Cancel TEST-1.pdf",
  });
  await vi.waitFor(() => {
    expect(contentCalls()).toHaveLength(1);
  });
  act(() => {
    cancel.focus();
  });
  act(() => {
    contentCalls()[0]?.answer(200, { id: "TEST-upload" });
  });
  const button = await screen.findByRole("button", {
    name: "Delete TEST-1.pdf",
  });
  expect(document.activeElement).toBe(button);
  // Not only the same place: the focus never left it.
  expect(button).toBe(cancel);
  fireEvent.click(button);
  expect(onDelete).toHaveBeenCalledOnce();
  expect(rows()).toHaveLength(1);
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
