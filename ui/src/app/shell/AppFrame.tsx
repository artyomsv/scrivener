import type { ReactElement, ReactNode } from "react";
import { Frame } from "./Frame";
import type { FrameKind } from "./frameOf";
import { PublicHeader, WelcomeHeader } from "./PublicHeader";

export interface AppFrameProps {
  kind: FrameKind;
  children: ReactNode;
}

/** The frame of the open page. See frameOf. */
export function AppFrame({ kind, children }: AppFrameProps): ReactElement {
  return (
    <Frame header={kind === "welcome" ? <WelcomeHeader /> : <PublicHeader />}>
      {children}
    </Frame>
  );
}
