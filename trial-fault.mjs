// Trial, never merge. Plants one fault.
import { readFileSync, writeFileSync } from "node:fs";
const main = "vault-service/src/main/java/docvault/service/storage/";
const test = "vault-service/src/test/java/docvault/service/storage/";
function edit(file, a, b) {
  const s = readFileSync(file, "utf8");
  if (s.split(a).length !== 2) throw new Error(`${file}: not once: ${a}`);
  writeFileSync(file, s.replace(a, () => b));
}
const faults = {
  none() {},
  // The first upload of each client that is cut keeps its connection for ever. 49 are left.
  lost() {
    const f = main + "WatchedHttpClient.java";
    edit(f, "    private final Duration limit;\n", "    private final Duration limit;\n    private final java.util.concurrent.atomic.AtomicBoolean lost = new java.util.concurrent.atomic.AtomicBoolean();\n");
    edit(f, "        return new Watched(sent, body, limit);", "        return new Watched(sent, body, limit, lost);");
    edit(f, "SentBody body, Duration limit)", "SentBody body, Duration limit, java.util.concurrent.atomic.AtomicBoolean lost)");
    edit(f, "        public HttpExecuteResponse call() throws IOException {\n", `        public HttpExecuteResponse call() throws IOException {
            if (lost.compareAndSet(false, true)) {
                java.util.concurrent.FutureTask<HttpExecuteResponse> work = new java.util.concurrent.FutureTask<>(request::call);
                Thread.ofPlatform().daemon().start(work);
                while (true) {
                    try {
                        return work.get(50, java.util.concurrent.TimeUnit.MILLISECONDS);
                    } catch (java.util.concurrent.TimeoutException e) {
                        if (body.waitForTheStorage().compareTo(limit) > 0) {
                            throw new IOException("TEST the write goes on");
                        }
                    } catch (InterruptedException e) {
                        // The write hears no interrupt.
                    } catch (java.util.concurrent.ExecutionException e) {
                        throw new IOException(e.getCause());
                    }
                }
            }
`);
  },
  // The client has one connection less from the start.
  fewer() {
    edit(main + "S3Clients.java", "                        .connectionTimeout(CONNECT_LIMIT)\n", "                        .connectionTimeout(CONNECT_LIMIT)\n                        .maxConnections(49)\n");
  },
  // The machine stands still for 3 s in the middle of each good upload.
  pause() {
    edit(test + "SilentStore.java", "        long left = Long.parseLong(length.group(1));\n", "        long left = Long.parseLong(length.group(1));\n        if (now == Way.GOOD) {\n            Thread.sleep(3000);\n        }\n");
  },
  person() {
    edit(main + "SentBody.java", "        since = null;\n", "        since = since == null ? System.nanoTime() : since;\n");
  },
  whole() {
    edit(main + "WatchedHttpClient.java", "left = limit.minus(body.waitForTheStorage());", "left = Duration.ZERO;");
  },
};
faults[process.argv[2]]();
