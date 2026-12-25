import type { ReactElement } from "react";
import { Icon } from "../../design/primitives/Icon";
import { Table } from "../../design/primitives/Table";
import { useText } from "../../i18n/useText";
import {
  type Answer,
  type Fact,
  type Reader,
  READERS,
  type State,
  STORED,
} from "./content";
import styles from "./PrivacyPage.module.css";

function idOf({ id }: Fact): string {
  return id;
}

function AnswerText({ answer }: { answer: Answer }): ReactElement {
  const text = useText();
  return (
    <span className={styles["answer"]}>
      <Icon name={answer.icon} />
      <span>{text(answer.textKey)}</span>
    </span>
  );
}

function StateText({ state }: { state: State }): ReactElement {
  const text = useText();
  return <span className={styles["state"]}>{text(`privacy.${state}`)}</span>;
}

/** What is stored, and how. */
export function StoredTable(): ReactElement {
  const text = useText();
  function nameOf({ id }: Fact): string {
    return text(`privacy.${id}`);
  }
  return (
    <Table<Fact>
      caption={text("privacy.stores")}
      rows={STORED}
      rowKey={idOf}
      rowName={nameOf}
      empty={null}
      cardsBelow={44}
      columns={[
        {
          id: "what",
          label: text("privacy.what"),
          cell: (row) => <strong>{nameOf(row)}</strong>,
        },
        {
          id: "how",
          label: text("privacy.how"),
          cell: ({ id }) => text(`privacy.${id}_how`),
        },
        {
          id: "state",
          label: text("privacy.state"),
          cell: ({ state }) => <StateText state={state} />,
        },
      ]}
    />
  );
}

/** Who can read what. */
export function ReadersTable(): ReactElement {
  const text = useText();
  function nameOf({ id }: Fact): string {
    return text(`privacy.${id}`);
  }
  return (
    <Table<Reader>
      caption={text("privacy.reads")}
      rows={READERS}
      rowKey={idOf}
      rowName={nameOf}
      empty={null}
      cardsBelow={44}
      columns={[
        {
          id: "what",
          label: text("privacy.what"),
          cell: (row) => <strong>{nameOf(row)}</strong>,
        },
        {
          id: "copy",
          label: text("privacy.reader_copy"),
          cell: ({ copy }) => <AnswerText answer={copy} />,
        },
        {
          id: "server",
          label: text("privacy.reader_server"),
          cell: ({ server }) => <AnswerText answer={server} />,
        },
        {
          id: "ai",
          label: text("privacy.reader_ai"),
          cell: ({ ai }) => <AnswerText answer={ai} />,
        },
        {
          id: "state",
          label: text("privacy.state"),
          cell: ({ state }) => <StateText state={state} />,
        },
      ]}
    />
  );
}
