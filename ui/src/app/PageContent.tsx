import { useSuspenseQuery } from "@tanstack/react-query";
import type { ReactElement } from "react";
import { useText } from "../i18n/useText";
import { lazyPage } from "./errors/missingFile";
import { NotFoundPage } from "./NotFoundPage";
import styles from "./PageContent.module.css";
import type { Page } from "./pages";
import { StartPage } from "./StartPage";
import { publicConfigQuery } from "./startQueries";

const AccountPage = lazyPage(
  () => import("./account/account"),
  // The dialog that asks for the vault code has its texts in the group of the unlock page.
  ["settings", "unlock"],
);
const DocumentsPage = lazyPage(
  () => import("./documents/documents"),
  ["documents"],
);
const ExportPage = lazyPage(
  () => import("./export/export"),
  ["settings", "unlock"],
);
const PrivacyPage = lazyPage(() => import("./privacy/PrivacyPage"));
const SetupPage = lazyPage(
  () => import("./setup/setup"),
  // The form for the vault code has its texts in the first group.
  ["unlock", "setup"],
);
const SettingsPage = lazyPage(
  () => import("./settings/settings"),
  ["settings"],
);
const UnlockPage = lazyPage(() => import("./unlock/unlock"), ["unlock"]);

/** For a page that waits for the shell: its own files come at the same time. */
export function loadPageFiles({ pageId, nav }: Page): void {
  if (pageId === "P02") SetupPage.loadEarly();
  else if (pageId === "P03") UnlockPage.loadEarly();
  else if (pageId === "P05") DocumentsPage.loadEarly();
  else if (pageId === "P26") ExportPage.loadEarly();
  else if (pageId === "P27") AccountPage.loadEarly();
  else if (nav === "settings") SettingsPage.loadEarly();
}

/** For each page that nobody has built yet. It says so, and shows nothing that is not true. */
function UnbuiltPage({ titleKey }: { titleKey: string }): ReactElement {
  const text = useText();
  return (
    <section className={styles["page"]}>
      <h1>{text(titleKey)}</h1>
      <p>{text("page.not_ready")}</p>
    </section>
  );
}

/** Waits for the name of the app together with the page, so its heading gets the focus. */
function WithAppName({
  children,
}: {
  children: (appName: string) => ReactElement;
}): ReactElement {
  const { data } = useSuspenseQuery(publicConfigQuery);
  return children(data.appName);
}

/** A page of an own chunk comes here with lazyPage (part 08, section 2.4). */
export function PageContent({ page }: { page: Page }): ReactElement {
  switch (page.pageId) {
    case "P01":
      return <StartPage />;
    case "P02":
      return (
        <WithAppName>
          {(appName) => <SetupPage appName={appName} />}
        </WithAppName>
      );
    case "P03":
      return (
        <WithAppName>
          {(appName) => <UnlockPage appName={appName} />}
        </WithAppName>
      );
    case "P05":
      return <DocumentsPage />;
    case "P23":
      return <SettingsPage page={page} />;
    case "P26":
      return <ExportPage />;
    case "P27":
      return <AccountPage />;
    case "P31":
      return <PrivacyPage />;
    case "P32":
      return <NotFoundPage />;
    default:
      // The other topics have the second navigation, but no content yet.
      if (page.nav === "settings") return <SettingsPage page={page} />;
      return <UnbuiltPage titleKey={page.titleKey} />;
  }
}
