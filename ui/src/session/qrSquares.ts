import { encode } from "uqr";

export interface QrSquares {
  /** The number of squares on each side. */
  size: number;
  /** The dark squares as the "d" of one path. The first square is at 0,0. */
  path: string;
}

/** A person can fold the paper or put a glass on it, so 15% of the squares may be missing. */
const REPAIR = "M";

/** The library gives only the squares. Its own picture would be HTML as text. */
export function qrSquares(text: string): QrSquares {
  const { data, size } = encode(text, { ecc: REPAIR, border: 0 });
  const rows = data.flatMap((row, y) =>
    row.map((isDark, x) =>
      isDark ? `M${String(x)} ${String(y)}h1v1h-1z` : "",
    ),
  );
  return { size, path: rows.join("") };
}
