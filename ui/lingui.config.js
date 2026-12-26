// The keys are written by hand, so nothing is collected from the code.
export default {
  sourceLocale: "en",
  locales: ["en", "de"],
  catalogs: ["{locale}", "{locale}/unlockTexts", "{locale}/setupTexts"].map(
    (file) => ({ path: `<rootDir>/src/i18n/locales/${file}`, include: [] }),
  ),
};
