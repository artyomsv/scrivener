import { screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { LANGUAGES } from "../../i18n/language";
import { renderWithText } from "../../test/renderWithText";
import { DateText } from "./DateText";
import { MoneyText } from "./MoneyText";
import { YearText } from "./YearText";

const NO_VALUE = { en: "no value", de: "kein Wert" };

describe.each(LANGUAGES)("T-UIX-05 values in %s", (language) => {
  it("have the Swiss form", async () => {
    const { container } = await renderWithText(
      <>
        <MoneyText money={{ amount: "1234.5", currency: "CHF" }} />
        <DateText date="2026-12-31" />
        <YearText year={2026} />
      </>,
      language,
    );
    const texts = [...container.children].map((child) => child.textContent);
    expect(texts).toEqual(["CHF 1'234.50", "31.12.2026", "2026"]);
    expect(container.querySelector("time")?.dateTime).toBe("2026-12-31");
  });

  it("show a missing value as a dash and read it as no value", async () => {
    await renderWithText(
      <>
        <MoneyText money={undefined} />
        <DateText date={undefined} />
        <YearText year={undefined} />
      </>,
      language,
    );
    const dashes = screen.getAllByRole("img", { name: NO_VALUE[language] });
    expect(dashes.map((dash) => dash.textContent)).toEqual(["—", "—", "—"]);
  });

  it("show 0 as 0, not as a missing value", async () => {
    const { container } = await renderWithText(
      <MoneyText money={{ amount: "0", currency: "CHF" }} />,
      language,
    );
    expect(container.textContent).toBe("CHF 0.00");
  });
});
