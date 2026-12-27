// Tests look with it if the code keeps something in the storage of the browser.

const STORAGES = { local: localStorage, session: sessionStorage };

/** Each name and value, of both storages. */
export function storedTexts(): string[] {
  return Object.values(STORAGES).flatMap((storage) =>
    Array.from({ length: storage.length }, (_none, index) => {
      const key = storage.key(index) ?? "";
      return `${key}=${storage.getItem(key) ?? ""}`;
    }),
  );
}

/** A planted text shows that the search finds one. */
export function store(
  where: keyof typeof STORAGES,
  key: string,
  value: string,
): void {
  STORAGES[where].setItem(key, value);
}

export function clearStorages(): void {
  for (const storage of Object.values(STORAGES)) storage.clear();
}
