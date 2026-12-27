import { type ReactElement, type Ref, useEffect, useRef } from "react";
import type { MethodView } from "../../api/generated";
import { MissingValue } from "../../design/domain/MissingValue";
import { Button } from "../../design/primitives/Button";
import { Icon } from "../../design/primitives/Icon";
import { useAnnouncer } from "../../design/primitives/LiveRegions";
import { formatDay, formatTime } from "../../i18n/format";
import { useText } from "../../i18n/useText";
import { KeyNameForm, type NameForm } from "./KeyNameForm";
import styles from "./KeysPage.module.css";
import { KEY_ICONS, keyTitle } from "./keyWords";

export interface KeyDetailsProps {
  /** The form for the name, as long as it is open. */
  form: Ref<NameForm>;
  method: MethodView;
  isNaming: boolean;
  onNaming: (isNaming: boolean) => void;
}

function noNameOf({ contentDamaged, oldKeyMissing }: MethodView): string {
  if (oldKeyMissing === true) return "keys.name_missing";
  return contentDamaged === true ? "keys.name_damaged" : "keys.no_name";
}

function Facts({ method }: { method: MethodView }): ReactElement {
  const text = useText();
  const { state, label, createdAt, lastUsedAt } = method;
  return (
    <dl className={styles["facts"]}>
      <div>
        <dt>{text("keys.state")}</dt>
        <dd>
          {text(state === "ACTIVE" ? "keys.opens_vault" : "keys.opens_nothing")}
        </dd>
      </div>
      <div>
        <dt>{text("keys.name")}</dt>
        <dd>{label ?? text(noNameOf(method))}</dd>
      </div>
      <div>
        <dt>{text("keys.made_on")}</dt>
        <dd>{formatDay(createdAt)}</dd>
      </div>
      <div>
        <dt>{text("keys.last_use")}</dt>
        <dd>
          {lastUsedAt === undefined ? <MissingValue /> : formatTime(lastUsedAt)}
        </dd>
      </div>
    </dl>
  );
}

/** One key of an open vault. The service has neither the code nor the key, so nothing here can show it. */
export function KeyDetails({
  form,
  method,
  isNaming,
  onNaming,
}: KeyDetailsProps): ReactElement {
  const text = useText();
  const { announce } = useAnnouncer();
  const foot = useRef<HTMLElement>(null);
  const wasNaming = useRef(isNaming);

  // The form is gone, and the focus must not get lost.
  useEffect(() => {
    if (wasNaming.current && !isNaming) {
      foot.current?.querySelector("button")?.focus();
    }
    wasNaming.current = isNaming;
  }, [isNaming]);

  return (
    <>
      <div className={styles["key"]}>
        <p className={styles["picture"]}>
          <Icon name={KEY_ICONS[method.kind]} size="large" />
        </p>
        <h3>{keyTitle(text, method, true)}</h3>
        <Facts method={method} />
        {isNaming ? (
          <KeyNameForm
            ref={form}
            method={method}
            onSaved={() => {
              announce(text("keys.name_saved"), "polite");
              onNaming(false);
            }}
            onCancel={() => {
              onNaming(false);
            }}
          />
        ) : (
          <p>
            {text(
              method.kind === "VAULT_CODE"
                ? "keys.no_code_shown"
                : "keys.no_key_shown",
            )}
          </p>
        )}
      </div>
      {!isNaming && method.oldKeyMissing !== true && (
        <footer ref={foot} className={styles["foot"]}>
          <Button
            size="small"
            onPress={() => {
              onNaming(true);
            }}
          >
            {text(
              method.label === undefined ? "keys.give_name" : "keys.rename",
            )}
          </Button>
        </footer>
      )}
    </>
  );
}
