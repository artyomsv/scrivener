// Tests the parts of ci/push-check.sh without Docker. ci/test-push-check.sh tests it with real images.

import assert from "node:assert/strict";
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { test } from "node:test";
import zlib from "node:zlib";
import { readTar, readZip } from "../archives.mjs";
import {
  linesOf,
  readFiles,
  readSearch,
  secretNames,
  settingsOf,
} from "../check.mjs";
import { look, textOf } from "../content.mjs";
import {
  debianFiles,
  missingFiles,
  pythonFiles,
  packageFiles,
  readImage,
} from "../image.mjs";
import {
  isKnown,
  isNamed,
  kindOf,
  readRows,
  withoutFingerprints,
} from "../rows.mjs";
import { save, tar, zip } from "./kit.mjs";

/** The findings and the places of the texts of one file. */
function lookAt(name, content, isTestDocument = () => false) {
  const found = [];
  const texts = {};
  const names = [];
  look(
    { path: name, bytes: Buffer.from(content) },
    {
      found: (rule, place) => found.push(`${rule} ${place}`),
      text: (text, place) => (texts[place] = text),
      name: (place) => names.push(place),
      isTestDocument,
    },
  );
  return { found, texts, names };
}

test("a file inside of a JAR inside of a tar is read", () => {
  const jar = zip({ "a/TEXT.txt": "content of the file", "b.txt": "x" });
  const { found, texts } = lookAt(
    "app/x.tgz",
    zlib.gzipSync(tar([{ path: "in/y.jar", content: jar }])),
  );
  assert.deepEqual(found, []);
  assert.deepEqual(texts, {
    "app/x.tgz!!in/y.jar!a/TEXT.txt": "content of the file",
    "app/x.tgz!!in/y.jar!b.txt": "x",
  });
});

test("the name of an archive does not decide", () => {
  assert.deepEqual(
    Object.keys(lookAt("app/x.txt", zip({ "a.txt": "x" })).texts),
    ["app/x.txt!a.txt"],
  );
});

for (const [title, name, content, rule] of [
  ["a file with settings", "app/.env", "x", "secret-file app/.env"],
  [
    "a file with settings and an end",
    "app/.env.local",
    "x",
    "secret-file app/.env.local",
  ],
  [
    "a file with settings in an archive",
    "a.jar",
    zip({ ".env": "x" }),
    "secret-file a.jar!.env",
  ],
  ["a key store", "app/a.p12", "x", "secret-file app/a.p12"],
  [
    "a file with a test name",
    "app/TEST-a.txt",
    "x",
    "test-file app/TEST-a.txt",
  ],
  [
    "a document with another name",
    "app/a.txt",
    "%PDF-1.7",
    "document app/a.txt",
  ],
  ["a document by its name", "app/a.docx", "x", "document app/a.docx"],
  [
    "a document in an archive",
    "a.jar",
    zip({ "a.bin": "%PDF-1.7" }),
    "document a.jar!a.bin",
  ],
  [
    "a picture",
    "app/a",
    Buffer.from("89504e470d0a1a0a", "hex"),
    "picture app/a",
  ],
  [
    "the home of a person",
    "app/a.txt",
    `x /ho${""}me/TEST-person/x`,
    "developer-path app/a.txt",
  ],
  [
    "a home on Windows",
    "app/a.txt",
    `C:\\\\Us${""}ers\\\\TEST-person\\\\x`,
    "developer-path app/a.txt",
  ],
  [
    "an archive that nothing opens",
    "app/a",
    Buffer.from("28b52ffd00", "hex"),
    "closed-archive app/a",
  ],
  [
    "a broken archive",
    "app/a.zip",
    Buffer.from("504b03040000", "hex"),
    "closed-archive app/a.zip",
  ],
  [
    "a password in the list of users",
    "etc/shadow",
    "TEST-a:*:0:::::\nTEST-b:$6$TEST:0:::::\n",
    "password etc/shadow",
  ],
  [
    "a user without a password",
    "etc/shadow-",
    "TEST-a::0:::::\n",
    "password etc/shadow-",
  ],
  [
    "the password of a group",
    "etc/gshadow",
    "TEST-a:$6$TEST::\n",
    "password etc/gshadow",
  ],
  [
    "a password in the open list of users",
    "etc/passwd",
    "TEST-a:x:0:0::/:/bin/sh\nTEST-b:$6$TEST:1:1::/:/bin/sh\n",
    "password etc/passwd",
  ],
  [
    "a user without a password in the open list",
    "etc/passwd-",
    "TEST-a::0:0::/:/bin/sh\n",
    "password etc/passwd-",
  ],
  [
    "the password of a group in the open list",
    "etc/group",
    "TEST-a:$6$TEST:0:\n",
    "password etc/group",
  ],
  [
    "an old password",
    "etc/security/opasswd",
    "TEST-a:0:1:$6$TEST\n",
    "password etc/security/opasswd",
  ],
]) {
  test(`planted fault: ${title}`, () => {
    assert.deepEqual(lookAt(name, content).found, [rule]);
  });
}

