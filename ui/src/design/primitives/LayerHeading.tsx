import { type ReactElement, useEffect, useRef } from "react";
import styles from "./LayerHeading.module.css";

const FIELD =
  "input:enabled:not([type=hidden]), select:enabled, textarea:enabled";

export interface LayerHeadingProps {
  /** The layer has its name from the element with this ID. */
  id: string;
  children: string;
  focusField: boolean;
  /** False while the layer fades out. It can open again before it is gone, and then it needs the focus again. */
  isOpen: boolean;
}

/**
 * The heading of a dialog or a side panel. It gets the first focus, or the first field does. So the
 * first focus is never on a button, and never on the dangerous one (part 08, section 14).
 */
export function LayerHeading({
  id,
  children,
  focusField,
  isOpen,
}: LayerHeadingProps): ReactElement {
  const ref = useRef<HTMLHeadingElement>(null);
  // No layout effect: a side panel below would still take the focus back, because React Aria does not
  // know the new layer yet.
  useEffect(() => {
    if (!isOpen) return undefined;
    const heading = ref.current;
    const layer = heading?.closest("section");
    const field = focusField
      ? layer?.querySelector<HTMLElement>(FIELD)
      : undefined;
    const first = field ?? heading;
    // The layer is already in the window. Without the option, iOS moves the page behind it.
    const takeFocus = (): void => first?.focus({ preventScroll: true });
    takeFocus();
    // Above a side panel that a menu has opened, React Aria moves the focus on to the first button at once.
    // It knows the new layer in the next frame.
    if (document.activeElement === first) return undefined;
    const frame = requestAnimationFrame(takeFocus);
    return () => {
      cancelAnimationFrame(frame);
    };
  }, [focusField, isOpen]);
  return (
    <h2 ref={ref} id={id} tabIndex={-1} className={styles["heading"]}>
      {children}
    </h2>
  );
}
