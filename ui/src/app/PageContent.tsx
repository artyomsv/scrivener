import { useSuspenseQuery } from "@tanstack/react-query";
import type { ReactElement } from "react";
import { useText } from "../i18n/useText";
import { lazyPage } from "./errors/missingFile";
import { SETUP_FLAG } from "./flags";
import { NotFoundPage } from "./NotFoundPage";
import styles from "./PageContent.module.css";
import type { Page } from "./pages";
import { StartPage } from "./StartPage";
import { publicConfigQuery } from "./startQueries";

const PrivacyPage = lazyPage(() => import("./privacy/PrivacyPage"));
const SetupPage = lazyPage(() => import("./setup/setup"));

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

/** P02 waits for the flag together with the page, so its heading gets the focus. */
function SetupOrUnbuilt({ titleKey }: { titleKey: string }): ReactElement {
  const { data } = useSuspenseQuery(publicConfigQuery);
  if (!data.features.includes(SETUP_FLAG)) {
    return <UnbuiltPage titleKey={titleKey} />;
  }
  return <SetupPage appName={data.appName} />;
}

/** A page of an own chunk comes here with lazyPage (part 08, section 2.4). */
export function PageContent({ page }: { page: Page }): ReactElement {
  switch (page.pageId) {
    case "P01":
      return <StartPage />;
    case "P02":
      return <SetupOrUnbuilt titleKey={page.titleKey} />;
    case "P31":
      return <PrivacyPage />;
    case "P32":
      return <NotFoundPage />;
    default:
      return <UnbuiltPage titleKey={page.titleKey} />;
  }
}
