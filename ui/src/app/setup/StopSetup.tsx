import { type ReactElement, useState } from "react";
import { Button } from "../../design/primitives/Button";
import { ButtonLink } from "../../design/primitives/ButtonLink";
import { Dialog } from "../../design/primitives/Dialog";
import { useText } from "../../i18n/useText";
import { LOGOUT_PATH } from "../shell/navigation";
import type { SetupPart } from "./parts";

/**
 * What is lost, for the parts with an untested code or key. The logout also closes the vault, so nobody can
 * test a saved code after it (part 01, section 9.1).
 */
const LOST: Readonly<Partial<Record<SetupPart, string>>> = {
  SHOWN: "setup.stop_code",
  CHECK: "setup.stop_code",
  KEY_SHOWN: "setup.stop_key",
  KEY_CHECK: "setup.stop_key",
  WARNING: "setup.stop_ready",
};

/** "Stop and continue later" says what the logout does, before it happens. */
export function StopSetup({ part }: { part: string }): ReactElement {
  const text = useText();
  const [isOpen, setOpen] = useState(false);
  const close = () => {
    setOpen(false);
  };
  return (
    <>
      <Button
        kind="quiet"
        size="small"
        onPress={() => {
          setOpen(true);
        }}
      >
        {text("setup.later")}
      </Button>
      <Dialog
        title={text("setup.stop_title")}
        isOpen={isOpen}
        onClose={close}
        actions={
          <>
            <ButtonLink kind="primary" href={LOGOUT_PATH}>
              {text("action.log_out")}
            </ButtonLink>
            <Button onPress={close}>{text("action.stay_here")}</Button>
          </>
        }
      >
        <p>{text("setup.stop_text")}</p>
        <p>{text(LOST[part as SetupPart] ?? "setup.stop_goes_on")}</p>
      </Dialog>
    </>
  );
}
