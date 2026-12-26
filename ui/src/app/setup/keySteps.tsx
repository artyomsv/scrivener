import { ApiFault } from "../../api/apiError";
import { Button } from "../../design/primitives/Button";
import { Disclosure } from "../../design/primitives/Disclosure";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { errorText } from "../../i18n/codeText";
import type { TextFunction } from "../../i18n/useText";
import { RecoveryKeySheet } from "../../session/RecoveryKeySheet";
import { VaultCodeForm } from "../../session/VaultCodeForm";
import { noticeOf } from "../unlock/unlockFault";
import { factsOf, type Shown } from "./checkStep";
import styles from "./SetupPage.module.css";
import { ShowButton } from "./ShowButton";
import type { Continue } from "./useContinue";
import type { NewCode } from "./useNewCode";
import type { NewKey } from "./useNewKey";
import type { Wait } from "./useWait";
import { WaitStep } from "./WaitStep";

const STEP = 4;

function paperIsBetter(text: TextFunction): NonNullable<Shown["aside"]> {
  return {
    title: text("setup.paper"),
    points: [
      text("setup.paper_no_photo"),
      text("setup.paper_pdf"),
      text("setup.paper_by_hand"),
    ],
  };
}

/** Step 4: the browser makes the recovery key only after this button. */
export function hiddenKeyStep(text: TextFunction, newKey: NewKey): Shown {
  return {
    step: STEP,
    title: text("setup.key_for"),
    children: (
      <>
        <p>{text("setup.key_about")}</p>
        {/* A code has passed its test, but maybe in another tab: the last code entered here can be a wrong one. */}
        <p>{text("setup.older_code")}</p>
        <ShowButton
          work={newKey}
          empty={{ icon: "paper-key", words: text("setup.key_not_made") }}
          label={text("setup.show_key")}
          noneMade={text("setup.no_key_made")}
          onPress={() => void newKey.show()}
        />
      </>
    ),
    aside: paperIsBetter(text),
  };
}

export function shownKeyStep(
  text: TextFunction,
  appName: string,
  { sheet, facts, isReplaced, isBusy, goOn }: NewKey,
): Shown {
  return {
    step: STEP,
    title: text("setup.print_key"),
    children: (
      <>
        <p>
          <strong>{text("setup.key_only_now")}</strong>{" "}
          {text("setup.key_leave")}
        </p>
        {isReplaced && (
          <NoticeBar tone="warning" title={text("setup.old_paper")}>
            {text("setup.old_paper_text")}
          </NoticeBar>
        )}
        <RecoveryKeySheet ref={sheet} appName={appName} {...facts} />
      </>
    ),
    footer: (
      <>
        <Button kind="primary" busy={isBusy} onPress={() => void goOn()}>
          {text("setup.have_paper")}
        </Button>
        <Button
          icon="print"
          onPress={() => {
            window.print();
          }}
        >
          {text("setup.print")}
        </Button>
      </>
    ),
    aside: paperIsBetter(text),
  };
}

/** The sentence below the field. The unlock page also names the recovery key, and here none is tested. */
function sentenceOf(text: TextFunction, fault: unknown): string {
  const { title, help } = noticeOf(text, fault, "VAULT_CODE");
  const isRefused = fault instanceof ApiFault && fault.code === "unlock_failed";
  return `${title} ${isRefused ? text("setup.newest_code") : help}`.trim();
}

/** The tested code opens the vault again. Then the app makes a new recovery key. */
export function continueStep(
  text: TextFunction,
  appName: string,
  part: "CONTINUE" | "KEY_ENDED",
  { isBusy, fault, startAgain }: NewCode,
  { isRunning, ...calls }: Continue,
  { end }: Wait,
): Shown {
  const name = part === "CONTINUE" ? "code_stays" : "session_ended";
  const codeLost = (
    <Disclosure title={text("setup.code_lost")}>
      <div className={styles["lost"]}>
        <p>{text("setup.code_lost_text")}</p>
        <p>{text("setup.old_code")}</p>
        {/* Else the vault could open after it was deleted. */}
        {!isRunning && (
          <Button busy={isBusy} onPress={() => void startAgain(true)}>
            {text("setup.start_again")}
          </Button>
        )}
        {fault !== null && (
          <NoticeBar tone="danger" title={text("setup.no_code_made")}>
            {errorText(text, factsOf(fault)).sentence}
          </NoticeBar>
        )}
      </div>
    </Disclosure>
  );
  return {
    step: STEP,
    title: text("setup.continue"),
    children: (
      <NoticeBar tone="info" title={text(`setup.${name}`)}>
        {text(`setup.${name}_text`)}
      </NoticeBar>
    ),
    isWaiting: end !== null,
    form:
      end !== null ? (
        <WaitStep end={end} label={text("action.unlock")} below={codeLost} />
      ) : (
        <VaultCodeForm
          key="continue"
          // Here a recovery key opens nothing, because none is tested yet (part 01, section 7.2).
          use="TEST"
          look="step"
          appName={appName}
          submitLabel={text("action.unlock")}
          busyLabel={text("unlock.busy")}
          submitIcon="key"
          // The vault of this code is being deleted.
          isBlocked={isBusy}
          faultText={(stopped) => sentenceOf(text, stopped)}
          below={codeLost}
          {...calls}
        />
      ),
    aside: {
      title: text("setup.why_new_key"),
      points: [text("setup.why_new_key_text")],
    },
  };
}
