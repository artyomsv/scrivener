import { act, screen } from "@testing-library/react";
import { lazy, Suspense, type ReactElement } from "react";
import { expect, it, vi } from "vitest";
import type { Language } from "../i18n/language";
import { switchLanguage } from "../i18n/switchLanguage";
import { renderWithText } from "../test/renderWithText";
import {
  packRegistry,
  packs,
  usePackText,
  type PackRegistry,
  type UiPack,
} from "./registry";

const PACK = "TEST-pack";
const KEY = `${PACK}.type.test`;

function testPack(): UiPack {
  return {
    id: PACK,
    messages: {
      de: vi.fn(() => Promise.resolve({ [KEY]: "TEST-Papier" })),
      en: vi.fn(() => Promise.resolve({ [KEY]: "TEST paper {0}" })),
    },
    returnPage: lazy(() =>
      Promise.resolve({
        default: ({ filingId }: { filingId: string }) => <p>{filingId}</p>,
      }),
    ),
  };
}

interface NameProps {
  registry: PackRegistry;
  packId?: string;
  name?: string;
}

function Name({
  registry,
  packId = PACK,
  name = KEY,
}: NameProps): ReactElement {
  const packText = usePackText(packId, registry);
  return <p data-testid="name">{packText(name)}</p>;
}

async function show(props: NameProps, language: Language): Promise<void> {
  const element = (
    <Suspense fallback={null}>
      <Name {...props} />
    </Suspense>
  );
  await act(() => renderWithText(element, language));
}

async function shownName(): Promise<string | null> {
  return (await screen.findByTestId("name")).textContent;
}

it("loads the texts of a pack only when they are needed, and once", async () => {
  const pack = testPack();
  const registry = packRegistry([pack]);
  expect(pack.messages.de).not.toHaveBeenCalled();

  await show({ registry }, "de");
  expect(await shownName()).toBe("TEST-Papier");
  expect(pack.messages.en).not.toHaveBeenCalled();

  await act(() => switchLanguage("en"));
  // A pack text has no variables, so the brackets stay.
  expect(await shownName()).toBe("TEST paper {0}");

  await act(() => switchLanguage("de"));
  expect(await shownName()).toBe("TEST-Papier");
  expect(pack.messages.de).toHaveBeenCalledTimes(1);
  expect(pack.messages.en).toHaveBeenCalledTimes(1);
});

it.each<[string, Omit<NameProps, "registry">]>([
  ["a key", { name: `${PACK}.type.none` }],
  ["a key with the name of an object function", { name: "constructor" }],
  ["a pack", { packId: "TEST-none" }],
])("shows the general text for %s that is not known", async (_title, props) => {
  await show({ registry: packRegistry([testPack()]), ...props }, "de");
  expect(await shownName()).toBe("Name nicht bekannt");
});

it.each<[Language, string, string]>([
  ["de", "Lohnausweis (Formular 11)", "Nettolohn"],
  ["en", "Salary certificate (form 11)", "Net salary"],
])("knows the names of the tax pack in %s", async (language, type, field) => {
  const id = "ch-zh-tax";
  await show(
    { registry: packs, packId: id, name: `${id}.type.salary_certificate` },
    language,
  );
  expect(await shownName()).toBe(type);

  const texts = await packs.messages(id, language);
  expect(texts[`${id}.field.net_salary`]).toBe(field);
});

it("gives the return page of a pack, or none", async () => {
  const ReturnPage = packRegistry([testPack()]).returnPage(PACK);
  if (ReturnPage === undefined) throw new Error("TEST: no return page");
  const page = (
    <Suspense fallback={null}>
      <ReturnPage filingId="TEST-filing" />
    </Suspense>
  );
  await act(() => renderWithText(page, "en"));
  expect(await screen.findByText("TEST-filing")).toBeDefined();
  expect(packRegistry([]).returnPage(PACK)).toBeUndefined();
});
