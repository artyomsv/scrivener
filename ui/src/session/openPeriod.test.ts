import { expect, it } from "vitest";
import { endOpenPeriod, openPeriod } from "./openPeriod";

it("a lock ends the period and starts the next one", () => {
  const first = openPeriod();
  expect(openPeriod()).toEqual(first);
  expect(first.signal.aborted).toBe(false);

  // A call that hears of the end already sees the new period.
  let seen = 0;
  first.signal.addEventListener("abort", () => {
    seen = openPeriod().number;
  });
  endOpenPeriod();
  expect(first.signal.aborted).toBe(true);
  expect(seen).toBe(first.number + 1);
  expect(openPeriod().signal.aborted).toBe(false);
});
