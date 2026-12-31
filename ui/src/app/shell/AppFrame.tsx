import type { ReactElement, ReactNode } from "react";
import type {
  LockDoubt,
  LockView,
  VaultActions,
} from "../../design/domain/LockState";
import type { VaultTimes } from "../../design/domain/vaultEnd";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { Frame } from "./Frame";
import styles from "./Frame.module.css";
import type { FrameKind } from "./frameOf";
import type { ShellParts } from "./loadShell";
import { navigationFor, type NavigationFacts, UNLOCK_PATH } from "./navigation";
import { PublicHeader, StartHeader, WelcomeHeader } from "./PublicHeader";
import { mostImportant, type ShellNotice } from "./shellNotice";
import type { NavNotes } from "./SideNavigation";

/** What the shell shows around a page. Without a value from the service, a number is not there. */
export interface ShellFacts extends NavigationFacts {
  actions: VaultActions;
  times?: VaultTimes | undefined;
  lockDoubt?: LockDoubt | undefined;
  notes?: NavNotes | undefined;
  notices?: readonly ShellNotice[] | undefined;
}

export interface AppFrameProps {
  kind: FrameKind;
  /** Undefined as long as nobody knows the user. */
  shell?: ShellFacts | undefined;
  /** Undefined until the file of the shell is there. */
  parts?: ShellParts | undefined;
  /** Below a page without navigation. */
  footer?: ReactNode;
  children: ReactNode;
}

function vaultOf({
  page,
  user,
  times,
  lockDoubt,
}: ShellFacts): LockView | undefined {
  switch (user.appState) {
    case "OPEN":
      return { state: "open", times };
    case "LOCKED":
      // The unlock page has its own button.
      return {
        state: "locked",
        unlockPath: page.path === UNLOCK_PATH ? undefined : UNLOCK_PATH,
        doubt: lockDoubt,
      };
    case "CLOSING":
      return { state: "locked" };
    default:
      return undefined;
  }
}

function ShellNoticeBar({
  notices,
}: {
  notices: readonly ShellNotice[];
}): ReactElement | null {
  const notice = mostImportant(notices);
  if (notice === undefined) return null;
  const { kind, tone, title, help = "", actions } = notice;
  return (
    <div className={styles["notice"]}>
      <NoticeBar key={kind} slim tone={tone} title={title} actions={actions}>
        {help}
      </NoticeBar>
    </div>
  );
}

/** The frames without navigation. */
const HEADERS: Partial<Record<FrameKind, ReactElement>> = {
  start: <StartHeader />,
  welcome: <WelcomeHeader />,
  public: <PublicHeader />,
};

/** The frame of the open page. See frameOf. */
export function AppFrame({
  kind,
  shell,
  parts,
  footer,
  children,
}: AppFrameProps): ReactElement {
  const header =
    kind === "public" && shell !== undefined && parts === undefined ? (
      <StartHeader />
    ) : (
      HEADERS[kind]
    );
  if (header !== undefined || shell === undefined) {
    return (
      <Frame header={header ?? <PublicHeader />} after={footer}>
        {children}
      </Frame>
    );
  }
  if (parts === undefined) {
    return <Frame header={<StartHeader />}>{children}</Frame>;
  }
  const { SideNavigation, TabBar } = parts;
  const navigation = navigationFor(shell);
  return (
    <Frame
      look="side"
      header={
        <SideNavigation
          navigation={navigation}
          notes={shell.notes ?? {}}
          vault={vaultOf(shell)}
          actions={shell.actions}
        />
      }
      notice={<ShellNoticeBar notices={shell.notices ?? []} />}
      after={<TabBar navigation={navigation} />}
    >
      {children}
    </Frame>
  );
}
