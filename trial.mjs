// Trial only, never for master. One planted fault after the other, and the tests that see it.
import { spawnSync } from "node:child_process";
import { readFileSync, readdirSync, rmSync, writeFileSync } from "node:fs";
import { faults, tests } from "./trial-faults.mjs";

const RESULTS = "vault-service/build/test-results";
const run = (command, args) => spawnSync(command, args, { encoding: "utf8", maxBuffer: 1 << 30 });

const [part, parts] = process.env.SHARD.split("/").map(Number);
const mine = Object.entries(faults).filter((one, place) => place === 0 || place % parts === part);
for (const [name, changes] of mine) {
  rmSync(RESULTS, { recursive: true, force: true });
  for (const [file, old, next] of changes) {
    const text = readFileSync(file, "utf8");
    if (text.split(old).length !== 2) throw new Error(`${name}: not once in ${file}: ${old}`);
    writeFileSync(file, text.replace(old, () => next));
  }
  const gradle = run("./gradlew", [
    ...tests.flatMap(([task, ...classes]) => [task, ...classes.flatMap((one) => ["--tests", one])]),
    "--continue",
    "--console=plain",
  ]);
  const red = [];
  let count = 0;
  let files = [];
  try {
    files = readdirSync(RESULTS, { recursive: true }).filter((file) => file.endsWith(".xml"));
  } catch {
    // Nothing ran, for example after a fault of the compiler.
  }
  for (const file of files) {
    const xml = readFileSync(`${RESULTS}/${file}`, "utf8");
    for (const [, test, type, end] of xml.matchAll(
      /<testcase name="([^"]*)" classname="([^"]*)"[^>]*?(\/>|>\s*<failure)/g,
    )) {
      count += 1;
      if (end !== "/>") red.push(`${type.split(".").at(-1)}.${test}`);
    }
  }
  console.log(`\n=== ${name}: ${count} tests, ${red.length} red`);
  for (const test of red.sort()) console.log(`    RED ${test}`);
  if (count === 0) console.log(gradle.stdout.slice(-3000), gradle.stderr.slice(-3000));
  if (count === 0) process.exitCode = 1;
  run("git", ["checkout", "--", "vault-service"]);
}
