import type { ReactElement, ReactNode } from "react";
import { Frame } from "../shell/Frame";
import { PublicHeader } from "../shell/PublicHeader";

/** The page around an error screen that has no shell. */
export function ScreenFrame({
  children,
}: {
  children: ReactNode;
}): ReactElement {
  return <Frame header={<PublicHeader />}>{children}</Frame>;
}
