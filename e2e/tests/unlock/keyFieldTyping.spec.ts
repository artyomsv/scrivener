import { expect, test } from "../../fixtures/listeners.ts";
import { openKeyFields, openUnlock } from "./unlock.ts";

test(
  "a dash in the middle of a group does not move the cursor",
  { tag: ["@pr", "@NFR-65"] },
  async ({ page }) => {
    await openUnlock(page);
    const fields = await openKeyFields(page);
    const first = fields.first();
    await first.pressSequentially("ACD");
    await first.press("ArrowLeft");
    await first.press("ArrowLeft");
    await first.pressSequentially("-B");
    await expect(first).toHaveValue("ABCD");
    // The person still works in this group.
    await expect(first).toBeFocused();
  },
);
