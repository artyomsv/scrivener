import type { ReactElement } from "react";
import { classes } from "../../design/classes";
import { Button } from "../../design/primitives/Button";
import { Disclosure } from "../../design/primitives/Disclosure";
import { EmptyState } from "../../design/primitives/EmptyState";
import { ErrorPanel } from "../../design/primitives/ErrorPanel";
import { LinkTabs } from "../../design/primitives/LinkTabs";
import { Menu } from "../../design/primitives/Menu";
import { Meter } from "../../design/primitives/Meter";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { Progress } from "../../design/primitives/Progress";
import { Skeleton } from "../../design/primitives/Skeleton";
import { Tabs } from "../../design/primitives/Tabs";
import { useToast } from "../../design/primitives/Toasts";
import { Tooltip } from "../../design/primitives/Tooltip";
import { useText } from "../../i18n/useText";
import page from "./ComponentPage.module.css";
import styles from "./NoticeSamples.module.css";
import { Sample } from "./Sample";

const NO_WORK = (): void => undefined;
const REQUEST_ID = "00000000-0000-4000-8000-000000000000";

/** The order of design/mocks/kit/demo.html, section "messages". */
function Notices(): ReactElement {
  const text = useText();
  const tryAgain = text("action.try_again");
  return (
    <Sample title="Notices, empty, loading, error">
      <div className={classes(styles["grid"], styles["wide"])}>
        <NoticeBar tone="info" title="TEST info: the library has no guide.">
          The app cannot cite a rule for this year.
        </NoticeBar>
        <NoticeBar tone="warning" title="TEST warning: 1 value is unclear.">
          Look at the paper and enter the amount.
        </NoticeBar>
        <NoticeBar
          tone="danger"
          title="TEST-Scan.jpg is not in your vault."
          actions={<Button size="small">{tryAgain}</Button>}
        >
          The connection stopped. Add the file again.
        </NoticeBar>
        <NoticeBar tone="success" title="TEST success: all values are checked.">
          This paper is ready.
        </NoticeBar>
      </div>
      <NoticeBar
        slim
        tone="info"
        title="No connection."
        actions={
          <Button kind="quiet" size="small">
            {tryAgain}
          </Button>
        }
      >
        The state is from 00:00.
      </NoticeBar>
      <div className={styles["grid"]}>
        <EmptyState
          title="No documents yet"
          action={<Button kind="primary">Upload documents</Button>}
        >
          Papers of earlier years help too.
        </EmptyState>
        <Skeleton title="Reading TEST-Scan.jpg">
          You can leave this page.
        </Skeleton>
        <ErrorPanel
          title="This part cannot be shown."
          error={{ code: "internal_error", requestId: REQUEST_ID }}
          onTryAgain={NO_WORK}
        />
      </div>
    </Sample>
  );
}

function MoreStates(): ReactElement {
  return (
    <Sample title="More states of panels">
      <div className={styles["grid"]}>
        <EmptyState level={3} title="TEST: no match for the filter" />
        <ErrorPanel
          level={3}
          title="TEST: an error without a request ID"
          error={{ code: "network" }}
          onTryAgain={NO_WORK}
        />
        <Skeleton rows={4} size="normal" />
        <Skeleton rows={2} size="large" />
      </div>
    </Sample>
  );
}

function Bars(): ReactElement {
  return (
    <Sample title="Progress and cost">
      <div className={classes(styles["grid"], styles["wide"])}>
        <Meter
          label="75% of CHF 0.04 used this month"
          text="used CHF 0.01, reserved CHF 0.02"
          parts={[{ percent: 25 }, { percent: 50, look: "lines" }]}
        />
        <Progress
          checkedByUser
          label="Values checked"
          text="9 of 23"
          value={9}
          max={23}
        />
        <Progress label="TEST pages read" text="0 of 0" value={0} max={0} />
      </div>
    </Sample>
  );
}

function Switches(): ReactElement {
  const text = useText();
  const showToast = useToast();
  const open = { label: "Open", icon: "document", href: "#TEST-open" } as const;
  const remove = {
    label: text("action.delete"),
    icon: "delete",
    danger: true,
    onAction: () => {
      showToast("TEST deleted", "delete");
    },
  } as const;
  const change = {
    label: "Change details",
    icon: "edit",
    onAction: () => {
      showToast("TEST changed", "edit");
    },
  } as const;
  return (
    <Sample title="Tabs, menu, disclosure, tooltip">
      <Tabs
        label="Documents"
        tabs={[
          { id: "all", label: "All", count: 28, content: <p>TEST all</p> },
          { id: "sum", label: "Amounts", content: <p>TEST amounts</p> },
          { id: "none", label: "Empty", count: 0, content: <p>TEST none</p> },
        ]}
      />
      <LinkTabs
        label="Year"
        current="#TEST-overview"
        links={[
          { href: "#TEST-overview", label: "Overview" },
          { href: "#TEST-checklist", label: "Checklist", count: 2 },
          { href: "#TEST-guide", label: "Fill guide" },
        ]}
      />
      <div>
        <Disclosure title="Income" side="CHF 0.03">
          <p>Text inside.</p>
        </Disclosure>
        <Disclosure startsOpen title="TEST open">
          <p>Text inside the open one.</p>
        </Disclosure>
      </div>
      <div className={page["row"]}>
        <Menu
          label="Actions for TEST.pdf"
          groups={[{ entries: [open, change] }, { entries: [remove] }]}
        />
        <Menu
          look="text"
          label="TEST actions"
          groups={[
            { title: "TEST title", entries: [open] },
            { title: "TEST other title", entries: [change, remove] },
          ]}
        />
        <Tooltip text="Cost of a run that is not finished yet.">
          <Button kind="quiet">Reserved</Button>
        </Tooltip>
      </div>
    </Sample>
  );
}

function ToastSamples(): ReactElement {
  const showToast = useToast();
  return (
    <Sample title="Toast">
      <div className={page["row"]}>
        <Button
          onPress={() => {
            showToast("Saved");
          }}
        >
          Show a toast
        </Button>
        <Button
          onPress={() => {
            showToast(
              "TEST: copied. Other programs can read the clipboard.",
              "copy",
            );
          }}
        >
          Show a long toast
        </Button>
      </div>
    </Sample>
  );
}

/** Notices, loading states, menus and tabs with all their states. */
export function NoticeSamples(): ReactElement {
  return (
    <>
      <Notices />
      <MoreStates />
      <Bars />
      <Switches />
      <ToastSamples />
    </>
  );
}
