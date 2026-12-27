import { ApiFault } from "../../api/apiError";
import { Button } from "../../design/primitives/Button";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { type ErrorFacts, errorText } from "../../i18n/codeText";
import type { TextFunction } from "../../i18n/useText";
import { VaultCodeForm } from "../../session/VaultCodeForm";
import type { SetupFrameProps } from "./SetupFrame";
import { isTestFailed } from "./testFaults";
import type { CodeCheck } from "./useCodeCheck";
import type { NewCode } from "./useNewCode";
import type { Wait } from "./useWait";
import { WaitStep } from "./WaitStep";

export type Shown = Omit<SetupFrameProps, "part" | "adminPath" | "onLeaving">;

export function factsOf(fault: unknown): ErrorFacts {
  return fault instanceof ApiFault ? fault : { code: "internal_error" };
}

/** The sentence below the field. Null: a notice above the form says it. */
export function sentenceOf(
  text: TextFunction,
  fault: unknown,
  expiredHelp = "unlock.expired_help",
): string | null {
  if (isTestFailed(fault)) return null;
  const facts = factsOf(fault);
  return facts.code === "check_expired"
    ? `${text("unlock.expired")} ${text(expiredHelp)}`
    : errorText(text, facts).sentence;
}

/** Step 3: the user enters the code that is not on the page any more. The app never fills the field. */
export function checkStep(
  text: TextFunction,
  appName: string,
  { isBusy, fault, startAgain }: NewCode,
  { hasFailed, isRunning, forget, ...calls }: CodeCheck,
  { end }: Wait,
): Shown {
  // Else the test of the old code could end after the new vault is there.
  const newCodeButton = !isRunning && (
    <Button
      kind={hasFailed ? "secondary" : "quiet"}
      busy={isBusy}
      onPress={() => {
        forget();
        void startAgain();
      }}
    >
      {text("setup.new_code")}
    </Button>
  );
  return {
    step: 3,
    title: text("setup.enter_code"),
    children: (
      <>
        {hasFailed && (
          <NoticeBar tone="danger" title={text("setup.test_failed")}>
            {text("setup.test_failed_help")}
          </NoticeBar>
        )}
        {fault !== null && (
          <NoticeBar tone="danger" title={text("setup.no_code_made")}>
            {errorText(text, factsOf(fault)).sentence}
          </NoticeBar>
        )}
        <p>{text("setup.code_hidden")}</p>
      </>
    ),
    isWaiting: end !== null,
    form:
      end !== null ? (
        <WaitStep end={end} label={text("setup.check_code")}>
          {newCodeButton}
        </WaitStep>
      ) : (
        <VaultCodeForm
          // Not the form of step 2 with its field.
          key="check"
          use="TEST"
          look="step"
          appName={appName}
          submitLabel={text(
            hasFailed ? "action.try_again" : "setup.check_code",
          )}
          busyLabel={text("setup.checking")}
          // Else the yes for the old code could come after the new vault is there.
          isBlocked={isBusy}
          faultText={(stopped) => sentenceOf(text, stopped)}
          {...calls}
        >
          {newCodeButton}
        </VaultCodeForm>
      ),
    aside: {
      title: text("setup.why_check"),
      points: [text("setup.why_proof"), text("setup.why_paste")],
    },
  };
}