test("planted fault: a file of testdata/ with another name", () => {
  const { found } = lookAt(
    "app/a.json",
    "{}",
    (bytes) => bytes.toString() === "{}",
  );
  assert.deepEqual(found, ["test-document app/a.json"]);
});

test("planted fault: an archive in an archive without an end", () => {
  let bytes = zip({ "a.txt": "x" });
  for (let i = 0; i < 6; i++) bytes = zip({ a: bytes });
  assert.deepEqual(lookAt("x", bytes).found, ["closed-archive x!a!a!a!a!a"]);
});

test("harmless names and texts are no findings", () => {
  const users = "TEST-a:*:0:::::\nTEST-b:!:0:::::\nTEST-c:!*:0:::::\n";
  assert.deepEqual(lookAt("etc/shadow", users).found, []);
  assert.deepEqual(lookAt("etc/gshadow", "TEST-a:::\nTEST-b:!::\n").found, []);
  const open = "TEST-a:x:0:0::/:/bin/sh\nTEST-b:*:1:1::/:/bin/sh\n";
  assert.deepEqual(lookAt("etc/passwd", open).found, []);
  assert.deepEqual(lookAt("etc/group", "TEST-a:x:0:\nTEST-b::1:\n").found, []);
  assert.deepEqual(lookAt("etc/security/opasswd", "").found, []);
  assert.deepEqual(
    lookAt("app/environment.txt", "/home/runner/work/x /home/x C:\\Windows")
      .found,
    [],
  );
  assert.deepEqual(lookAt("app/LATEST-news.txt", "").found, []);
});

test("the text of a program is each longer row of signs", () => {
  assert.equal(textOf(Buffer.from("\0\x01TEST-text\0short\0")), "TEST-text\n");
  const inClass = Buffer.concat([
    Buffer.from([0xca, 0xfe, 0xba, 0xbe, 1, 0, 0x41]),
    Buffer.from("TEST-text-in-a-class"),
  ]);
  assert.equal(textOf(inClass), "TEST-text-in-a-class\n");
});

test("a text with two bytes for each sign is read", () => {
  const wide = (text) => Buffer.from(text, "utf16le");
  const has = (bytes, text) =>
    textOf(bytes).split("\n").includes(text) && !textOf(bytes).includes("\0");
  const text = "TEST-text \u00fc in UTF-16";
  assert.ok(textOf(wide(`\ufeff${text}`)).includes(text));
  assert.ok(textOf(wide(`\ufeff${text}`).swap16()).includes(text));
  // Without a mark: a row of 8 or more signs
  assert.ok(has(wide("TEST-text"), "TEST-text"));
  assert.ok(has(wide("TEST-text").swap16(), "TEST-text"));
});

test("planted fault: a wrong mark or a zero sign hides a text", () => {
  for (const mark of [
    [0xff, 0xfe],
    [0xfe, 0xff],
  ]) {
    for (const end of ["", "x"]) {
      const bytes = Buffer.concat([
        Buffer.from(mark),
        Buffer.from(`TEST-text-behind-it${end}`),
      ]);
      assert.ok(textOf(bytes).includes("TEST-text-behind-it"));
    }
  }
  const zero = textOf(Buffer.from("\ufeffTEST\0-text", "utf16le"));
  assert.ok(zero.includes("TEST\n-text"));
  assert.ok(!zero.includes("\0"));
});

