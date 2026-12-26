import { execFile } from "node:child_process";
import { promisify } from "node:util";
import { expect, test } from "../../fixtures/listeners.ts";
import { expectNoService } from "../../fixtures/vaultService.ts";

// Only for one measurement. The next commit takes it away.
const run = promisify(execFile);
const SERVICE = "docvault-e2e-vault-service-1";
const ADDRESSES =
  "{{range $name, $net := .NetworkSettings.Networks}}{{$name}}={{$net.IPAddress}} {{end}}";

async function docker(...words: string[]): Promise<string> {
  const { stdout } = await run("docker", words);
  return stdout.trim();
}

test(
  "TEST measure the way back",
  { tag: ["@serial", "@NFR-65"] },
  async ({ page, playwright, baseURL }) => {
    test.setTimeout(150_000);
    expectNoService(page);
    /** Each call has its own connection, so nginx can give it to another worker. */
    async function ask(path: string): Promise<string> {
      const context = await playwright.request.newContext({
        baseURL: baseURL ?? "",
      });
      const start = Date.now();
      try {
        const answer = await context.get(path);
        return `${String(answer.status())}/${String(Date.now() - start)}`;
      } catch {
        return "none";
      } finally {
        await context.dispose();
      }
    }
    function askAll(): Promise<string[]> {
      return Promise.all(
        ["public-config", "me"].flatMap((path) =>
          Array.from({ length: 4 }, () => ask(`/api/${path}`)),
        ),
      );
    }
    const workers = await docker("top", "docvault-e2e-web-1");
    console.log(
      `workers ${String(workers.split("worker process").length - 1)}`,
    );
    for (let round = 0; round < 4; round += 1) await askAll();
    console.log(
      `before ${await docker("inspect", "--format", ADDRESSES, SERVICE)}`,
    );
    const zero = Date.now();
    page.on("response", (answer) => {
      if (answer.url().includes("/api/")) {
        console.log(
          `page ${String(Date.now() - zero)} ms: ${String(answer.status())}`,
        );
      }
    });
    await docker("stop", SERVICE);
    console.log(`stopped ${String(Date.now() - zero)} ms`);
    await page.goto("/");
    await docker("start", SERVICE);
    console.log(
      `started ${String(Date.now() - zero)} ms ${await docker("inspect", "--format", ADDRESSES, SERVICE)}`,
    );
    while (Date.now() - zero < 14_000) {
      const at = Date.now() - zero;
      console.log(`${String(at)} ms: ${(await askAll()).join(" ")}`);
      await new Promise((resolve) => setTimeout(resolve, 500));
    }
    await expect(page.getByRole("link", { name: "Log in" })).toBeVisible({
      timeout: 40_000,
    });
    console.log(`"Log in" ${String(Date.now() - zero)} ms`);
  },
);
