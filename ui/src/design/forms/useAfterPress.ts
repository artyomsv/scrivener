import { useEffect, useRef } from "react";

/**
 * Runs a task at once, or after the press that goes on now. A press on a button takes the focus out of a
 * field before the click. An error that comes at this moment moves the button away under the pointer, and
 * the click gets lost.
 */
export function useAfterPress(): (task: () => void) => void {
  const isPressed = useRef(false);
  const waiting = useRef<(() => void) | null>(null);

  useEffect(() => {
    let timer: number | undefined;
    function start(): void {
      isPressed.current = true;
    }
    function end(): void {
      isPressed.current = false;
      // The click comes after this event.
      timer = window.setTimeout(() => {
        const task = waiting.current;
        waiting.current = null;
        task?.();
      }, 0);
    }
    window.addEventListener("pointerdown", start, true);
    window.addEventListener("pointerup", end, true);
    window.addEventListener("pointercancel", end, true);
    return () => {
      window.clearTimeout(timer);
      window.removeEventListener("pointerdown", start, true);
      window.removeEventListener("pointerup", end, true);
      window.removeEventListener("pointercancel", end, true);
    };
  }, []);

  return (task) => {
    if (isPressed.current) waiting.current = task;
    else task();
  };
}
