import type { ReactElement } from "react";
import { useText } from "../../i18n/useText";
import { Icon } from "./Icon";
import styles from "./Stepper.module.css";

export interface StepperProps {
  /** The names of all steps, in their order. */
  steps: readonly string[];
  /** The open step. The first one is 1. */
  current: number;
}

type StepState = "done" | "now" | "open";

/** Where the person is in a way with some steps, with words and not only with bars. */
export function Stepper({ steps, current }: StepperProps): ReactElement {
  const text = useText();
  const stateOf = (number: number): StepState => {
    if (number === current) return "now";
    return number < current ? "done" : "open";
  };
  const spoken: Readonly<Record<StepState, string>> = {
    done: text("stepper.done"),
    now: "",
    open: "",
  };
  return (
    <div className={styles["stepper"]}>
      <p className={styles["count"]}>
        {text("stepper.count", { number: current, count: steps.length })}
        <span
          className={styles["name"]}
        >{`: ${steps[current - 1] ?? ""}`}</span>
      </p>
      <div className={styles["bars"]} aria-hidden="true">
        {steps.map((name, index) => (
          <i key={name} data-state={stateOf(index + 1)} />
        ))}
      </div>
      <ol className={styles["steps"]} aria-label={text("stepper.steps")}>
        {steps.map((name, index) => {
          const state = stateOf(index + 1);
          return (
            <li
              key={name}
              data-state={state}
              aria-current={state === "now" ? "step" : undefined}
            >
              <span className={styles["number"]} aria-hidden="true">
                {state === "done" ? (
                  <Icon name="tick" size="small" />
                ) : (
                  index + 1
                )}
              </span>
              <span>
                {name}
                {spoken[state] !== "" && (
                  <span className={styles["spoken"]}>
                    {`, ${spoken[state]}`}
                  </span>
                )}
              </span>
            </li>
          );
        })}
      </ol>
    </div>
  );
}
