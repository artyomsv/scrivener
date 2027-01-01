// The keys are written by hand, so nothing is collected from the code.
export default {
  sourceLocale: "en",
  locales: ["en", "de"],
  catalogs: [
    "{locale}",
    "{locale}/unlockTexts",
    "{locale}/setupTexts",
    "{locale}/settingsTexts",
    "{locale}/documentsTexts",
  ].map((file) => ({
    path: `<rootDir>/src/i18n/locales/${file}`,
    include: [],
  })),
};
