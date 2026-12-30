import { useEffect, useRef } from "react";

/**
 * Runs a task at once, or after the press that goes on now. A press on a button takes the focus out of a
 * field before the click. An error that comes at this moment moves the button away under the pointer, and
 * the click gets lost.
 */
export function useAfterPress(): (task: () => void) => void {
  const isPressed = useRef(false);
  const waiting = useRef<(() => void)[]>([]);

  useEffect(() => {
    let timer: number | undefined;
    function start(): void {
      isPressed.current = true;
    }
    function end(): void {
      isPressed.current = false;
      window.clearTimeout(timer);
      // The click comes after this event.
      timer = window.setTimeout(() => {
        const tasks = waiting.current;
        waiting.current = [];
        for (const task of tasks) task();
      }, 0);
    }
    // The end of a press can get lost: another window takes it, or a menu of the browser.
    function lose(event: FocusEvent): void {
      // A field that loses the focus is a part of the page. The window is none.
      // Not "=== window": in a unit test, this is another object than the target.
      if (!(event.target instanceof Node)) end();
    }
    function type(): void {
      if (isPressed.current) end();
    }
    window.addEventListener("pointerdown", start, true);
    window.addEventListener("pointerup", end, true);
    window.addEventListener("pointercancel", end, true);
    window.addEventListener("keydown", type, true);
    window.addEventListener("blur", lose, true);
    return () => {
      window.clearTimeout(timer);
      window.removeEventListener("pointerdown", start, true);
      window.removeEventListener("pointerup", end, true);
      window.removeEventListener("pointercancel", end, true);
      window.removeEventListener("keydown", type, true);
      window.removeEventListener("blur", lose, true);
    };
  }, []);

  return (task) => {
    if (isPressed.current) waiting.current.push(task);
    else task();
  };
}
