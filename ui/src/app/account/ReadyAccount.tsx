import type { ReactElement, ReactNode } from "react";
import { useNavigate } from "react-router";
import { Button } from "../../design/primitives/Button";
import { ButtonLink } from "../../design/primitives/ButtonLink";
import { Icon, type IconName } from "../../design/primitives/Icon";
import { RadioGroup } from "../../design/primitives/RadioGroup";
import { useLanguage } from "../../i18n/useLanguage";
import { useText } from "../../i18n/useText";
import { keepPathBefore } from "../jump";
import { UNLOCK_PATH } from "../shell/navigation";
import styles from "./AccountPage.module.css";
import type { Vault } from "./DeleteAccount";
import { ACCOUNT_PATH, logInAgain } from "./freshLogin";
import type { Way } from "./useAccountDeletion";

const GOES = [
  "account.goes_documents",
  "account.goes_vault",
  "account.goes_keys",
  "account.goes_login",
];
const STAYS = ["account.stays_log", "account.stays_copies", "account.stays_id"];

function Facts({
  icon,
  title,
  lines,
}: {
  icon: IconName;
  title: string;
  lines: readonly string[];
}): ReactElement {
  const text = useText();
  return (
    <section>
      <h4>
        <Icon name={icon} />
        {text(title)}
      </h4>
      <ul>
        {lines.map((line) => (
          <li key={line}>{text(line)}</li>
        ))}
      </ul>
    </section>
  );
}

/** Before the deletion, a person should take the documents along. */
export function TakeAlong({ hasExport }: { hasExport: boolean }): ReactElement {
  const text = useText();
  return (
    <div className={styles["first"]}>
      <p>
        <strong>{text("account.take_first")}</strong>
        <br />
        <span>{text(hasExport ? "account.no_copy" : "account.no_export")}</span>
      </p>
      {hasExport && (
        <ButtonLink href="/settings/export">
          {text("account.export_first")}
        </ButtonLink>
      )}
    </div>
  );
}

export interface ReadyAccountProps {
  vault: Vault;
  hasExport: boolean;
  way: Way;
  onWay: (way: Way) => void;
  onGoOn: () => void;
}

/** What goes, what stays, and which of the two ways the person can go. */
export function ReadyAccount({
  vault,
  hasExport,
  way,
  onWay,
  onGoOn,
}: ReadyAccountProps): ReactElement {
  const text = useText();
  const language = useLanguage();
  const navigate = useNavigate();

  let action: ReactNode;
  if (vault === "NONE" || way === "LOGIN") {
    action = (
      <Button
        kind="danger"
        onPress={() => {
          logInAgain(language);
        }}
      >
        {text("account.log_in_again")}
      </Button>
    );
  } else if (vault === "LOCKED") {
    action = (
      <>
        <p>{text("account.locked")}</p>
        <Button
          kind="primary"
          icon="key"
          onPress={() => {
            keepPathBefore(UNLOCK_PATH, ACCOUNT_PATH);
            void navigate(UNLOCK_PATH);
          }}
        >
          {text("action.unlock")}
        </Button>
      </>
    );
  } else {
    action = (
      <Button kind="danger" onPress={onGoOn}>
        {text("account.go_on")}
      </Button>
    );
  }
  return (
    <div className={styles["ready"]}>
      <h3>{text("account.delete")}</h3>
      <div className={styles["facts"]}>
        <Facts icon="delete" title="account.goes" lines={GOES} />
        <Facts icon="history" title="account.stays" lines={STAYS} />
      </div>
      {vault !== "NONE" && <TakeAlong hasExport={hasExport} />}
      {vault === "NONE" ? (
        <p>{text("account.no_vault")}</p>
      ) : (
        <RadioGroup
          label={text("account.question")}
          options={[
            {
              value: "KEY",
              label: text("account.with_key"),
              hint: text("account.with_key_help"),
            },
            {
              value: "LOGIN",
              label: text("account.without_key"),
              hint: text("account.without_key_help"),
            },
          ]}
          value={way}
          onChange={(value) => {
            onWay(value === "KEY" ? "KEY" : "LOGIN");
          }}
        />
      )}
      <div className={styles["go"]}>{action}</div>
    </div>
  );
}