test("the name of each file is known before the file is opened", () => {
  const jar = zip({ "TEST.docx": "x", "TEST.zip": Buffer.from("PK\x03\x04") });
  const { found, names } = lookAt("a.jar", jar);
  assert.deepEqual(names, ["a.jar", "a.jar!TEST.docx", "a.jar!TEST.zip"]);
  assert.deepEqual(found, [
    "document a.jar!TEST.docx",
    "closed-archive a.jar!TEST.zip",
  ]);
});

/** Reads the files as one layer, and gives the findings and the names. */
function readAll(files, rows, packages = []) {
  const findings = [];
  const places = [];
  const names = readFiles(
    {
      layers: [readTar(tar(files))],
      isOfPackage: () => false,
      packagesOf: () => packages,
    },
    {
      image: "one",
      rows,
      texts: { add: (text, place) => places.push({ text, ...place }) },
      documents: new Set(),
      add: (rule, name, about) =>
        findings.push({ image: "one", rule, path: name, ...about }),
    },
  );
  return { findings, places, names };
}

test("planted fault: a secret as the name of an archive in an archive", () => {
  const rows = readRows("own  one  a.jar  TEST");
  for (const [name, content, rule] of [
    ["TEST-secret.docx", "x", "document"],
    ["TEST-secret.zip", Buffer.from("PK\x03\x04"), "closed-archive"],
    ["TEST-secret.zst", Buffer.from("28b52ffd00", "hex"), "closed-archive"],
  ]) {
    const jar = zip({ [name]: content });
    const { findings, names } = readAll(
      [{ path: "a.jar", content: jar }],
      rows,
    );
    // The search finds the row of the name, as the real search does.
    const line = names.findIndex(({ row }) => row.includes("TEST-secret")) + 1;
    assert.equal(line, 2);
    const lines = linesOf(
      [...findings, { image: "one", rule: "TEST-rule", path: "(names)", line }],
      { one: names.map(({ path: place }) => place) },
    );
    assert.ok(lines.some((row) => row.startsWith(`RED  one: ${rule} in`)));
    assert.ok(!lines.join().includes("TEST-secret"));
  }
});

test("planted fault: a known file has another content", () => {
  const sha256 = (text) =>
    crypto.createHash("sha256").update(text).digest("hex");
  const rows = readRows(
    [
      "foreign  one  java.security  TEST",
      "foreign  one  a-1.jar  TEST",
      `known  image:java-1  TEST-rule  java.security  ${sha256("good")}  TEST`,
      `known  image:java-1  TEST-rule  a-1.jar!b.class  ${sha256("good")}  TEST`,
    ].join("\n"),
  );
  for (const [content, good] of [
    ["good", true],
    ["good and a password", false],
  ]) {
    const { places } = readAll(
      [
        { path: "java.security", content },
        { path: "a-1.jar", content: zip({ "b.class": content }) },
      ],
      rows,
      ["image:java-1"],
    );
    assert.deepEqual(
      places.map((place) => isKnown(rows, { ...place, rule: "TEST-rule" })),
      [good, good],
    );
  }
});

test("the home of a person is a finding in our file, not in a foreign one", () => {
  const content = `x /ho${""}me/TEST-person/x`;
  const files = [
    { path: "our", content },
    { path: "foreign", content },
  ];
  const rows = readRows("own  one  our  TEST\nforeign  one  foreign  TEST");
  assert.deepEqual(
    readAll(files, rows).findings.map(({ rule, path: name }) => [rule, name]),
    [["developer-path", "our"]],
  );
});

test("a tar file gives its files, links and long names", () => {
  const long = `${"a/".repeat(80)}x`;
  const record = `path=${long}\n`;
  const pax = `${record.length + 4} ${record}`;
  const entries = readTar(
    tar([
      { path: "pax", type: "x", content: pax },
      { path: "short", content: "TEST" },
      { path: "link", type: "2", link: "/TEST" },
    ]),
  );
  assert.deepEqual(
    entries.map((entry) => [
      entry.path,
      entry.type,
      entry.link,
      entry.bytes.toString(),
    ]),
    [
      [long, "0", "", "TEST"],
      ["link", "2", "/TEST", ""],
    ],
  );
});

test("a tar file that is not complete is refused", () => {
  const bytes = tar([{ path: "a", content: "TEST" }]);
  assert.throws(() => readTar(bytes.subarray(0, 1024)), /has no end/);
  assert.throws(() => readTar(bytes.subarray(0, 514)), /no end|in the middle/);
  bytes[0] = 0x62;
  assert.throws(() => readTar(bytes), /check sum/);
});

