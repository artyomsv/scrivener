import { Button } from "../../design/primitives/Button";
import { Checkbox } from "../../design/primitives/Checkbox";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { TextField } from "../../design/primitives/TextField";
import { errorText } from "../../i18n/codeText";
import type { TextFunction } from "../../i18n/useText";
import { RecoveryKeyForm } from "../../session/RecoveryKeyForm";
import { factsOf, sentenceOf, type Shown } from "./checkStep";
import type { Ending } from "./useEnding";
import { CHANGED } from "./useCodeCheck";
import type { KeyCheck } from "./useKeyCheck";
import type { Wait } from "./useWait";
import { WaitStep } from "./WaitStep";

/** Step 5: the key is not on the page any more, and the person types it from the paper. */
export function checkKeyStep(
  text: TextFunction,
  { hasFailed, isRunning, makeNewKey, ...calls }: KeyCheck,
  { end }: Wait,
): Shown {
  // Else the test of the old key could end after the new key is there.
  const newKeyButton = !isRunning && (
    <Button kind={hasFailed ? "secondary" : "quiet"} onPress={makeNewKey}>
      {text("setup.new_key")}
    </Button>
  );
  return {
    step: 5,
    title: text("setup.type_key"),
    children: (
      <>
        {hasFailed && (
          <NoticeBar tone="danger" title={text("setup.key_failed")}>
            {text("setup.key_failed_help")}
          </NoticeBar>
        )}
        <p>{text("setup.key_hidden")}</p>
      </>
    ),
    isWaiting: end !== null,
    form:
      end !== null ? (
        <WaitStep end={end} label={text("setup.check_key")}>
          {newKeyButton}
        </WaitStep>
      ) : (
        <RecoveryKeyForm
          use="TEST"
          look="step"
          submitLabel={text(hasFailed ? "action.try_again" : "setup.check_key")}
          busyLabel={text("setup.checking_key")}
          isBlocked={isRunning}
          // The page still looks if the vault has taken the key.
          faultText={(fault) =>
            CHANGED.includes(factsOf(fault).code)
              ? null
              : sentenceOf(text, fault, "setup.check_again")
          }
          {...calls}
        >
          {newKeyButton}
        </RecoveryKeyForm>
      ),
    aside: {
      title: text("setup.typing"),
      points: [text("setup.typing_letters"), text("setup.typing_spaces")],
    },
  };
}

/** Step 6: the sentence of FR-05. The vault is ready. */
export function warningStep(
  text: TextFunction,
  keyNumber: number | null,
  ending: Ending,
): Shown {
  const { isUnderstood, isBusy, fault } = ending;
  return {
    step: 6,
    title: text("warning.all_keys_lost"),
    isLarge: true,
    children: (
      <>
        <TextField
          label={text("setup.where_paper")}
          hint={text("setup.where_help")}
          value={ending.place}
          onChange={ending.setPlace}
        />
        <Checkbox
          label={text("setup.understood")}
          checked={isUnderstood}
          onChange={ending.setUnderstood}
        />
        {fault !== null && (
          <NoticeBar tone="danger" title={text("setup.not_opened")}>
            {errorText(text, factsOf(fault)).sentence}
          </NoticeBar>
        )}
      </>
    ),
    footer: (
      <Button
        kind="primary"
        busy={isBusy}
        offReason={isUnderstood ? undefined : text("setup.understood_first")}
        onPress={() => void ending.open()}
      >
        {text("setup.open_vault")}
      </Button>
    ),
    aside: {
      title: text("setup.two_keys"),
      points: [
        text("setup.code_tested"),
        keyNumber === null
          ? text("setup.key_tested")
          : text("setup.key_number_tested", { number: keyNumber }),
      ],
    },
  };
}
