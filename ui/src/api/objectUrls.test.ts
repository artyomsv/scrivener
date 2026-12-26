import { beforeEach, expect, it, vi } from "vitest";
import { dropObjectUrl, makeObjectUrl } from "./objectUrls";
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