test("a zip file with a password is refused", () => {
  const bytes = zip({ a: "TEST" });
  bytes[bytes.indexOf(Buffer.from("PK\x01\x02")) + 8] = 1;
  assert.throws(() => readZip(bytes), /password/);
});

function image(t, layers, config) {
  const folder = fs.mkdtempSync(path.join(os.tmpdir(), "push-check-"));
  t.after(() => fs.rmSync(folder, { recursive: true }));
  save(folder, layers, config);
  return folder;
}

const LIST = "lib/apk/db/installed";
const sha1 = (text) => crypto.createHash("sha1").update(text).digest("base64");

test("a file of a package is known only with its own content", (t) => {
  const list = `P:TEST\nF:bin\nR:a\nZ:Q1${sha1("good")}\nF:\nR:b\nZ:Q1${sha1("good")}\n`;
  assert.deepEqual([...packageFiles(list).keys()], ["bin/a", "b"]);
  const { layers, isOfPackage } = readImage(
    image(t, [
      tar([
        { path: LIST, content: list },
        { path: "bin/a", content: "good" },
        { path: "./b", content: "changed" },
      ]),
    ]),
  );
  assert.deepEqual(layers[0].map(isOfPackage), [false, true, false]);
});

test("a file of a Debian package is known only with its own content", (t) => {
  const md5 = (text) => crypto.createHash("md5").update(text).digest("hex");
  const sums = `${md5("good")}  lib/a\n${md5("good")}  usr/b\n`;
  const status = `Package: TEST\nConffiles:\n /etc/c ${md5("good")}\n /etc/d ${md5("good")} obsolete\n`;
  assert.deepEqual(
    [...debianFiles("var/lib/dpkg/status", status).keys()],
    ["etc/c"],
  );
  assert.equal(debianFiles("app/TEST.md5sums", sums).size, 0);
  const { layers, isOfPackage } = readImage(
    image(t, [
      tar([
        { path: "var/lib/dpkg/info/TEST.md5sums", content: sums },
        { path: "var/lib/dpkg/status", content: status },
        { path: "usr/lib/a", content: "good" },
        { path: "usr/b", content: "changed" },
        { path: "etc/c", content: "good" },
        { path: "app/c", content: "good" },
      ]),
    ]),
  );
  assert.deepEqual(layers[0].map(isOfPackage), [
    false,
    false,
    true,
    false,
    true,
    false,
  ]);
});

test("a file of a Python package is known only with its own content", () => {
  const hash = crypto.createHash("sha256").update("good").digest();
  const record = `a/b.py,sha256=${hash.toString("base64url")},4\na/c.pyc,,\n../../../bin/a,sha256=${hash.toString("base64url")},4\n`;
  const files = pythonFiles(
    "opt/venv/lib/python3/site-packages/a-1.dist-info/RECORD",
    record,
  );
  const good = { owner: "python:a-1", hash: hash.toString("base64") };
  assert.deepEqual(
    [...files],
    [
      ["opt/venv/lib/python3/site-packages/a/b.py", good],
      [
        "opt/venv/lib/python3/site-packages/a/c.pyc",
        { owner: "python:a-1", hash: undefined },
      ],
      ["opt/venv/bin/a", good],
    ],
  );
  assert.equal(pythonFiles("app/RECORD", record).size, 0);
});

test("a file names its package, and a JAR or a foreign image also the version", (t) => {
  const record = "a.py,,\n";
  const { layers, packagesOf } = readImage(
    image(
      t,
      [
        tar([
          { path: LIST, content: `P:TEST\nF:bin\nR:a\nZ:Q1${sha1("good")}\n` },
          { path: "bin/a", content: "good" },
          { path: "v/site-packages/b-2.dist-info/RECORD", content: record },
          { path: "v/site-packages/a.py" },
          { path: "app/c-3.jar" },
          { path: "usr/local/d" },
        ]),
      ],
      { Env: ["PYTHON_VERSION=4", "PATH=/bin"] },
    ),
  );
  assert.deepEqual(layers[0].map(packagesOf), [
    ["image:python-4"],
    ["apk:TEST"],
    ["image:python-4"],
    ["python:b-2"],
    ["jar:c-3"],
    ["image:python-4"],
  ]);
});

