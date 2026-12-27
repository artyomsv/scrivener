import type { ReactElement } from "react";
import { Button as AriaButton } from "react-aria-components";
import type { MethodView } from "../../api/generated";
import { Button } from "../../design/primitives/Button";
import { Icon } from "../../design/primitives/Icon";
import { formatDay, formatTime } from "../../i18n/format";
import { useText } from "../../i18n/useText";
import styles from "./KeysPage.module.css";
import { KEY_ICONS, keyTitle } from "./keyWords";

export interface KeyRowsProps {
  methods: readonly MethodView[];
  /** Undefined: the vault is locked, so there is nothing more to show. */
  choice?: KeyChoice | undefined;
}

export interface KeyChoice {
  /** The ID of the key beside the list. */
  chosen: string | undefined;
  onChoose: (id: string) => void;
  /** Opens the form for the name of this key. */
  onName: (id: string) => void;
}

function RowWords({
  method,
  isOpen,
}: {
  method: MethodView;
  isOpen: boolean;
}): ReactElement {
  const text = useText();
  const { kind, state, label, createdAt, lastUsedAt } = method;
  const isTested = state === "ACTIVE";
  return (
    <>
      <Icon name={KEY_ICONS[kind]} />
      <span className={styles["words"]}>
        <span>{keyTitle(text, method, isOpen)}</span>
        {isOpen && label !== undefined && <small>{label}</small>}
        <small>
          {isOpen && lastUsedAt !== undefined
            ? text("keys.last_use_at", { time: formatTime(lastUsedAt) })
            : text("keys.made_on_day", { day: formatDay(createdAt) })}
        </small>
      </span>
      <span className={styles["state"]}>
        <Icon name={isTested ? "tick" : "unclear"} />
        {text(isTested ? "keys.tested" : "keys.not_finished")}
      </span>
    </>
  );
}

function Damaged({
  method,
  onName,
}: {
  method: MethodView;
  onName: () => void;
}): ReactElement {
  const text = useText();
  const name = text("keys.give_name");
  return (
    <div className={styles["damaged"]}>
      <p>{text("keys.name_damaged")}</p>
      <Button
        size="small"
        label={`${name}: ${keyTitle(text, method, true)}`}
        onPress={onName}
      >
        {name}
      </Button>
    </div>
  );
}

export function KeyRows({ methods, choice }: KeyRowsProps): ReactElement {
  const text = useText();
  return (
    <ul aria-label={text("page.keys.title")} className={styles["rows"]}>
      {methods.map((method) => (
        <li key={method.id}>
          {choice === undefined ? (
            <div className={styles["row"]}>
              <RowWords method={method} isOpen={false} />
            </div>
          ) : (
            <AriaButton
              className={styles["row"] ?? ""}
              {...(method.id === choice.chosen
                ? { "aria-current": "true" }
                : {})}
              onPress={() => {
                choice.onChoose(method.id);
              }}
            >
              <RowWords method={method} isOpen />
            </AriaButton>
          )}
          {choice !== undefined && method.contentDamaged === true && (
            <Damaged
              method={method}
              onName={() => {
                choice.onName(method.id);
              }}
            />
          )}
          {choice !== undefined && method.oldKeyMissing === true && (
            <div className={styles["damaged"]}>
              <p>{text("keys.name_missing")}</p>
            </div>
          )}
        </li>
      ))}
    </ul>
  );
}
