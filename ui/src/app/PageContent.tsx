import type { ReactElement } from "react";
import { useText } from "../i18n/useText";
import { lazyPage } from "./errors/missingFile";
import { NotFoundPage } from "./NotFoundPage";
import styles from "./PageContent.module.css";
import type { Page } from "./pages";
import { StartPage } from "./StartPage";

const PrivacyPage = lazyPage(() => import("./privacy/PrivacyPage"));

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

/** A page of an own chunk comes here with lazyPage (part 08, section 2.4). */
export function PageContent({ page }: { page: Page }): ReactElement {
  switch (page.pageId) {
    case "P01":
      return <StartPage />;
    case "P31":
      return <PrivacyPage />;
    case "P32":
      return <NotFoundPage />;
    default:
      return <UnbuiltPage titleKey={page.titleKey} />;
  }
}
