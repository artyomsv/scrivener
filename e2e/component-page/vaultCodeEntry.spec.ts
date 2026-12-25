import { expect, test, WAYS } from "../fixtures/vaultCode.ts";
import { open } from "./page.ts";
import {
  answerCalls,
  codeField,
  part,
  press,
  SAVE,
  UNLOCK,
} from "./vaultCodePage.ts";

// A new code in each run goes from the page that shows it into the empty field (part 11, section 7.4).
// The fixture then searches each place in which the code could stay.

for (const way of WAYS) {
  test(
    `T-VCO-12 a new code unlocks and stays nowhere: ${way}`,
    { tag: ["@FR-02", "@NFR-67", "@no-repeat"] },
    async ({ page, vaultCode }) => {
      await open(page, "light", "en");
      await answerCalls(page);
      const keys: string[] = [];
      page.on("request", (request) => {
        const key = request.postDataBuffer();
        if (key !== null) keys.push(key.toString("hex"));
      });

      await press(page, SAVE, "Put a new code");
      await vaultCode.readFrom(codeField(page, SAVE));
      await press(page, SAVE, "I have saved the code");
      await expect(part(page, SAVE)).toContainText("Passed with: VAULT_CODE");

      await vaultCode.enter(codeField(page), way);
      await press(page, UNLOCK, "Unlock");
      await expect(part(page, UNLOCK)).toContainText("Passed with: VAULT_CODE");

      // The saved code and the entered one make the same key. No log shows it.
      expect(keys.map((key) => key.length)).toEqual([64, 64]);
      expect(keys[0] === keys[1]).toBe(true);
      expect(await vaultCode.places()).toEqual([]);
    },
  );
}
