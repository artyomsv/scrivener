import {
  type ReactElement,
  type Ref,
  useImperativeHandle,
  useRef,
  useState,
} from "react";
import { Button } from "../design/primitives/Button";
import { useAnnouncer } from "../design/primitives/LiveRegions";
import { useText } from "../i18n/useText";
import { vaultUserName } from "./vaultCode";
import styles from "./VaultCodeSheet.module.css";

/** The sheet is the only place that keeps a new code while the person saves it. */
export interface CodeSheet {
  put: (code: string) => void;
  /** Empty as long as there is no code. */
  read: () => string;
}

export interface VaultCodeSheetProps {
  ref: Ref<CodeSheet>;
  /** "appName" of GET /api/public-config. */
  appName: string;
}

type Copied = "CODE" | "USER_NAME" | "NOTHING";

const COPIED: Readonly<Record<Copied, string>> = {
  CODE: "vault_code.code_copied",
  USER_NAME: "vault_code.user_name_copied",
  NOTHING: "vault_code.not_copied",
};
const GROUPS = 9;
const BETWEEN = "-";

/**
 * Shows a new vault code in 9 groups. The code goes past React into the text of the page, so it is in no
 * state, no prop and no attribute (part 08, section 5, rule 1). It goes away with this component.
 */
export function VaultCodeSheet({
  ref,
  appName,
}: VaultCodeSheetProps): ReactElement {
  const text = useText();
  const { announce } = useAnnouncer();
  const groups = useRef<HTMLParagraphElement>(null);
  const [copied, setCopied] = useState<Copied | null>(null);

  function read(): string {
    return [...(groups.current?.children ?? [])]
      .map(({ textContent }) => textContent)
      .filter((group) => group !== "")
      .join(BETWEEN);
  }

  useImperativeHandle(
    ref,
    () => ({
      put: (code) => {
        const parts = code.split(BETWEEN);
        [...(groups.current?.children ?? [])].forEach((group, index) => {
          group.textContent = parts[index] ?? "";
        });
      },
      read,
    }),
    [],
  );

  async function copy(what: Copied, value: string): Promise<void> {
    // A browser can refuse it, for example after a question to the person.
    const result = await navigator.clipboard.writeText(value).then(
      () => what,
      (): Copied => "NOTHING",
    );
    setCopied(result);
    announce(text(COPIED[result]));
  }

  return (
    <section
      className={styles["sheet"]}
      data-theme="light"
      aria-label={text("vault_code.code")}
    >
      <h3>{text("vault_code.sheet", { app: appName })}</h3>
      <p ref={groups} className={styles["code"]} translate="no">
        {Array.from({ length: GROUPS }, (_, group) => (
          <span key={group} />
        ))}
      </p>
      <div className={styles["copy"]}>
        <Button
          size="small"
          icon="copy"
          onPress={() => void copy("CODE", read())}
        >
          {text("vault_code.copy_code")}
        </Button>
        <Button
          size="small"
          icon="copy"
          onPress={() => void copy("USER_NAME", vaultUserName(appName))}
        >
          {text("vault_code.copy_user_name")}
        </Button>
      </div>
      <p className={styles["note"]}>
        {copied !== null && <strong>{text(COPIED[copied])} </strong>}
        {text("vault_code.clipboard")}
      </p>
    </section>
  );
}
