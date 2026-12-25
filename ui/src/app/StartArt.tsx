import type { ReactElement } from "react";
import styles from "./StartArt.module.css";

/** x, y, width and height of each grey line of the paper. */
const WORDS = [
  [47, 50, 158, 14],
  [47, 77, 100, 9],
  [47, 98, 72, 9],
  [47, 126, 146, 10],
  [47, 144, 180, 10],
  [47, 161, 124, 10],
  [47, 202, 222, 20],
  [47, 457, 460, 10],
  [47, 474, 520, 10],
  [47, 550, 480, 10],
  [47, 568, 520, 10],
] as const;

const ROWS = [240, 281, 321, 362, 402] as const;

/**
 * A paper and an empty field. Only a drawing: it shows no words and no numbers, because they would look
 * like data of a person. The field is dashed, because nobody has checked a value here.
 */
export function StartArt(): ReactElement {
  return (
    <div className={styles["art"]} aria-hidden="true">
      <svg className={styles["paper"]} viewBox="0 0 672 950" data-theme="light">
        <rect
          className={styles["sheet"]}
          x="1"
          y="1"
          width="670"
          height="948"
        />
        {WORDS.map(([x, y, width, height]) => (
          <rect
            key={y}
            className={styles["words"]}
            {...{ x, y, width, height }}
          />
        ))}
        {ROWS.map((y) => (
          <g key={y}>
            <rect
              className={styles["row"]}
              x="48"
              y={y}
              width="565"
              height="40"
            />
            <rect
              className={styles["words"]}
              x="59"
              y={y + 15}
              width="16"
              height="10"
            />
            <rect
              className={styles["words"]}
              x="112"
              y={y + 15}
              width="180"
              height="10"
            />
          </g>
        ))}
      </svg>
      <div className={styles["field"]} />
    </div>
  );
}
