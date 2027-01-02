import { execFile } from "node:child_process";
import { createHash, createHmac } from "node:crypto";
import { readFileSync } from "node:fs";
import { request } from "node:https";
import path from "node:path";
import { promisify } from "node:util";
import { target } from "../target.ts";

// Changes one byte of a stored file in S3, as a broken disk or an attacker would. Only for a test with the
// tag @serial: it needs a stack where no other test stores a file at the same time.

const CONTAINER = "docvault-e2e-s3-1";
const HOST = "s3.localhost";
const PORT = 8333;
const REGION = "us-east-1";
const KEY_ID = "app";

const run = promisify(execFile);

interface Call {
  method: "GET" | "PUT";
  path: string;
  /** Sorted by name, and already encoded. */
  query?: string;
  body?: Buffer;
}

function sha256(data: Buffer | string): string {
  return createHash("sha256").update(data).digest("hex");
}

function hmac(key: Buffer | string, text: string): Buffer {
  return createHmac("sha256", key).update(text).digest();
}

/** The headers of AWS Signature Version 4. */
function signed({ method, path: place, query = "", body }: Call) {
  const time = new Date().toISOString().replaceAll(/[-:]|\.\d{3}/g, "");
  const day = time.slice(0, 8);
  const hash = sha256(body ?? "");
  const headers = {
    host: `${HOST}:${String(PORT)}`,
    "x-amz-content-sha256": hash,
    "x-amz-date": time,
  };
  const names = Object.keys(headers).join(";");
  const lines = Object.entries(headers).map(
    ([name, value]) => `${name}:${value}\n`,
  );
  const wanted = [method, place, query, lines.join(""), names, hash].join("\n");
  const scope = `${day}/${REGION}/s3/aws4_request`;
  const text = ["AWS4-HMAC-SHA256", time, scope, sha256(wanted)].join("\n");
  const folder = target.secretsFolder;
  if (folder === undefined) throw new Error("There is no secrets folder.");
  const secret = readFileSync(path.join(folder, "s3_app"), "utf8").trim();
  const key = [day, REGION, "s3", "aws4_request"].reduce<Buffer | string>(
    hmac,
    `AWS4${secret}`,
  );
  const signature = hmac(key, text).toString("hex");
  return {
    ...headers,
    authorization: `AWS4-HMAC-SHA256 Credential=${KEY_ID}/${scope}, SignedHeaders=${names}, Signature=${signature}`,
  };
}

/** The port of S3 is not published, so the call goes to the address of the container. */
async function addressOfS3(): Promise<string> {
  const { stdout } = await run("docker", [
    "inspect",
    "--format",
    "{{range .NetworkSettings.Networks}}{{.IPAddress}} {{end}}",
    CONTAINER,
  ]);
  const [address] = stdout.trim().split(" ");
  if (!address) throw new Error("S3 has no address.");
  return address;
}

async function call(wanted: Call): Promise<Buffer> {
  const { method, path: place, query, body } = wanted;
  const host = await addressOfS3();
  return new Promise((resolve, reject) => {
    const sent = request(
      {
        host,
        port: PORT,
        servername: HOST,
        method,
        path: query === undefined ? place : `${place}?${query}`,
        headers: signed(wanted),
        agent: false,
      },
      (answer) => {
        const pieces: Buffer[] = [];
        answer.on("data", (piece: Buffer) => pieces.push(piece));
        answer.on("error", reject);
        answer.on("end", () => {
          const content = Buffer.concat(pieces);
          if (answer.statusCode === 200) resolve(content);
          else {
            reject(new Error(`S3 answers ${String(answer.statusCode)}.`));
          }
        });
      },
    );
    sent.on("error", reject);
    sent.end(body);
  });
}

function first(pattern: RegExp, text: string): string {
  return pattern.exec(text)?.[1] ?? "";
}

/** The newest file of this size or more. The names are random, so nothing else tells the files apart. */
async function newestFile(leastBytes: number): Promise<string> {
  const list = (
    await call({ method: "GET", path: "/vault", query: "list-type=2" })
  ).toString();
  const files = [...list.matchAll(/<Contents>.*?<\/Contents>/gs)].map(
    ([file]) => ({
      name: first(/<Key>(.*?)<\/Key>/s, file),
      at: first(/<LastModified>(.*?)<\/LastModified>/s, file),
      bytes: Number(first(/<Size>(.*?)<\/Size>/s, file)),
    }),
  );
  const [newest] = files
    .filter(({ bytes }) => bytes >= leastBytes)
    .sort((one, other) => other.at.localeCompare(one.at));
  if (newest === undefined) throw new Error("S3 has no such file.");
  return newest.name;
}

/** The file begins well, and breaks after three quarters. Its size stays the same. */
export async function breakNewestFile(leastBytes: number): Promise<void> {
  const place = `/vault/${await newestFile(leastBytes)}`;
  const content = await call({ method: "GET", path: place });
  const middle = Math.floor((content.length * 3) / 4);
  content.writeUInt8(content.readUInt8(middle) ^ 1, middle);
  await call({ method: "PUT", path: place, body: content });
}
