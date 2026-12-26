import { queryOptions, useQuery } from "@tanstack/react-query";
import { type ReactElement, type ReactNode, useState } from "react";
import { ApiFault } from "../../api/apiError";
import { apiFetch } from "../../api/apiFetch";
import type { VaultView } from "../../api/generated";
import { READS } from "../../api/queryKeys";
import { Button } from "../../design/primitives/Button";
import { ErrorPanel } from "../../design/primitives/ErrorPanel";
import { Icon } from "../../design/primitives/Icon";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { Skeleton } from "../../design/primitives/Skeleton";
import { type ErrorFacts, errorText } from "../../i18n/codeText";
import { useText } from "../../i18n/useText";
import { VaultCodeForm } from "../../session/VaultCodeForm";
import { VaultCodeSheet } from "../../session/VaultCodeSheet";
import { FLAGS, navigationOf } from "../flags";
import { PAGES } from "../pages";
import { meQuery } from "../startQueries";
import { PrivacyFacts } from "./PrivacyFacts";
import { LOADING, SetupFrame, type SetupFrameProps } from "./SetupFrame";
import styles from "./SetupPage.module.css";
import { type CodePart, type NewCode, useNewCode } from "./useNewCode";

/** NEXT: the code is saved, and the next step does not exist yet (E10-19). */
type Part = "PRIVACY" | typeof LOADING | CodePart | "NEXT";

type Shown = Omit<SetupFrameProps, "part" | "adminPath">;

/** Not from the memory: another tab can have changed the vault. */
const vaultQuery = queryOptions({
  queryKey: READS["/api/vault"],
  queryFn: ({ signal }) =>
    apiFetch("/api/vault", { signal, userAction: false }),
  staleTime: 0,
  gcTime: 0,
});

function factsOf(fault: unknown): ErrorFacts {
  return fault instanceof ApiFault ? fault : { code: "internal_error" };
}

/** Where a user goes on who comes back (part 01, section 9.1). */
function partOf(vault: VaultView): Part {
  const code = vault.methods.find(({ kind }) => kind === "VAULT_CODE");
  if (code === undefined) return "HIDDEN";
  return code.state === "ACTIVE" ? "NEXT" : "AGAIN";
}

/** What the page shows now, and how it goes on. */
function useSetup() {
  const { data: user } = useQuery(meQuery);
  const [chosen, setChosen] = useState<"CODE" | "NEXT" | null>(null);
  const newCode = useNewCode();
  const hasVault = user?.appState === "SETUP";
  const isBack = hasVault && chosen === null;
  const vault = useQuery({ ...vaultQuery, enabled: isBack });

  function partNow(): Part {
    if (chosen === "NEXT") return "NEXT";
    if (newCode.part !== null) return newCode.part;
    if (chosen === "CODE") return "HIDDEN";
    if (!hasVault) return "PRIVACY";
    return vault.data === undefined ? LOADING : partOf(vault.data);
  }

  const admin =
    user === undefined
      ? undefined
      : navigationOf(PAGES, [], FLAGS, user).find(({ nav }) => nav === "admin");
  return {
    part: partNow(),
    newCode,
    hasVault,
    vault,
    adminPath: admin?.path as `/${string}` | undefined,
    toCode: () => {
      setChosen("CODE");
    },
    toNext: () => {
      setChosen("NEXT");
    },
  };
}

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

/** P02. Steps 1 and 2 are here. The others come with E10-19 to E10-21. */
export function SetupPage({ appName }: { appName: string }): ReactElement {
  const text = useText();
  const { part, newCode, hasVault, vault, adminPath, toCode, toNext } =
    useSetup();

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
        return { step: 2, title: text("setup.code"), children: waiting() };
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
              onPassed={toNext}
              onStopped={newCode.putBack}
              faultText={(fault) => errorText(text, factsOf(fault)).sentence}
            />
          ),
          aside: apart,
        };
      case "AGAIN":
        return {
          step: 2,
          title: text("setup.code_gone"),
          children: (
            <>
              <p>{text("setup.code_gone_text")}</p>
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
      case "NEXT":
        return {
          step: 3,
          title: text("setup.check_code"),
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

  return <SetupFrame part={part} adminPath={adminPath} {...shownNow()} />;
}
