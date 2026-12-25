import type { ReactElement, ReactNode } from "react";
import { useText } from "../../i18n/useText";
import { ErrorBoundary } from "./ErrorBoundary";
import { ErrorPanel } from "./ErrorPanel";

export interface PanelBoundaryProps {
  children: ReactNode;
  level?: 2 | 3;
}

/** Around one part of a page, for example the page viewer. The other parts stay (part 08, section 2.5). */
export function PanelBoundary({
  children,
  level = 2,
}: PanelBoundaryProps): ReactElement {
  const text = useText();
  return (
    <ErrorBoundary
      fallback={({ requestId }, tryAgain) => (
        <ErrorPanel
          level={level}
          title={text("screen.part_failed")}
          error={{ code: "internal_error", requestId }}
          onTryAgain={tryAgain}
        />
      )}
    >
      {children}
    </ErrorBoundary>
  );
}
