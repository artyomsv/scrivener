import { type ComponentType, lazy, type LazyExoticComponent } from "react";
import { loadTexts, type TextGroup } from "../../i18n/switchLanguage";

export const MISSING_FILE = "MissingFileError";

/** A file of the app is not there any more, for example after an update. */
export class MissingFileError extends Error {
  override readonly name = MISSING_FILE;
}

export type LazyPage<Props> = LazyExoticComponent<ComponentType<Props>> & {
  /** Asks for the files before the page shows. A fault comes when it shows. */
  loadEarly: () => void;
};

/**
 * React.lazy for a page and the texts that only this page needs. If one of the files is missing, the
 * boundary shows screen X5. A second try would get the same error, because the browser keeps the result
 * of an import.
 */
export function lazyPage<Props>(
  load: () => Promise<{ default: ComponentType<Props> }>,
  texts: readonly TextGroup[] = [],
): LazyPage<Props> {
  async function read(): Promise<{ default: ComponentType<Props> }> {
    try {
      const [page] = await Promise.all([load(), loadTexts(texts)]);
      return page;
    } catch {
      throw new MissingFileError("A file of the app is missing");
    }
  }
  let files: ReturnType<typeof read> | undefined;
  const readOnce = () => (files ??= read());
  return Object.assign(lazy(readOnce), {
    loadEarly: () => {
      readOnce().catch(() => undefined);
    },
  });
}
