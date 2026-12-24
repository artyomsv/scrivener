// Sets data-theme and lang before the first paint. An own file, because the CSP permits no inline
// code. src/app/preferences.ts writes both values, and src/i18n/language.ts has the same rule for
// the language. scripts/theme.test.ts compares them.
{
  const read = (name) => {
    try {
      return localStorage.getItem(name);
    } catch {
      return null;
    }
  };

  // Without the attribute, tokens.css follows the system.
  const theme = read("docvault.theme");
  if (theme === "light" || theme === "dark") {
    document.documentElement.dataset.theme = theme;
  }

  const wishes = [read("docvault.lang"), ...navigator.languages];
  document.documentElement.lang =
    wishes
      .map((wish) => wish?.split("-")[0].toLowerCase())
      .find((language) => language === "en" || language === "de") ?? "de";
}
