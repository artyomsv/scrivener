import { screen } from "@testing-library/react";
import { createRef } from "react";
import { expect, it } from "vitest";
import { LiveRegions } from "../design/primitives/LiveRegions";
import { renderWithText } from "../test/renderWithText";
import { RecoveryKeySheet } from "./RecoveryKeySheet";

it.each([
  ["en", "Read this picture only with this app.", "Recovery key"],
  [
    "de",
    "Lesen Sie dieses Bild nur mit dieser App.",
    "Wiederherstellungsschlüssel",
  ],
] as const)(
  "says who reads the QR code, on the paper and on a phone: %s",
  async (language, sentence, name) => {
    await renderWithText(
      <LiveRegions>
        <RecoveryKeySheet
          ref={createRef()}
          appName="TEST app"
          keyNumber={1}
          madeAt="1970-01-01T12:00:00Z"
        />
      </LiveRegions>,
      language,
    );
    const [paper, phone, ...more] = screen.getAllByText(sentence);
    expect(more).toEqual([]);
    const sheet = screen.getByRole("region", { name });
    expect(sheet.contains(paper ?? null)).toBe(true);
    expect(phone?.closest("details")).not.toBeNull();
  },
);
