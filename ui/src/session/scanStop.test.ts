import { expect, it, vi } from "vitest";
import { listenForStop } from "./scanStop";
import { onTabMessage } from "./tabMessages";

vi.mock("./tabMessages", () => ({ onTabMessage: vi.fn() }));

it("the end of a scan also ends the listening to other tabs", () => {
  const endOfMessages = vi.fn();
  vi.mocked(onTabMessage).mockReturnValue(endOfMessages);
  const off = new AbortController();
  listenForStop(vi.fn(), off.signal);
  expect(onTabMessage).toHaveBeenCalledOnce();
  expect(endOfMessages).not.toHaveBeenCalled();
  off.abort();
  expect(endOfMessages).toHaveBeenCalledOnce();
});
