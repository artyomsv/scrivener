import { useEffect, useState } from "react";

interface Task {
  run: () => void;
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
  /** Goes at once, or asks before if there is unsaved input. */
  leave: (go: () => void) => void;
  question: LeaveState;
}

function askBrowser(event: BeforeUnloadEvent): void {
  event.preventDefault();
}

/**
 * "Leave without saving?" (part 08, section 16). For a reload or a closed tab, the browser asks with
 * its own words. A lock takes the form out of the page, and with it both questions.
 */
export function useLeaving(isUnsaved: boolean, drop: () => void): Leaving {
  const [task, setTask] = useState<Task | null>(null);
  const runNext = useNextTask();

  useEffect(() => {
    if (!isUnsaved) return undefined;
    window.addEventListener("beforeunload", askBrowser);
    return () => {
      window.removeEventListener("beforeunload", askBrowser);
    };
  }, [isUnsaved]);

  return {
    leave: (go) => {
      if (isUnsaved) setTask({ run: go });
      else go();
    },
    question: {
      isAsking: task !== null,
      onStay: () => {
        setTask(null);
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
