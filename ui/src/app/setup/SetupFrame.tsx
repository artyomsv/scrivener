import { type ReactElement, type ReactNode, useEffect, useRef } from "react";
import { classes } from "../../design/classes";
import { Link } from "../../design/primitives/Link";
import { useAnnouncer } from "../../design/primitives/LiveRegions";
import { Stepper } from "../../design/primitives/Stepper";
import { useText } from "../../i18n/useText";
import styles from "./SetupFrame.module.css";
import { StopSetup } from "./StopSetup";

/** The six steps of part 08, page P02, in their order. */
const STEPS = [
  "setup.privacy",
  "setup.code",
  "setup.check_code",
  "setup.recovery_key",
  "setup.check_key",
  "setup.warning",
];

/** The part that waits for the service. */
export const LOADING = "LOADING";

export interface SetupFrameProps {
  /** The first step is 1. */
  step: number;
  /** Names what the step shows now. Each new part moves the focus to the heading. */
  part: string;
  /** The heading of the step. It gets the focus at each change. */
  title: string;
  /** The heading is one large sentence that nobody can miss. */
  isLarge?: boolean;
  children?: ReactNode;
  /** The form is gone until a new try is possible. */
  isWaiting?: boolean;
  /** The button of the step. */
  footer?: ReactNode;
  /** Goes on below the content. A form there has its own footer. */
  form?: ReactNode;
  /** The heading and the points beside the step. */
  aside?: { title: string; points: readonly string[] };
  /** The first page of the admin pages, for a user with a role. */
  adminPath?: `/${string}` | undefined;
  /** The logout starts, or the person is back. */
  onLeaving: (isLeaving: boolean, isLate?: boolean) => void;
}

/**
 * What stands around each step of the set-up. It must stay in the page from step to step: only then does
 * it see the change. The button of the old part is gone, so the focus needs a new place.
 */
export function SetupFrame({
  step,
  part,
  title,
  isLarge = false,
  isWaiting = false,
  children,
  footer,
  form,
  aside,
  adminPath,
  onLeaving,
}: SetupFrameProps): ReactElement {
  const text = useText();
  const { announce } = useAnnouncer();
  const heading = useRef<HTMLHeadingElement>(null);
  const count = text("stepper.count", { number: step, count: STEPS.length });
  const spoken = `${count}: ${text(STEPS[step - 1] ?? "")}`;
  const shown = useRef({ step, part });
  const section = useRef<HTMLElement>(null);
  /** The part that waits for a new try. */
  const waiting = useRef<string>(null);
  const waitOver = text("unlock.again_now");

  useEffect(() => {
    const before = shown.current;
    if (before.part === part) return;
    shown.current = { step, part };
    if (before.part === LOADING) {
      // At the start of the page, the end of the loading is no step of the person.
      if (document.activeElement !== heading.current) return;
      // The heading has the focus already, so nobody would hear its new words.
      announce(`${spoken}. ${title}`);
      return;
    }
    heading.current?.focus();
    if (before.step !== step) announce(spoken);
  }, [step, part, spoken, title, announce]);

  // The field goes away and comes back, and the focus must not get lost.
  useEffect(() => {
    const before = waiting.current;
    waiting.current = isWaiting ? part : null;
    if (isWaiting) {
      if (before !== part) heading.current?.focus();
      return;
    }
    // Another step is open now, so the end of the wait is no news.
    if (before !== part) return;
    announce(waitOver);
    // The focus was on a button that is gone.
    if (document.activeElement !== document.body) return;
    section.current
      ?.querySelector<HTMLInputElement>("form input:not([readonly])")
      ?.focus();
  }, [isWaiting, part, announce, waitOver]);

  return (
    <div className={styles["setup"]}>
      <div className={styles["way"]}>
        <h1>{text("page.setup.title")}</h1>
        <Stepper steps={STEPS.map((key) => text(key))} current={step} />
        <div className={styles["leave"]}>
          <StopSetup part={part} onLeaving={onLeaving} />
          {adminPath !== undefined && (
            <Link href={adminPath}>{text("nav.admin")}</Link>
          )}
        </div>
      </div>
      <section ref={section} className={styles["step"]} aria-label={count}>
        <div className={classes(styles["body"], isLarge && styles["large"])}>
          <h2 ref={heading} tabIndex={-1}>
            {title}
          </h2>
          {children}
        </div>
        {form}
        {footer !== undefined && (
          <div className={styles["footer"]}>{footer}</div>
        )}
      </section>
      {aside !== undefined && (
        <aside className={styles["aside"]}>
          <h2>{aside.title}</h2>
          <ul>
            {aside.points.map((point) => (
              <li key={point}>{point}</li>
            ))}
          </ul>
        </aside>
      )}
    </div>
  );
}
