import type { ReactElement, ReactNode } from "react";
import { Navigate } from "react-router";
import { Button } from "../../design/primitives/Button";
import { ErrorPanel } from "../../design/primitives/ErrorPanel";
import { Icon } from "../../design/primitives/Icon";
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
import styles from "./SetupPage.module.css";
import type { NewCode } from "./useNewCode";
import { useSetup } from "./useSetup";

/** The button for the code, and what the last try said. */
function CodeAction({
  newCode: { isBusy, fault },
  label,
  onPress,
}: {
  newCode: NewCode;
  label: string;
  onPress: () => void;
}): ReactElement {
  const text = useText();
  return (
    <>
      <Button kind="primary" busy={isBusy} onPress={onPress}>
        {label}
      </Button>
      {fault !== null && (
        <NoticeBar tone="danger" title={text("setup.no_code_made")}>
          {errorText(text, factsOf(fault)).sentence}
        </NoticeBar>
      )}
    </>
  );
}

/** P02. Steps 1 to 3 are here. The others come with E10-20 and E10-21. */
export function SetupPage({ appName }: { appName: string }): ReactElement {
  const text = useText();
  const { part, newCode, codeCheck, isOver, ...rest } = useSetup();
  const { hasVault, vault, adminPath, toCode } = rest;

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
              <div className={styles["hidden"]}>
                <Icon name="key" size="large" />
                <p>{text("setup.code_not_made")}</p>
                <CodeAction
                  newCode={newCode}
                  label={text("setup.show_code")}
                  onPress={() => void newCode.show(hasVault)}
                />
              </div>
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
              <div className={styles["hidden"]}>
                <CodeAction
                  newCode={newCode}
                  label={text("setup.start_again")}
                  onPress={() => void newCode.startAgain()}
                />
              </div>
            </>
          ),
          aside: apart,
        };
      }
      case "NEXT":
        return {
          step: 4,
          title: text("setup.recovery_key"),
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
