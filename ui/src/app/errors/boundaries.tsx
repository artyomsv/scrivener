import type { ReactElement, ReactNode } from "react";
import { ErrorBoundary } from "../../design/primitives/ErrorBoundary";
import {
  MissingShellScreen,
  NewVersionScreen,
  PageErrorScreen,
  ProgramErrorScreen,
} from "./pageScreens";
import { MISSING_FILE } from "./missingFile";
import { ScreenFrame } from "./ScreenFrame";

// The levels root and route of part 08, section 2.5. The level panel is design/primitives/PanelBoundary.

export interface RootBoundaryProps {
  children: ReactNode;
  onLoadAgain: () => void;
  onLock: () => Promise<void>;
}

/** Around the shell. Without the shell, a screen gets the frame. */
export function RootBoundary({
  children,
  onLoadAgain,
  onLock,
}: RootBoundaryProps): ReactElement {
  return (
    <ErrorBoundary
      fallback={(trace) => (
        <ScreenFrame>
          {trace.name === MISSING_FILE ? (
            <MissingShellScreen onLoadAgain={onLoadAgain} onLock={onLock} />
          ) : (
            <ProgramErrorScreen
              trace={trace}
              onLoadAgain={onLoadAgain}
              onLock={onLock}
            />
          )}
        </ScreenFrame>
      )}
    >
      {children}
    </ErrorBoundary>
  );
}

export interface RouteBoundaryProps {
  children: ReactNode;
  onLoadAgain: () => void;
  onHome: () => void;
}

/** Around one page, inside the shell. The router gives it the path as its key, so another page starts new. */
export function RouteBoundary({
  children,
  onLoadAgain,
  onHome,
}: RouteBoundaryProps): ReactElement {
  return (
    <ErrorBoundary
      fallback={(trace, tryAgain) =>
        trace.name === MISSING_FILE ? (
          <NewVersionScreen onLoadAgain={onLoadAgain} />
        ) : (
          <PageErrorScreen onTryAgain={tryAgain} onHome={onHome} />
        )
      }
    >
      {children}
    </ErrorBoundary>
  );
}
