import {
  type ReactElement,
  type Ref,
  useEffect,
  useImperativeHandle,
  useRef,
} from "react";
import { classes } from "../design/classes";
import { Disclosure } from "../design/primitives/Disclosure";
import { formatDay } from "../i18n/format";
import { useText } from "../i18n/useText";
import { qrSquares } from "./qrSquares";
import type { PaperKey } from "./recoveryKey";
import styles from "./RecoveryKeySheet.module.css";

export interface PaperSheet {
  put: (key: PaperKey) => void;
}

export interface RecoveryKeySheetProps {
  ref: Ref<PaperSheet>;
  /** "appName" of GET /api/public-config. */
  appName: string;
  /** Null: nobody knows how many keys were before this one. Then only the day stands on the paper. */
  keyNumber: number | null;
  /** When the key was made, as a UTC time. */
  madeAt: string;
}

const GROUPS = 8;
/** A reader needs 4 empty squares on each side. */
const EDGE = 4;

function draw(picture: SVGSVGElement | null, text: string): void {
  const { size, path } = qrSquares(text);
  const side = String(size + 2 * EDGE);
  const start = String(-EDGE);
  picture?.setAttribute("viewBox", `${start} ${start} ${side} ${side}`);
  picture?.firstElementChild?.setAttribute("d", path);
}

/** The print window proposes the title of the page as the name of a PDF file. */
function useTitle(title: string): void {
  useEffect(() => {
    const before = document.title;
    document.title = title;
    return () => {
      // After a change of the language, the page has already set its own title again.
      if (document.title === title) document.title = before;
    };
  }, [title]);
}

function QrCode({
  ref,
  className,
}: {
  ref: Ref<SVGSVGElement>;
  className: string | undefined;
}): ReactElement {
  const text = useText();
  return (
    <figure className={classes(styles["picture"], className)}>
      <svg
        ref={ref}
        className={styles["qr"]}
        // A camera reads only dark squares on a light ground.
        data-theme="light"
        role="img"
        aria-label={text("recovery_key.qr")}
        shapeRendering="crispEdges"
      >
        <path fill="currentColor" />
      </svg>
      <figcaption>{text("recovery_key.qr_for_app")}</figcaption>
    </figure>
  );
}

/**
 * Shows a new recovery key, for the screen and for paper. While it is there, the browser prints only the
 * sheet. As with the vault code, the key goes past React into the page. There is no button to copy it
 * (part 08, section 5).
 */
export function RecoveryKeySheet({
  ref,
  appName,
  keyNumber,
  madeAt,
}: RecoveryKeySheetProps): ReactElement {
  const text = useText();
  const groups = useRef<HTMLParagraphElement>(null);
  const check = useRef<HTMLSpanElement>(null);
  const picture = useRef<SVGSVGElement>(null);
  const phonePicture = useRef<SVGSVGElement>(null);
  useTitle(text("recovery_key.name"));

  useImperativeHandle(
    ref,
    () => ({
      put: ({ words, qr }) => {
        const parts = words.split("-");
        [...(groups.current?.children ?? [])].forEach((group, index) => {
          group.textContent = parts[index] ?? "";
        });
        if (check.current !== null) {
          check.current.textContent = parts[GROUPS] ?? "";
        }
        draw(picture.current, qr);
        draw(phonePicture.current, qr);
      },
    }),
    [],
  );

  return (
    <>
      <section
        className={styles["sheet"]}
        data-theme="light"
        aria-label={text("recovery_key.name")}
      >
        <div className={styles["head"]}>
          <h3>{text("recovery_key.sheet", { app: appName })}</h3>
          <p>
            {keyNumber === null
              ? formatDay(madeAt)
              : text("recovery_key.number", {
                  number: keyNumber,
                  day: formatDay(madeAt),
                })}
          </p>
        </div>
        <div className={styles["key"]}>
          <div>
            <p ref={groups} className={styles["groups"]} translate="no">
              {Array.from({ length: GROUPS }, (_, group) => (
                <span key={group} />
              ))}
            </p>
            <p className={styles["check"]}>
              {text("recovery_key.check_group")}{" "}
              <span ref={check} translate="no" />
            </p>
          </div>
          <QrCode ref={picture} className={styles["wide"]} />
        </div>
        <p>
          {text("recovery_key.keep")}
          <br />
          <strong>{text("warning.all_keys_lost")}</strong>
        </p>
      </section>
      <div className={styles["phone"]}>
        <Disclosure title={text("recovery_key.show_qr")}>
          <QrCode ref={phonePicture} className={styles["large"]} />
        </Disclosure>
      </div>
    </>
  );
}
