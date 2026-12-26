import {
  createContext,
  type ReactElement,
  type ReactNode,
  useCallback,
  useContext,
  useEffect,
  useRef,
  useState,
} from "react";
import { useText } from "../../i18n/useText";
import type { IconName } from "./Icon";
import { type ForgetPort, useAnnouncer } from "./LiveRegions";
import { Toast } from "./Toast";
import styles from "./Toasts.module.css";

const MAX_TOASTS = 3;

interface ToastEntry {
  id: number;
  text: string;
  icon: IconName;
}

export type ShowToast = (text: string, icon?: IconName) => void;

const ToastContext = createContext<ShowToast | null>(null);

/**
 * Confirms something small that the user did, for example "Saved". For an error, a loss of data or
 * a decision there are ErrorPanel, NoticeBar and the dialogs (part 08, section 6.4).
 */
export function useToast(): ShowToast {
  const showToast = useContext(ToastContext);
  if (showToast === null) throw new Error("No Toasts around this part");
  return showToast;
}

/** Remembers the element that had the focus before it came into this one. */
function useFocusBefore(element: { current: HTMLElement | null }) {
  const before = useRef<HTMLElement | null>(null);
  useEffect(() => {
    const { current } = element;
    if (current === null) return undefined;
    function remember({ relatedTarget }: FocusEvent): void {
      if (!(relatedTarget instanceof HTMLElement)) return;
      if (current?.contains(relatedTarget) === true) return;
      before.current = relatedTarget;
    }
    current.addEventListener("focusin", remember);
    return () => {
      current.removeEventListener("focusin", remember);
    };
  }, [element]);
  return before;
}

/** The place of all toasts. It stands inside LiveRegions, because the polite region reads them. */
export function Toasts({
  children,
  onForget,
}: {
  children: ReactNode;
  /** A toast can name a record. This gets the function that takes all toasts away. */
  onForget?: ForgetPort | undefined;
}): ReactElement {
  const text = useText();
  const { announce } = useAnnouncer();
  const [toasts, setToasts] = useState<readonly ToastEntry[]>([]);
  const lastId = useRef(0);
  const place = useRef<HTMLElement>(null);
  const focusBefore = useFocusBefore(place);

  useEffect(
    () =>
      onForget?.(() => {
        setToasts([]);
      }),
    [onForget],
  );

  const showToast = useCallback<ShowToast>(
    (message, icon = "tick") => {
      lastId.current += 1;
      const entry = { id: lastId.current, text: message, icon };
      const hasFocus = place.current?.contains(document.activeElement) === true;
      // A toast with the focus stays, so then no toast is pushed out.
      setToasts((old) => [...old, entry].slice(hasFocus ? 0 : -MAX_TOASTS));
      announce(message);
    },
    [announce],
  );

  function remove(id: number): void {
    setToasts((old) => old.filter((toast) => toast.id !== id));
  }

  // React Aria hides the page behind a dialog, but not an element with "data-react-aria-top-layer".
  return (
    <ToastContext value={showToast}>
      {children}
      <section
        ref={place}
        className={styles["toasts"]}
        aria-label={text("notice.messages")}
        hidden={toasts.length === 0}
        data-react-aria-top-layer="true"
      >
        <ul>
          {toasts.map(({ id, text: message, icon }) => (
            <Toast
              key={id}
              icon={icon}
              onTimeUp={() => {
                remove(id);
              }}
              onClose={() => {
                focusBefore.current?.focus({ preventScroll: true });
                remove(id);
              }}
            >
              {message}
            </Toast>
          ))}
        </ul>
      </section>
    </ToastContext>
  );
}
