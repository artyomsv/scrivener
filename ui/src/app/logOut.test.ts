import { expect, it, vi } from "vitest";
import { makeQueryClient } from "../api/queryClient";
import { READS } from "../api/queryKeys";
import { connectSession } from "../api/sessionPort";
import { endPageLock } from "../session/lockedPage";
import { openPeriod } from "../session/openPeriod";
import { pendingFiles, sendFiles } from "../session/pendingFiles";
import { openPath } from "./browserPage";
import { logOut } from "./logOut";

vi.mock("./browserPage", { spy: true });

it("drops the files that were not sent, and opens the logout", () => {
  vi.mocked(openPath).mockReturnValue(undefined);
  connectSession({ openPeriod });
  endPageLock();
  // It has no end, so the file is still on its way.
  vi.stubGlobal("fetch", () => new Promise(() => undefined));
  const client = makeQueryClient();
  client.setQueryData(READS["/api/me"], { appState: "OPEN" });
  const file = new File(["TEST"], "TEST-1.pdf");
  sendFiles([{ file, mediaType: "application/pdf" }]);
  expect(pendingFiles()).toHaveLength(1);
  logOut(client);
  expect(pendingFiles()).toEqual([]);
  expect(openPath).toHaveBeenCalledExactlyOnceWith("/api/auth/logout");
});
