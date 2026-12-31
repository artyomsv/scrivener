import { type ComponentType, lazy, type LazyExoticComponent } from "react";
import { loadTexts, type TextGroup } from "../../i18n/switchLanguage";

export const MISSING_FILE = "MissingFileError";

/** A file of the app is not there any more, for example after an update. */
export class MissingFileError extends Error {
  override readonly name = MISSING_FILE;
}

/**
 * React.lazy for a page and the texts that only this page needs. If one of the files is missing, the
 * boundary shows screen X5. A second try would get the same error, because the browser keeps the result
 * of an import.
 */
export function lazyPage<Props>(
  load: () => Promise<{ default: ComponentType<Props> }>,
  texts: readonly TextGroup[] = [],
): LazyExoticComponent<ComponentType<Props>> {
  return lazy(async () => {
    try {
      const [page] = await Promise.all([load(), loadTexts(texts)]);
      return page;
    } catch {
      throw new MissingFileError("A file of the app is missing");
    }
  });
}
