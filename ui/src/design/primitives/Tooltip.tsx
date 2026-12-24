import type { ReactElement } from "react";
import { Tooltip as AriaTooltip, TooltipTrigger } from "react-aria-components";
import styles from "./Tooltip.module.css";

export interface TooltipProps {
  /** Never something that a person needs: a finger on a screen does not open a tooltip. */
  text: string;
  /** A button or a link of this folder. It opens the tooltip with the pointer and the focus. */
  children: ReactElement;
}

/** React Aria closes it when the page scrolls. So a name or a reason also stands in the control. */
export function Tooltip({ text, children }: TooltipProps): ReactElement {
  return (
    <TooltipTrigger delay={300}>
      {children}
      <AriaTooltip
        className={styles["tooltip"] ?? ""}
        offset={6}
        // React Aria writes its own z-index beside the element.
        style={{ zIndex: "var(--z-toast)" }}
      >
        {text}
      </AriaTooltip>
    </TooltipTrigger>
  );
}
