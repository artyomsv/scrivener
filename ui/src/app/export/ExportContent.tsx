import { useQuery, useSuspenseQuery } from "@tanstack/react-query";
import {
  type ReactElement,
  type ReactNode,
  useCallback,
  useEffect,
  useRef,
  useState,
} from "react";
import { useNavigate } from "react-router";
import { faultOf } from "../../design/forms/refusal";
import { Button } from "../../design/primitives/Button";
import { EmptyState } from "../../design/primitives/EmptyState";
import { ErrorPanel } from "../../design/primitives/ErrorPanel";
import { Skeleton } from "../../design/primitives/Skeleton";
import { useText } from "../../i18n/useText";
import { dropExport, type PreparedExport } from "../../session/preparedExport";
import { FreshCheckDialog } from "../freshCheck/FreshCheckDialog";
import { focusShownHeading } from "../settings/SettingsFrame";
import { publicConfigQuery } from "../startQueries";
import { documentCountQuery, restIsEmptyQuery } from "./exportCalls";
import { ExportNotice, type Notice } from "./ExportNotice";
import styles from "./ExportPage.module.css";
import { ExportParts } from "./ExportParts";
import { ReadyExport } from "./ReadyExport";
import { usePreparation } from "./usePreparation";

type View = "ready" | "parts" | "failed";

/** The pressed button is gone with the old view, and the focus must not get lost. */
function useViewFocus(view: View): void {
  const before = useRef(view);
  useEffect(() => {
    if (before.current === view) return;
    before.current = view;
    focusShownHeading();
  }, [view]);
}

function Nothing(): ReactElement {
  const text = useText();
  const navigate = useNavigate();
  return (
    <EmptyState
      level={3}
      title={text("export.empty")}
      action={
        <Button
          kind="primary"
          icon="add"
          onPress={() => {
            void navigate("/documents");
          }}
        >
          {text("export.upload")}
        </Button>
      }
    >
      {text("export.empty_help")}
    </EmptyState>
  );
}

/** One login and one open vault: another one builds this part again. */
export function ExportContent({
  prepared,
}: {
  prepared: PreparedExport | null;
}): ReactElement {
  const text = useText();
  const { data: config } = useSuspenseQuery(publicConfigQuery);
  const documents = useQuery(documentCountQuery);
  const rest = useQuery({ ...restIsEmptyQuery, enabled: documents.data === 0 });
  const [notice, setNotice] = useState<Notice | null>(null);
  const { asked, isBusy, isPlanning, prepare } = usePreparation(setNotice);
  const onOver = useCallback(() => {
    dropExport();
    setNotice({ kind: "over" });
  }, []);

  const failed = notice?.kind === "failed" ? notice.fault : null;
  let view: View = failed === null ? "ready" : "failed";
  if (prepared !== null) view = "parts";
  useViewFocus(view);

  const error = documents.error ?? rest.error;
  let content: ReactNode;
  if (prepared !== null) {
    content = (
      <>
        <p className={styles["lead"]}>{text("export.lead")}</p>
        <ExportParts
          key={prepared.view.id}
          prepared={prepared}
          onNotice={setNotice}
          onOver={onOver}
          onNewList={() => {
            dropExport();
            setNotice(null);
          }}
        />
      </>
    );
  } else if (failed !== null) {
    content = (
      <ErrorPanel
        level={3}
        title={text("export.failed")}
        error={failed}
        // Back to the page with the warning: each new list needs a new check.
        onTryAgain={() => {
          setNotice(null);
        }}
      />
    );
  } else if (error !== null) {
    content = (
      <ErrorPanel
        level={3}
        title={text("export.not_shown")}
        error={faultOf(error)}
        onTryAgain={() => {
          void documents.refetch();
          if (documents.data === 0) void rest.refetch();
        }}
      />
    );
  } else if (
    documents.data === undefined ||
    (documents.data === 0 && rest.data === undefined)
  ) {
    content = <Skeleton rows={9} />;
  } else if (documents.data === 0 && rest.data === true) {
    content = <Nothing />;
  } else {
    content = (
      <>
        <p className={styles["lead"]}>{text("export.lead")}</p>
        <ReadyExport
          documents={documents.data}
          isBusy={isBusy}
          isPlanning={isPlanning}
          onPrepare={prepare}
        />
      </>
    );
  }
  return (
    <div className={styles["page"]}>
      <ExportNotice notice={notice} />
      {content}
      <FreshCheckDialog appName={config.appName} asked={asked} />
    </div>
  );
}