test("planted fault: an image without a layer", (t) => {
  assert.throws(() => readImage(image(t, [])), /has no layer/);
});

test("planted fault: a layer is missing or is another one", (t) => {
  const folder = image(t, [tar([{ path: "a" }]), tar([{ path: "b" }])]);
  fs.writeFileSync(path.join(folder, "layer-1"), tar([]));
  assert.throws(() => readImage(folder), /is not the one of the image/);
  fs.writeFileSync(
    path.join(folder, "manifest.json"),
    JSON.stringify([{ Config: "settings", Layers: ["layer-0"] }]),
  );
  assert.throws(() => readImage(folder), /a layer of the image is missing/);
});

test("planted fault: the finished image has a file that no layer has", (t) => {
  const { layers } = readImage(
    image(t, [tar([{ path: "a/", type: "5" }, { path: "a/b" }])]),
  );
  assert.deepEqual(
    missingFiles(layers, "a/\na/b\n.dockerenv\netc/hosts\n"),
    [],
  );
  assert.deepEqual(missingFiles(layers, "a/b\na/c\n"), ["a/c"]);
  assert.throws(() => missingFiles(layers, "a/\n"), /has no file/);
});

const ROWS = [
  "# TEST",
  "own      one  app/our.*.jar  TEST",
  "foreign  one  app/*.jar  TEST",
  "own      *    data/**  TEST",
  `known    jar:a-1  TEST-rule  app/a-*.jar!**  ${"0".repeat(64)}  TEST reason`,
  "known    apk:b  TEST-rule  b  package  TEST reason",
].join("\n");

test("the first row that fits decides about a file", () => {
  const rows = readRows(ROWS);
  assert.equal(kindOf(rows, "one", "app/our.a.jar"), "own");
  assert.equal(kindOf(rows, "one", "app/a.jar"), "foreign");
  assert.equal(kindOf(rows, "two", "app/a.jar"), undefined);
  assert.equal(kindOf(rows, "two", "data/a/b"), "own");
  assert.equal(kindOf(rows, "one", "app/b/a.jar"), undefined);
});

test("a file with a test name needs a row with exactly this path", () => {
  const rows = readRows(
    "own  one  TEST-file  TEST\nown  one  app/*  TEST\nown  *  TEST-other  TEST",
  );
  assert.equal(isNamed(rows, "one", "TEST-file"), true);
  assert.equal(isNamed(rows, "two", "TEST-file"), false);
  assert.equal(isNamed(rows, "one", "app/TEST-file"), false);
  assert.equal(isNamed(rows, "one", "TEST-other"), false);
});

test("a fingerprint is only good for its image, its name and its length", () => {
  const rows = readRows("own  one  a  TEST\nfingerprint  one  TEST_KEY  TEST");
  const mark = "TEST_KEY=(fingerprint)";
  const zeros = "0".repeat(40);
  const cut = (text, name = "one") => withoutFingerprints(rows, name, text);
  assert.equal(
    cut(`ENV TEST_KEY=${zeros} "TEST_KEY=${zeros}"`),
    `ENV ${mark} "${mark}"`,
  );
  for (const text of [
    `TEST_KEY=${zeros}0`,
    `MY_TEST_KEY=${zeros}`,
    `TEST_KEY=${"0".repeat(39)}`,
    `A=${zeros}`,
  ]) {
    assert.equal(cut(text), text);
  }
  assert.equal(cut(`TEST_KEY=${zeros}`, "two"), `TEST_KEY=${zeros}`);
  assert.throws(
    () => readRows("own  one  a  TEST\nfingerprint  one  .*  TEST"),
    /line 2/,
  );
});

