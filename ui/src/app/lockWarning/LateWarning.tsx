import { lazy, type ReactElement, Suspense } from "react";
import type { LockWarningProps } from "./LockWarning";

const Late = lazy(async () => ({
  default: (await import("./LockWarning")).LockWarning,
}));

/** Planted fault: the warning asks for its file at the moment of need. */
export function LockWarning(props: LockWarningProps): ReactElement | null {
  return props.isOpen ? (
    <Suspense>
      <Late {...props} />
    </Suspense>
  ) : null;
}
