import type { ReactElement, ReactNode } from "react";
import { Navigate } from "react-router";
import { Button } from "../../design/primitives/Button";
import { ErrorPanel } from "../../design/primitives/ErrorPanel";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { Skeleton } from "../../design/primitives/Skeleton";
import { errorText } from "../../i18n/codeText";
import { useText } from "../../i18n/useText";
import { VaultCodeForm } from "../../session/VaultCodeForm";
import { VaultCodeSheet } from "../../session/VaultCodeSheet";
import { HOME } from "../pages";
import { ChangedNotice } from "./ChangedNotice";
import { checkStep, factsOf, type Shown } from "./checkStep";
import { PrivacyFacts } from "./PrivacyFacts";
import { LOADING, SetupFrame } from "./SetupFrame";
import { continueStep, hiddenKeyStep, shownKeyStep } from "./keySteps";
import { ShowButton } from "./ShowButton";
import { useSetup } from "./useSetup";

/** P02. The last two steps come with E10-21. */
export function SetupPage({ appName }: { appName: string }): ReactElement {
  const text = useText();
  const { part, newCode, codeCheck, newKey, continued, ...rest } = useSetup();
  const { isOver, hasVault, vault, adminPath, toCode } = rest;

  const apart = {
    title: text("setup.apart"),
    points: [
      text("setup.apart_apps"),
      text("setup.apart_reader"),
      text("setup.apart_paper"),
    ],
  };
  const saveTitle = text("setup.save_code");

  function shownNow(): Shown {
    switch (part) {
      case "PRIVACY":
        return {
          step: 1,
          title: text("setup.what_happens"),
          children: <PrivacyFacts />,
          footer: (
            <Button kind="primary" onPress={toCode}>
              {text("setup.have_read")}
            </Button>
          ),
          aside: {
            title: text("setup.you_need"),
            points: [text("setup.need_code"), text("setup.need_key")],
          },
        };
      case LOADING:
        return {
          step: newCode.reason === null ? 2 : 3,
          title: text(
            newCode.reason === null ? "setup.code" : "setup.check_code",
          ),
          children: waiting(),
        };
      case "HIDDEN":
        return {
          step: 2,
          title: saveTitle,
          children: (
            <>
              <p>{text("setup.code_about")}</p>
              <ShowButton
                work={newCode}
                empty={{ icon: "key", words: text("setup.code_not_made") }}
                label={text("setup.show_code")}
                noneMade={text("setup.no_code_made")}
                onPress={() => void newCode.show(hasVault)}
              />
            </>
          ),
          aside: apart,
        };
      case "SHOWN":
        return {
          step: 2,
          title: saveTitle,
          children: (
            <>
              <p>
                <strong>{text("setup.only_now")}</strong>{" "}
                {text("setup.save_it")}
              </p>
              <VaultCodeSheet ref={newCode.sheet} appName={appName} />
            </>
          ),
          form: (
            <VaultCodeForm
              use="SAVE"
              look="step"
              codeRef={newCode.form}
              appName={appName}
              submitLabel={text("setup.have_saved")}
              busyLabel={text("setup.saving")}
              startCheck={newCode.startCheck}
              onPassed={() => {
                newCode.goTo("CHECK");
              }}
              onStopped={newCode.putBack}
              faultText={(fault) => errorText(text, factsOf(fault)).sentence}
            />
          ),
          aside: apart,
        };
      case "CHECK":
        return checkStep(text, appName, newCode, codeCheck);
      case "AGAIN":
      case "ENDED": {
        const name = part === "AGAIN" ? "code_gone" : "ended";
        return {
          step: part === "AGAIN" ? 2 : 3,
          title: text(`setup.${name}`),
          children: (
            <>
              <p>{text(`setup.${name}_text`)}</p>
              <p>{text("setup.old_code")}</p>
              <ShowButton
                work={newCode}
                label={text("setup.start_again")}
                noneMade={text("setup.no_code_made")}
                onPress={() => void newCode.startAgain()}
              />
            </>
          ),
          aside: apart,
        };
      }
      case "CONTINUE":
      case "KEY_ENDED":
        return continueStep(text, appName, part, newCode, continued);
      case "KEY_HIDDEN":
        return hiddenKeyStep(text, newKey);
      case "KEY_SHOWN":
        return shownKeyStep(text, appName, newKey, () => {
          newCode.goTo("KEY_CHECK");
        });
      case "KEY_CHECK":
        return {
          step: 5,
          title: text("setup.check_key"),
          children: (
            <NoticeBar tone="info" title={text("setup.not_ready")}>
              {text("setup.not_ready_text")}
            </NoticeBar>
          ),
        };
    }
  }

  function waiting(): ReactNode {
    if (vault.error === null) return <Skeleton rows={5} size="normal" />;
    return (
      <ErrorPanel
        title={text("setup.step_missing")}
        error={factsOf(vault.error)}
        onTryAgain={() => void vault.refetch()}
      />
    );
  }

  if (isOver) return <Navigate to={HOME} replace />;
  const { children, ...shown } = shownNow();
  const hasChanged =
    newCode.reason === "CHANGED" && ["HIDDEN", "CHECK"].includes(part);
  return (
    <SetupFrame part={part} adminPath={adminPath} {...shown}>
      {hasChanged && <ChangedNotice />}
      {children}
    </SetupFrame>
  );
}
