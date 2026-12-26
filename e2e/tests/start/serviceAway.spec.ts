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
    /** What the name server of the container says about the name of the service. */
    async function lookUp(): Promise<string> {
      const start = Date.now();
      const said = await run("docker", [
        "exec",
        "docvault-e2e-web-1",
        "nslookup",
        "vault-service.localhost",
      ]).then(
        ({ stdout }) => stdout,
        (fault: unknown) => String((fault as { stdout?: string }).stdout),
      );
      return `${said.replaceAll(/\s+/g, " ")} (${String(Date.now() - start)} ms)`;
    }
    // No worker may know the address from before.
    await new Promise((resolve) => setTimeout(resolve, 11_000));
    console.log(`name before: ${await lookUp()}`);
    const zero = Date.now();
    await docker("stop", SERVICE);
    console.log(`stopped ${String(Date.now() - zero)} ms`);
    console.log(`name away: ${await lookUp()}`);
    console.log(`away: ${(await askAll()).join(" ")}`);
    console.log(`name away: ${await lookUp()}`);
    await docker("start", SERVICE);
    console.log(
      `started ${String(Date.now() - zero)} ms ${await docker("inspect", "--format", ADDRESSES, SERVICE)}`,
    );
    console.log(`name back: ${await lookUp()}`);
    const started = Date.now();
    while (Date.now() - started < 13_000) {
      const at = Date.now() - zero;
      console.log(`${String(at)} ms: ${(await askAll()).join(" ")}`);
      await new Promise((resolve) => setTimeout(resolve, 500));
    }
    await page.goto("/");
    await expect(page.getByRole("link", { name: "Log in" })).toBeVisible();
  },
);
