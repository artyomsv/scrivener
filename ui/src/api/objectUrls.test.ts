import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { dropObjectUrl, makeObjectUrl, saveFile } from "./objectUrls";
import { makeQueryClient, forgetOpened } from "./queryClient";

let living: Set<string>;
const revoke = vi.fn((url: string) => {
  living.delete(url);
});

beforeEach(() => {
  living = new Set();
  revoke.mockClear();
  let made = 0;
  // jsdom has neither of them.
  URL.createObjectURL = vi.fn(() => {
    made += 1;
    living.add(`blob:TEST-${String(made)}`);
    return `blob:TEST-${String(made)}`;
  });
  URL.revokeObjectURL = revoke;
});

it("a lock takes all addresses of files back", () => {
  const first = makeObjectUrl(new Blob(["TEST"]));
  makeObjectUrl(new Blob(["TEST"]));
  makeObjectUrl(new Blob(["TEST"]));
  dropObjectUrl(first);
  expect(living.size).toBe(2);
  forgetOpened(makeQueryClient());
  expect(living.size).toBe(0);
  forgetOpened(makeQueryClient());
  expect(revoke).toHaveBeenCalledTimes(3);
});

afterEach(() => {
  vi.useRealTimers();
});

it("saves a file with its name, never shows it, and takes the address back after its use", () => {
  vi.useFakeTimers();
  const followed: HTMLAnchorElement[] = [];
  vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(
    function click(this: HTMLAnchorElement) {
      followed.push(this);
    },
  );
  saveFile(new Blob(["TEST"]), "TEST-name.pdf");
  const [link] = followed;
  expect(link?.download).toBe("TEST-name.pdf");
  expect(link?.href).toBe("blob:TEST-1");
  // Without a target: the file opens in no tab.
  expect(link?.target).toBe("");
  // The link is not a part of the page.
  expect(document.querySelector("a")).toBeNull();
  expect(living.size).toBe(1);
  vi.advanceTimersByTime(10_000);
  expect(living.size).toBe(0);
});

it("a lock takes the address of a saved file back before its time", () => {
  vi.useFakeTimers();
  vi.spyOn(HTMLAnchorElement.prototype, "click").mockReturnValue(undefined);
  saveFile(new Blob(["TEST"]), "TEST-name.pdf");
  forgetOpened(makeQueryClient());
  expect(living.size).toBe(0);
  vi.advanceTimersByTime(10_000);
  expect(revoke).toHaveBeenCalledTimes(2);
});
