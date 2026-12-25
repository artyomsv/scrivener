// The only way from the core to a pack (README, section 16). The core asks with the ID of a pack that
// came from the server, and never names a pack itself.

import { use, type ComponentType, type LazyExoticComponent } from "react";
import type { Language } from "../i18n/language";
import { useLanguage } from "../i18n/useLanguage";
import { useText } from "../i18n/useText";

export type PackMessages = Readonly<Record<string, string>>;

export interface UiPack {
  id: string;
  /** Each function loads a chunk of its own. */
  messages: Record<Language, () => Promise<PackMessages>>;
  returnPage?: LazyExoticComponent<ComponentType<{ filingId: string }>>;
}

export interface PackRegistry {
  /** Undefined: the core draws the guide itself. */
  returnPage(packId: string): UiPack["returnPage"];
  /** The same promise for the same pack and language. A pack that is not there has no texts. */
  messages(packId: string, language: Language): Promise<PackMessages>;
}

export function packRegistry(packs: readonly UiPack[]): PackRegistry {
  const loads = new Map<string, Promise<PackMessages>>();
  const find = (packId: string): UiPack | undefined =>
    packs.find((pack) => pack.id === packId);
  return {
    returnPage: (packId) => find(packId)?.returnPage,
    messages(packId, language) {
      const name = `${language} ${packId}`;
      let load = loads.get(name);
      if (load === undefined) {
        load = find(packId)?.messages[language]() ?? Promise.resolve({});
        // A failed load stays: the chunk is gone, and only a new page helps (part 08, section 2.4).
        loads.set(name, load);
      }
      return load;
    },
  };
}

/** The packs of this app. */
export const packs = packRegistry([
  {
    id: "ch-zh-tax",
    messages: {
      de: async () => (await import("./ch-zh-tax/de")).de,
      en: async () => (await import("./ch-zh-tax/en")).en,
    },
  },
]);

/**
 * Gives the text of a key of a pack. The component waits in the next Suspense until the texts are
 * there. A key without a text gives a general text, because the server can be newer than the page.
 */
export function usePackText(
  packId: string,
  registry: PackRegistry = packs,
): (key: string) => string {
  const text = useText();
  const messages = use(registry.messages(packId, useLanguage()));
  return (key) =>
    (Object.hasOwn(messages, key) ? messages[key] : undefined) ??
    text("value.unknown_name");
}
