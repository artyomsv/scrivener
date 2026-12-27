import { expect, test } from "../../fixtures/listeners.ts";
import { KeysVault, openKeys } from "./keys.ts";

test(
  "the focus on the page of the keys, in a window with all three parts",
  { tag: ["@pr", "@NFR-65"] },
  async ({ page }) => {
    await page.setViewportSize({ width: 1280, height: 900 });
    const vault = new KeysVault();
    vault.state = "damaged";
    await vault.start(page);
    await openKeys(page);
    const field = page.getByRole("textbox", { name: /^Name/ });
    const inRow = page.getByRole("button", {
      name: "Give it a name: Recovery key",
      exact: true,
    });

    await inRow.press("Enter");
    await expect(field).toBeFocused();
    await field.fill("TEST box");
    // The form is open already.
    await inRow.press("Enter");
    await expect(field).toBeFocused();
    await expect(field).toHaveValue("TEST box");

    // One press is enough, also when the field that loses the focus is wrong.
    await field.fill("");
    await page.getByRole("button", { name: "Cancel", exact: true }).click();
    await expect(
      page.getByRole("button", { name: "Give it a name", exact: true }),
    ).toBeFocused();

    // Another key: all parts stay, so the focus stays in the list.
    const code = page.getByRole("button", { name: /^Vault code/ });
    await code.press("Enter");
    await expect(code).toHaveAttribute("aria-current", "true");
    await expect(code).toBeFocused();
  },
);
