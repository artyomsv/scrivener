import { useSuspenseQuery } from "@tanstack/react-query";
import type { ReactElement } from "react";
import { useText } from "../i18n/useText";
import { lazyPage } from "./errors/missingFile";
import { SETUP_FLAG, UNLOCK_FLAG } from "./flags";
import { NotFoundPage } from "./NotFoundPage";
import styles from "./PageContent.module.css";
import type { Page } from "./pages";
import { StartPage } from "./StartPage";
import { publicConfigQuery } from "./startQueries";

const PrivacyPage = lazyPage(() => import("./privacy/PrivacyPage"));
const SetupPage = lazyPage(
  () => import("./setup/setup"),
  // The form for the vault code has its texts in the first group.
  ["unlock", "setup"],
);
const UnlockPage = lazyPage(() => import("./unlock/unlock"), ["unlock"]);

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

/** Waits for the flag together with the page, so its heading gets the focus. */
function PageBehind({
  flag,
  titleKey,
  children,
}: {
  flag: string;
  titleKey: string;
  children: (appName: string) => ReactElement;
}): ReactElement {
  const { data } = useSuspenseQuery(publicConfigQuery);
  return data.features.includes(flag) ? (
    children(data.appName)
  ) : (
    <UnbuiltPage titleKey={titleKey} />
  );
}

/** A page of an own chunk comes here with lazyPage (part 08, section 2.4). */
export function PageContent({ page }: { page: Page }): ReactElement {
  switch (page.pageId) {
    case "P01":
      return <StartPage />;
    case "P02":
      return (
        <PageBehind flag={SETUP_FLAG} titleKey={page.titleKey}>
          {(appName) => <SetupPage appName={appName} />}
        </PageBehind>
      );
    case "P03":
      return (
        <PageBehind flag={UNLOCK_FLAG} titleKey={page.titleKey}>
          {(appName) => <UnlockPage appName={appName} />}
        </PageBehind>
      );
    case "P31":
      return <PrivacyPage />;
    case "P32":
      return <NotFoundPage />;
    default:
      return <UnbuiltPage titleKey={page.titleKey} />;
  }
}
