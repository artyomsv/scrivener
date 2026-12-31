import type { ReactElement, ReactNode } from "react";
import { useLocation, useNavigate } from "react-router";
import { Link } from "../../design/primitives/Link";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { formatDate } from "../../i18n/format";
import { useText } from "../../i18n/useText";
import { HOME } from "../pages";
import {
  type Fact,
  KEPT,
  type Part,
  PARTS,
  RIGHTS,
  TEXT_VERSION,
} from "./content";
import styles from "./PrivacyPage.module.css";
import { ReadersTable, StoredTable } from "./PrivacyTables";

function headingId(part: Part): string {
  return `privacy-${part}`;
}

/** A word and not only a colour. It stands beside each promise that the app does not keep yet. */
function Planned(): ReactElement {
  const text = useText();
  return <small className={styles["planned"]}>{text("privacy.planned")}</small>;
}

function Mark({ fact }: { fact: Fact }): ReactElement | null {
  return fact.state === "planned" ? <Planned /> : null;
}

/** The router keeps the key "default" for the first page of a tab. Then there is no page to go back to. */
function BackLink(): ReactElement {
  const text = useText();
  const navigate = useNavigate();
  const isFirst = useLocation().key === "default";
  return (
    <Link
      href={HOME}
      icon="left"
      {...(isFirst
        ? {}
        : {
            onFollow: () => {
              void navigate(-1);
            },
          })}
    >
      {text("privacy.back")}
    </Link>
  );
}

/** Moves only the focus. A new address would be a change of the page for the router. */
function Contents(): ReactElement {
  const text = useText();
  function goTo(part: Part): void {
    const heading = document.getElementById(headingId(part));
    heading?.scrollIntoView();
    heading?.focus({ preventScroll: true });
  }
  return (
    <nav aria-label={text("privacy.contents")} className={styles["contents"]}>
      <ul>
        {PARTS.map((part) => (
          <li key={part}>
            <Link
              href={`#${headingId(part)}`}
              onFollow={() => {
                goTo(part);
              }}
            >
              {text(`privacy.${part}`)}
            </Link>
          </li>
        ))}
      </ul>
    </nav>
  );
}

/** The sentences of architecture.md 4.2, word by word. The first line says which proof is missing. */
function Promises(): ReactElement {
  const text = useText();
  return (
    <section className={styles["promises"]}>
      <p>{text("privacy.promises_intro")}</p>
      <p className={styles["first"]}>{text("promise.no_key")}</p>
      <p>{text("promise.copy")}</p>
      <p>{text("promise.session")}</p>
    </section>
  );
}

function PartOfPage({
  part,
  children,
}: {
  part: Part;
  children: ReactNode;
}): ReactElement {
  const text = useText();
  return (
    <section>
      <h2 id={headingId(part)} tabIndex={-1}>
        {text(`privacy.${part}`)}
      </h2>
      {children}
    </section>
  );
}

function Kept(): ReactElement {
  const text = useText();
  return (
    <dl className={styles["facts"]}>
      {KEPT.map((fact) => (
        <div key={fact.id}>
          <dt>{text(`privacy.${fact.id}`)}</dt>
          <dd>
            {text(`privacy.${fact.id}_time`)} <Mark fact={fact} />
          </dd>
        </div>
      ))}
    </dl>
  );
}

function Rights(): ReactElement {
  const text = useText();
  return (
    <ul className={styles["rights"]}>
      {RIGHTS.map((fact) => (
        <li key={fact.id}>
          {text(`privacy.${fact.id}`)} <Mark fact={fact} />
        </li>
      ))}
    </ul>
  );
}

function Parts(): ReactElement {
  const text = useText();
  return (
    <div className={styles["parts"]}>
      <Promises />
      <PartOfPage part="stores">
        <StoredTable />
        <p>{text("privacy.no_check")}</p>
        <p>{text("privacy.no_countries")}</p>
      </PartOfPage>
      <PartOfPage part="reads">
        <ReadersTable />
        <p>
          {text("privacy.reads_while")} {text("privacy.reads_today")}
        </p>
      </PartOfPage>
      <PartOfPage part="ai">
        <p>{text("privacy.no_ai")}</p>
        <p>
          {text("promise.ai")} {text("privacy.ai_consent")} <Planned />
        </p>
      </PartOfPage>
      <PartOfPage part="kept">
        <Kept />
      </PartOfPage>
      <PartOfPage part="log">
        <p>{text("privacy.login_log")}</p>
        <p>{text("privacy.technical_log")}</p>
        <p>{text("privacy.access_log")}</p>
        <p>
          {text("privacy.access_log_read")} <Planned />
        </p>
      </PartOfPage>
      <PartOfPage part="rights">
        <Rights />
      </PartOfPage>
      <PartOfPage part="contact">
        <p>{text("privacy.no_contact")}</p>
      </PartOfPage>
    </div>
  );
}

/** P31. It asks the service nothing, so it opens in each state and also in an old browser. */
export default function PrivacyPage(): ReactElement {
  const text = useText();
  const { number, date } = TEXT_VERSION;
  return (
    <div className={styles["page"]}>
      <BackLink />
      <h1>{text("page.privacy.title")}</h1>
      <p className={styles["version"]}>
        {text("privacy.version", { number, date: formatDate(date) })}
      </p>
      <NoticeBar tone="warning" title={text("privacy.draft")}>
        {text("privacy.draft_help")}
      </NoticeBar>
      <div className={styles["body"]}>
        <Contents />
        <Parts />
      </div>
    </div>
  );
}
