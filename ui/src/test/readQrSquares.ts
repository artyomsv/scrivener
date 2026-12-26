// Reads the squares of a QR code back, by the rules of ISO/IEC 18004 and without the library that made
// them. A new version of the library must not give a paper that no camera can read. It knows only the
// form of a recovery key: 29 squares on each side, repair level M, capital letters and numbers.

const SIZE = 29;
/** All 70 bytes are in one block, and the last 26 only repair the others. */
const REPAIR_BYTES = 26;
/** This pattern lies over the 15 squares that name the level and the mask. */
const FORMAT_MASK = 0b101010000010010;
const SIGNS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:";

/** Which squares are turned over, for each number of a mask. */
const MASKS: readonly ((x: number, y: number) => boolean)[] = [
  (x, y) => (x + y) % 2 === 0,
  (_, y) => y % 2 === 0,
  (x) => x % 3 === 0,
  (x, y) => (x + y) % 3 === 0,
  (x, y) => (Math.floor(y / 2) + Math.floor(x / 3)) % 2 === 0,
  (x, y) => ((x * y) % 2) + ((x * y) % 3) === 0,
  (x, y) => (((x * y) % 2) + ((x * y) % 3)) % 2 === 0,
  (x, y) => (((x + y) % 2) + ((x * y) % 3)) % 2 === 0,
];

type IsDark = (x: number, y: number) => boolean;

function numberOf(bits: readonly boolean[]): number {
  return bits.reduce((sum, bit) => sum * 2 + Number(bit), 0);
}

/** The squares that hold no text: three corners, two dotted lines and the small pattern. */
function isFixed(x: number, y: number): boolean {
  const isCorner =
    (x < 9 && y < 9) || (x >= SIZE - 8 && y < 9) || (x < 9 && y >= SIZE - 8);
  const isSmallPattern = x >= 20 && x <= 24 && y >= 20 && y <= 24;
  return isCorner || isSmallPattern || x === 6 || y === 6;
}

function maskOf(isDark: IsDark): number {
  const near = [0, 1, 2, 3, 4, 5, 7, 8];
  const first = [
    ...near.map((x) => isDark(x, 8)),
    ...[7, 5, 4, 3, 2, 1, 0].map((y) => isDark(8, y)),
  ];
  const second = [
    ...[1, 2, 3, 4, 5, 6, 7].map((each) => isDark(8, SIZE - each)),
    ...[8, 7, 6, 5, 4, 3, 2, 1].map((each) => isDark(SIZE - each, 8)),
  ];
  const format = numberOf(first) ^ FORMAT_MASK;
  if (numberOf(second) !== numberOf(first)) throw new Error("Two formats");
  if (format >> 13 !== 0) throw new Error("Not the repair level M");
  return format >> 10;
}

/** From the right to the left in pairs of columns, up and down in turn. */
function bitsOf(isDark: IsDark): boolean[] {
  const isTurned = MASKS[maskOf(isDark)];
  const columns = [28, 26, 24, 22, 20, 18, 16, 14, 12, 10, 8, 5, 3, 1];
  return columns.flatMap((right, pair) =>
    Array.from({ length: SIZE }, (_, each) =>
      pair % 2 === 0 ? SIZE - 1 - each : each,
    ).flatMap((y) =>
      [right, right - 1]
        .filter((x) => !isFixed(x, y))
        .map((x) => isDark(x, y) !== isTurned?.(x, y)),
    ),
  );
}

/** Multiplies in the field with 256 numbers that QR codes use. */
function times(a: number, b: number): number {
  let product = 0;
  for (let bit = 7; bit >= 0; bit--) {
    product = (product << 1) ^ (product > 127 ? 0x11d : 0);
    if ((b >> bit) & 1) product ^= a;
  }
  return product;
}

/** Without a mistake, the bytes as a polynomial are 0 at each of these places. */
function checkRepairBytes(bytes: readonly number[]): void {
  let place = 1;
  for (let each = 0; each < REPAIR_BYTES; each++) {
    const at = place;
    if (bytes.reduce((sum, byte) => times(sum, at) ^ byte, 0) !== 0) {
      throw new Error("The repair bytes do not fit");
    }
    place = times(place, 2);
  }
}

/** The text in the squares. Throws if one of them is wrong. */
export function readQrSquares(isDark: IsDark): string {
  const bits = bitsOf(isDark);
  const bytes = Array.from({ length: Math.floor(bits.length / 8) }, (_, each) =>
    numberOf(bits.slice(each * 8, each * 8 + 8)),
  );
  checkRepairBytes(bytes);
  let next = 0;
  const take = (length: number) => {
    next += length;
    return numberOf(bits.slice(next - length, next));
  };
  if (take(4) !== 0b0010) throw new Error("Not the form for capital letters");
  let left = take(9);
  let text = "";
  for (; left > 1; left -= 2) {
    const two = take(11);
    text += SIGNS.charAt(Math.floor(two / 45)) + SIGNS.charAt(two % 45);
  }
  return left === 1 ? text + SIGNS.charAt(take(6)) : text;
}
