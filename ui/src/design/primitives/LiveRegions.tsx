import {
  createContext,
  type ReactElement,
  type ReactNode,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
} from "react";
import styles from "./LiveRegions.module.css";

/** "assertive" interrupts the screen reader. Only for the lock warning and errors that stop work. */
export type Urgency = "polite" | "assertive";

/** Takes a function that forgets all texts. Returns the end of the registration. */
export type ForgetPort = (forget: () => void) => () => void;

interface Message {
  id: number;
  text: string;
  urgency: Urgency;
  lang: string | undefined;
}

interface Announcer {
  /** "lang" only if the text is not in the language of the page. */
  announce: (text: string, urgency?: Urgency, lang?: string) => void;
  /** Reads the text once for all parts that load at the same time. Returns the end of the loading. */
  startLoading: (text: string) => () => void;
}

/** A shorter wait shows and says nothing (part 08, section 6.3). */
export const LOADING_AFTER_MS = 200;
/** A part that starts to load so soon after the last one belongs to the same loading. */
const SAME_LOADING_MS = 1000;
/** Then a person who reads the page does not meet an old message. */
const MESSAGE_MS = 7000;

const AnnouncerContext = createContext<Announcer | null>(null);

/** Speaks through the live regions of the app (part 08, section 19). */
export function useAnnouncer(): Announcer {
  const announcer = useContext(AnnouncerContext);
  if (announcer === null) throw new Error("No LiveRegions around this part");
  return announcer;
}

interface Loading {
  parts: number;
  isSaid: boolean;
  timer?: ReturnType<typeof setTimeout>;
}

/**
 * The one polite and the one assertive region of the app. They are in the page from the start,
 * because a screen reader does not read a region that arrives together with its text.
 */
export function LiveRegions({
  children,
  onForget,
}: {
  children: ReactNode;
  /** A message can name a record, and it stays in the page for some seconds. */
  onForget?: ForgetPort | undefined;
}): ReactElement {
  const [messages, setMessages] = useState<readonly Message[]>([]);
  const lastId = useRef(0);
  const loading = useRef<Loading>({ parts: 0, isSaid: false });

  const announce = useCallback(
    (text: string, urgency: Urgency = "polite", lang?: string) => {
      lastId.current += 1;
      const id = lastId.current;
      // Each message is a new element, so the same text is read again.
      setMessages((old) => [...old, { id, text, urgency, lang }]);
      setTimeout(() => {
        setMessages((old) => old.filter((message) => message.id !== id));
      }, MESSAGE_MS);
    },
    [],
  );

  useEffect(
    () =>
      onForget?.(() => {
        setMessages([]);
      }),
    [onForget],
  );

  const startLoading = useCallback(
    (text: string) => {
      const state = loading.current;
      state.parts += 1;
      if (state.parts === 1) {
        clearTimeout(state.timer);
        if (!state.isSaid) {
          state.timer = setTimeout(() => {
            state.isSaid = true;
            announce(text);
          }, LOADING_AFTER_MS);
        }
      }
      return () => {
        state.parts -= 1;
        if (state.parts > 0) return;
        clearTimeout(state.timer);
        state.timer = setTimeout(() => {
          state.isSaid = false;
        }, SAME_LOADING_MS);
      };
    },
    [announce],
  );

  const announcer = useMemo(
    () => ({ announce, startLoading }),
    [announce, startLoading],
  );
  const of = (urgency: Urgency) =>
    messages
      .filter((message) => message.urgency === urgency)
      .map(({ id, text, lang }) => (
        <p key={id} lang={lang}>
          {text}
        </p>
      ));
  // React Aria hides the page behind a dialog, but not an element with "data-live-announcer".
  return (
    <AnnouncerContext value={announcer}>
      {children}
      <div className={styles["regions"]} data-live-announcer="true">
        <div role="status" aria-atomic="false">
          {of("polite")}
        </div>
        <div role="alert" aria-atomic="false">
          {of("assertive")}
        </div>
      </div>
    </AnnouncerContext>
  );
}
