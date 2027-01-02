import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiFault } from "../../api/apiError";
import { react } from "../../api/reactions";
import {
  dropDeletionEnd,
  keepDeletionEnd,
  readDeletionEnd,
} from "../../session/returnPath";
import { withOpenEnd } from "./openEnd";

vi.mock("../../api/reactions", { spy: true });

function fault(code: string, status: number): ApiFault {
  return new ApiFault({ code, status }, "POST");
}

beforeEach(() => {
  dropDeletionEnd();
  vi.mocked(react).mockReset();
});

describe("the note that the end of a deletion is not known", () => {
  it("is there before the request goes", async () => {
    const answer = await withOpenEnd("TEST-mark", () =>
      Promise.resolve(readDeletionEnd()),
    );
    expect(answer).toBe("UNKNOWN");
  });

  it.each([
    ["no answer", fault("network", 0)],
    ["a fault of the service", fault("internal_error", 500)],
    ["a call that was stopped", new DOMException("TEST", "AbortError")],
  ])("stays after %s", async (_name, error) => {
    await expect(
      withOpenEnd("TEST-mark", () => Promise.reject(error)),
    ).rejects.toBe(error);
    expect(readDeletionEnd()).toBe("UNKNOWN");
    expect(react).not.toHaveBeenCalled();
  });

  it("goes after a clear no", async () => {
    const error = fault("too_many_requests", 429);
    await expect(
      withOpenEnd("TEST-mark", () => Promise.reject(error)),
    ).rejects.toBe(error);
    expect(readDeletionEnd()).toBeNull();
  });

  it("is gone before the app goes to the welcome page", async () => {
    const notes: unknown[] = [];
    vi.mocked(react).mockImplementation(() => {
      notes.push(readDeletionEnd());
    });
    const error = fault("login_required", 401);
    await expect(
      withOpenEnd("TEST-mark", () => Promise.reject(error)),
    ).rejects.toBe(error);
    expect(react).toHaveBeenCalledExactlyOnceWith(error);
    expect(notes).toEqual([null]);
  });

  it("stays after a no when an earlier request has no known end", async () => {
    keepDeletionEnd("UNKNOWN", "TEST-mark");
    const error = fault("login_required", 401);
    await expect(
      withOpenEnd("TEST-mark", () => Promise.reject(error)),
    ).rejects.toBe(error);
    expect(readDeletionEnd()).toBe("UNKNOWN");
  });
});
