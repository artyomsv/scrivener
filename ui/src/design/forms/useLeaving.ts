import { use, useEffect, useRef, useState } from "react";
import { PageExitContext } from "./pageExit";

interface Task {
  run: () => void;
  /** The person stays. */
  stop?: () => void;
}

/** Runs a task when the state that was set with it is on the page. After a lock it does not run. */
export function useNextTask(): (run: () => void) => void {
  const [task, setTask] = useState<Task | null>(null);
  useEffect(() => {
    task?.run();
  }, [task]);
  return (run) => {
    setTask({ run });
  };
}

export interface LeaveState {
  /** The question is open. */
  isAsking: boolean;
  onStay: () => void;
  onLeave: () => void;
}

export interface Leaving {
  /** Goes at once, or asks before if there is unsaved input. While the form is saved, it waits. */
  leave: (go: () => void) => void;
  question: LeaveState;
  /** The person wants to leave, and the form is still saved. */
  isWaiting: boolean;
}

export interface FormLeaving extends Leaving {
  /** After a good answer. Gives the way that waited for it. */
  onSaved: () => (() => void) | undefined;
  /** After a refusal. The way that waited for the answer asks now. */
  onRefused: () => void;
}

export interface LeavingOptions {
  isUnsaved: boolean;
  isSaving: boolean;
  /** Takes the input away. */
  drop: () => void;
}

function askBrowser(event: BeforeUnloadEvent): void {
  event.preventDefault();
}

/**
 * "Leave without saving?" (part 08, section 16), for the buttons of the form and for each way to another
 * page. For a reload or a closed tab, the browser asks with its own words. A lock takes the form out of
 * the page, and with it both questions.
 *
 * While the form is saved, nobody knows if the input will be lost. So the way out waits for the answer.
 */
export function useLeaving({
  isUnsaved,
  isSaving,
  drop,
}: LeavingOptions): FormLeaving {
  const [task, setTask] = useState<Task | null>(null);
  const waiting = useRef<Task | null>(null);
  const [isWaiting, setWaiting] = useState(false);
  const runNext = useNextTask();
  const exit = use(PageExitContext);

  useEffect(() => {
    if (!isUnsaved) return undefined;
    return exit?.hold((run, stop) => {
      const asked: Task = { run, stop };
      if (isSaving) {
        waiting.current = asked;
        setWaiting(true);
      } else setTask(asked);
      return () => {
        setTask((task) => (task === asked ? null : task));
        if (waiting.current !== asked) return;
        waiting.current = null;
        setWaiting(false);
      };
    });
  }, [exit, isSaving, isUnsaved]);

  useEffect(() => {
    if (!isUnsaved) return undefined;
    window.addEventListener("beforeunload", askBrowser);
    return () => {
      window.removeEventListener("beforeunload", askBrowser);
    };
  }, [isUnsaved]);

  /** Gives the way that waited, and ends the wait. */
  function endWait(): Task | null {
    const next = waiting.current;
    waiting.current = null;
    setWaiting(false);
    return next;
  }

  return {
    isWaiting,
    leave: (go) => {
      if (isSaving) {
        waiting.current = { run: go };
        setWaiting(true);
      } else if (isUnsaved) setTask({ run: go });
      else go();
    },
    onSaved: () => endWait()?.run,
    onRefused: () => {
      setTask(endWait());
    },
    question: {
      isAsking: task !== null,
      onStay: () => {
        setTask(null);
        task?.stop?.();
      },
      onLeave: () => {
        setTask(null);
        // Else the browser asks a second time when "go" loads another page.
        drop();
        if (task !== null) runNext(task.run);
      },
    },
  };
}
