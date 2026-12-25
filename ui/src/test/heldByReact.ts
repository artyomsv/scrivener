// Looks into the memory of React (part 08, section 5, rule 1): a secret is never in props or state. The
// names of the fields belong to React and not to its API, so a test with a planted fault must find it.

interface Fiber {
  child: Fiber | null;
  sibling: Fiber | null;
  return: Fiber | null;
  alternate: Fiber | null;
  memoizedProps: unknown;
  memoizedState: unknown;
}

function holds(value: unknown, text: string, seen: Set<unknown>): boolean {
  if (typeof value === "string") return value.includes(text);
  if (typeof value !== "object" || value === null || seen.has(value)) {
    return false;
  }
  seen.add(value);
  if (value instanceof Map || value instanceof Set) {
    return holds([...value.entries()], text, seen);
  }
  const prototype: unknown = Object.getPrototypeOf(value);
  const isPlain =
    Array.isArray(value) ||
    prototype === Object.prototype ||
    prototype === null;
  // An element of the page or a class: a ref leads there, and it is no copy of React.
  return (
    isPlain && Object.values(value).some((each) => holds(each, text, seen))
  );
}

function rootOf(element: Element): Fiber {
  const inner = Object.entries(element.firstElementChild ?? {}).find(([name]) =>
    name.startsWith("__reactFiber$"),
  );
  if (inner === undefined) throw new Error("React has drawn nothing here");
  let fiber = inner[1] as Fiber;
  while (fiber.return !== null) fiber = fiber.return;
  return fiber;
}

/** True if a component below this container has the text in its props or its state, now or before. */
export function isHeldByReact(container: Element, text: string): boolean {
  const seen = new Set<unknown>();
  const open: (Fiber | null)[] = [rootOf(container)];
  for (let fiber = open.pop(); fiber !== undefined; fiber = open.pop()) {
    if (fiber === null || seen.has(fiber)) continue;
    for (const each of [fiber, fiber.alternate]) {
      if (each === null) continue;
      seen.add(each);
      if (holds(each.memoizedProps, text, seen)) return true;
      if (holds(each.memoizedState, text, seen)) return true;
      open.push(each.child, each.sibling);
    }
  }
  return false;
}
