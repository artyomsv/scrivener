// Trial, never merge. Plants one fault, so that no fault hides another one.
import fs from 'node:fs';
const main = 'vault-service/src/main/java/docvault/service/';
const test = 'vault-service/src/test/java/docvault/service/';
const late = `${main}web/LateClose.java`;
const mapper = `${main}web/ErrorMapper.java`;
const server = `${main}job/InternalServer.java`;
const log = `${main}web/RequestLog.java`;
const release = '        connection.closeFuture().onComplete(end -> PLACES.release());\n';
const faults = {
  'none': [],
  'no-timer-cancel': [[late, '        connection.closeFuture().onComplete(end -> vertx.cancelTimer(timer));\n', '        assert timer != Long.MIN_VALUE;\n']],
  'no-pause': [[late, '        request.handler(part -> request.pause());\n        request.pause();\n', '']],
  'public-no-close': [[mapper, '            LateClose.afterAnswer(context);\n', '']],
  'public-no-header': [[mapper, 'LateClose.afterAnswer(context);', 'context.addEndHandler(result -> LateClose.begin(context));']],
  'second-request-runs': [[log, 'if (LateClose.isAnnounced(context))', 'if (false)']],
  'only-the-timer-counts-down': [
    [late, release, ''],
    [late, 'time -> connection.close());', 'time -> { PLACES.release(); connection.close(); });'],
  ],
  'no-maximum': [
    [late, 'if (request.isEnded() || !PLACES.tryAcquire()) {', 'final boolean place = !request.isEnded() && PLACES.tryAcquire();\n        if (request.isEnded()) {'],
    [late, 'end -> PLACES.release()', 'end -> { if (place) PLACES.release(); }'],
  ],
  'no-count-down': [[late, release, '']],
  'thread-held': [[server, '            LateClose.begin(context);', '            LateClose.begin(context);\n            try { Thread.sleep(2000); } catch (InterruptedException e) { return; }']],
  'good-answer-no-header': [[server, '        context.addHeadersEndHandler(head -> announceTheEnd(call));\n', '        if (call == null) { announceTheEnd(call); }\n']],
  'fault-after-answer': [[server, '            // When the handler has answered', '            if (!dropped) { LateClose.afterAnswer(context); }\n            // When the handler has answered']],
  'slow-body-closed': [[log, '        long start = System.nanoTime();', '        context.vertx().setTimer(2000, time -> { if (!context.request().isEnded()) context.request().connection().close(); });\n        long start = System.nanoTime();']],
  // No fault of the product: the message of the red tests is the measured number.
  'memory-number': [
    [`${test}web/WaitingConnectionsTest.java`, 'MOST_MEMORY = 128L * 1024 * 1024', 'MOST_MEMORY = 1'],
    [`${test}web/RefusedBodyTest.java`, 'MOST_MEMORY = 128L * 1024 * 1024', 'MOST_MEMORY = 1'],
  ],
};
const list = faults[process.argv[2]];
if (!list) throw new Error('no such fault');
for (const [file, before, after] of list) {
  const text = fs.readFileSync(file, 'utf8');
  if (text.split(before).length !== 2) throw new Error(`${file}: not exactly one place`);
  fs.writeFileSync(file, text.replace(before, () => after));
}
