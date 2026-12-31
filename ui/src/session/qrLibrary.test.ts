import { readFileSync } from "node:fs";
import path from "node:path";
import { decodeQR } from "qr/decode.js";
import { encode } from "uqr";
import { expect, it } from "vitest";

/**
 * The version of "qr" whose decode.js and index.js an independent reader read as a whole and compared with the source
 * of its release: the library sees the recovery key. Change this line only after the same reading of the
 * new version, and name the reader in the pull request.
 */
const READ_VERSION = {
  version: "0.7.2",
  integrity:
    "sha512-yovYRuacJBJkG9fWSwcB2bKZhr58c04DpOXguDU+rAAoJZdi6/J3DtlomkKqdd1MutIptIK+kigWmT7LKz8y7A==",
};

it("is the version that was read", () => {
  const file = path.resolve(import.meta.dirname, "../../package-lock.json");
  const { packages } = JSON.parse(readFileSync(file, "utf8")) as {
    packages: Record<string, unknown>;
  };
  expect(packages["node_modules/qr"]).toMatchObject(READ_VERSION);
});

// V10 of part 01, section 21.2. The secret counts from 0, so nobody can use it.
const CODE = "DV1:000G40R40M30E209185GR38E1W8124GKPKBN:1";
/** Pixels for each square, and squares of white paper around the code. */
const PIXELS = 6;
const PAPER = 6;

function pictureOf(text: string): ImageData {
  const { data, size } = encode(text, { ecc: "M", border: PAPER });
  const side = size * PIXELS;
  const picture = new Uint8ClampedArray(side * side * 4).fill(255);
  for (let y = 0; y < side; y++) {
    for (let x = 0; x < side; x++) {
      if (data[Math.floor(y / PIXELS)]?.[Math.floor(x / PIXELS)] === true) {
        picture.fill(0, (y * side + x) * 4, (y * side + x) * 4 + 3);
      }
    }
  }
  return { width: side, height: side, data: picture } as ImageData;
}

it("reads the code that our paper has", () => {
  expect(decodeQR(pictureOf(CODE))).toBe(CODE);
});

it("throws if the picture has no code", () => {
  const { width, height, data } = pictureOf(CODE);
  data.fill(255);
  expect(() => decodeQR({ width, height, data })).toThrow();
});
