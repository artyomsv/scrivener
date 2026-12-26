import { type ReactElement, useState } from "react";
import { Button, type ButtonKind } from "../../design/primitives/Button";
import { ButtonLink } from "../../design/primitives/ButtonLink";
import { ExternalLink } from "../../design/primitives/ExternalLink";
import { IconButton } from "../../design/primitives/IconButton";
import { Link } from "../../design/primitives/Link";
import { SegmentedButtons } from "../../design/primitives/SegmentedButtons";
import { useText } from "../../i18n/useText";
import styles from "./ComponentPage.module.css";
import { Sample } from "./Sample";

const KINDS: readonly ButtonKind[] = [
  "primary",
  "secondary",
  "quiet",
  "danger",
];

function Choice(): ReactElement {
  const text = useText();
  const [value, setValue] = useState("light");
  return (
    <SegmentedButtons
      label="TEST choice"
      value={value}
      onChange={setValue}
      choices={[
        { value: "light", label: text("value.theme_light") },
        { value: "dark", label: text("value.theme_dark") },
        { value: "system", label: text("value.theme_system") },
      ]}
    />
  );
}

/** The first part has the order of the mock-up, design/mocks/kit/demo.html. */
export function ButtonSamples(): ReactElement {
  const text = useText();
  const reason = text("error.key_change_running");
  return (
    <>
      <Sample title="Buttons and links">
        <div className={styles["row"]}>
          <Button kind="primary">{text("action.check")}</Button>
          <Button>{text("action.copy")}</Button>
          <Button kind="quiet">{text("action.cancel")}</Button>
          <Button kind="danger">{text("action.delete")}</Button>
          <Button kind="primary" busy>
            {text("action.saving")}
          </Button>
          <Button size="small" icon="add">
            {text("nav.documents")}
          </Button>
          <IconButton icon="more" label={text("nav.more")} />
        </div>
        <div>
          <Button offReason={reason}>{text("action.save")}</Button>
        </div>
        <div className={styles["row"]}>
          <ButtonLink kind="primary" href="/">
            {text("nav.home")}
          </ButtonLink>
          <ButtonLink href="/">{text("nav.documents")}</ButtonLink>
        </div>
        <p>
          <Link href="#TEST-link">{text("nav.sources")}</Link>{" "}
          <ExternalLink href="https://example.invalid/" publisher="TEST Office">
            TEST Source
          </ExternalLink>
        </p>
      </Sample>
      <Sample title="One of a few choices">
        <Choice />
      </Sample>
      <Sample title="All states of a button">
        {KINDS.map((kind) => (
          <div key={kind} className={styles["row"]}>
            <Button kind={kind}>{text("action.save")}</Button>
            <Button kind={kind} icon="tick" iconAfter="down">
              {text("action.check")}
            </Button>
            <Button kind={kind} size="small">
              {text("action.save")}
            </Button>
            <Button kind={kind} busy>
              {text("action.saving")}
            </Button>
            <Button kind={kind} offReason={reason}>
              {text("action.save")}
            </Button>
          </div>
        ))}
        <Button block>{text("action.lock_everywhere")}</Button>
        <Button block>
          TEST button with so many words that a phone shows two lines
        </Button>
        <p>
          <Link href="#TEST-link" icon="document">
            {text("nav.documents")}
          </Link>
        </p>
      </Sample>
    </>
  );
}