test("a known text helps only its rule and its foreign file", () => {
  const rows = readRows(ROWS);
  const finding = {
    rule: "TEST-rule",
    path: "app/a-1.jar!b/c",
    own: false,
    ofPackage: false,
    hash: "0".repeat(64),
    packages: ["jar:a-1"],
  };
  assert.equal(isKnown(rows, finding), true);
  // Another content of the file
  assert.equal(isKnown(rows, { ...finding, hash: "1".repeat(64) }), false);
  assert.equal(isKnown(rows, { ...finding, hash: undefined }), false);
  const ofPackage = { ...finding, path: "b", packages: ["apk:b"] };
  assert.equal(isKnown(rows, { ...ofPackage, ofPackage: true }), true);
  assert.equal(isKnown(rows, ofPackage), false);
  assert.equal(isKnown(rows, { ...finding, own: true }), false);
  // A new version asks again.
  assert.equal(isKnown(rows, { ...finding, packages: ["jar:a-2"] }), false);
  assert.equal(isKnown(rows, { ...finding, packages: [] }), false);
  assert.equal(isKnown(rows, { ...finding, rule: "TEST-other" }), false);
  assert.equal(isKnown(rows, { ...finding, path: "app/b-1.jar!b/c" }), false);
});

test("wrong rows are refused", () => {
  assert.throws(() => readRows("own  one\n"), /line 1/);
  // A row without a reason
  assert.throws(() => readRows("own  one  a\n"), /line 1/);
  for (const row of [
    "TEST  a  b  c",
    // Without the content of the file, and with one that nobody can compare
    "known  apk:a  b  c  TEST",
    "known  apk:a  b  c  TEST  TEST",
    "known  jar:a-1  b  c  package  TEST",
    "known  image:java-1  b  c  package  TEST",
  ]) {
    assert.throws(() => readRows(`${ROWS}\n${row}\n`), /line 7/);
  }
  assert.throws(() => readRows("# TEST\n"), /permit no file/);
});

test("a variable or a label can hold a secret by its name", () => {
  const settings = {
    config: {
      Env: ["PATH=/bin", "TEST_TOKEN=x", "TEST_TOKEN_FILE=/x", "EMPTY_SECRET="],
      Labels: { "test.password": "x", title: "x" },
    },
  };
  assert.deepEqual(secretNames(settings), [
    "(variables) TEST_TOKEN",
    "(labels) test.password",
  ]);
  assert.deepEqual(secretNames({}), []);
});

const END =
  "secret-scan: found a value in the staged changes. The value is not printed; look at the place\n";
const PLANTED = 'FOUND docvault-ahv-number "planted.txt" line 1\n';

test("a search gives each place of a text", () => {
  const places = [[{ path: "a" }], [{ path: "b" }, { path: "c" }]];
  assert.deepEqual(
    readSearch(`${PLANTED}FOUND TEST-rule "1.txt" line 3\n${END}`, places),
    [
      { path: "b", rule: "TEST-rule", line: 3 },
      { path: "c", rule: "TEST-rule", line: 3 },
    ],
  );
});

test("planted fault: a search that did not work", () => {
  assert.throws(() => readSearch(END, []), /planted value/);
  assert.throws(() => readSearch(PLANTED, []), /planted value/);
  assert.throws(() => readSearch("", []), /planted value/);
  assert.throws(
    () => readSearch(`${PLANTED}FOUND x\n${END}`, []),
    /cannot be read/,
  );
});

test("the settings have a part for the variables, the labels and the history", () => {
  const parts = settingsOf({
    config: { Env: ["A=1"], Labels: { b: "2" }, User: "3" },
    history: [{ created_by: "4" }],
  });
  assert.deepEqual(
    parts.map(({ place, text }) => [place, text.replaceAll(/\D/g, "")]),
    [
      ["(variables)", "1"],
      ["(labels)", "2"],
      ["(history)", "4"],
      ["(other settings)", "3"],
    ],
  );
});

test("a name that holds a secret is not printed", () => {
  const names = { a: ["app/x", "app/secret.jar"], b: ["app/secret.jar"] };
  const lines = linesOf(
    [
      { image: "a", rule: "TEST-rule", path: "(names)", layer: 0, line: 2 },
      { image: "a", rule: "not-permitted", path: "app/secret.jar" },
      { image: "a", rule: "document", path: "app/secret.jar!x" },
      { image: "a", rule: "document", path: "app/x", layer: 3 },
      { image: "a", rule: "document", path: "app/x", layer: 3 },
    ],
    names,
  );
  assert.deepEqual(lines, [
    'RED  a: TEST-rule in "(names)"',
    'RED  a: not-permitted in "(a name with a secret)"',
    'RED  a: document in "(a name with a secret)"',
    'RED  a: document in "/app/x", layer 3',
  ]);
});
