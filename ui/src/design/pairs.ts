// The pairs of colours that the UI uses (part 08, section 15.3). T-A11-04 calculates the contrast of
// each one in both themes, and lint/tokenUse.ts refuses a rule in CSS with a pair that is not here.
// Never field orange on "sunken": it is only 2.6 there.

export interface Pair {
  /** The token of the text, icon, border or ring. */
  on: string;
  /** The token of the ground behind it. */
  ground: string;
  /** 4.5 for text. 3 for large text, icons, borders of inputs and the focus ring. */
  limit: 4.5 | 3;
}

const GROUNDS = [
  "--color-bg",
  "--color-surface",
  "--color-surface-raised",
  "--color-sunken",
  "--color-primary-soft",
];
const NOTICES = ["info", "success", "warning", "danger"];

/** Each of the first on each of the second. */
function each(limit: Pair["limit"], on: string[], grounds: string[]): Pair[] {
  return on.flatMap((name) =>
    grounds.map((ground) => ({ on: name, ground, limit })),
  );
}

export const PAIRS: readonly Pair[] = [
  ...each(
    4.5,
    [
      "--color-ink",
      "--color-ink-muted",
      ...NOTICES.map((name) => `--color-${name}`),
      "--color-machine",
      "--color-calculated",
      "--color-checked",
      "--color-unclear",
      "--color-citation",
      "--color-locked",
      "--color-open",
    ],
    GROUNDS,
  ),
  ...NOTICES.flatMap((name) =>
    each(4.5, ["--color-ink", `--color-${name}`], [`--color-${name}-soft`]),
  ),
  ...each(4.5, ["--color-on-primary"], ["--color-primary"]),
  ...each(4.5, ["--color-bg", "--color-surface"], ["--color-ink"]),
  ...each(4.5, ["--brand-slab-locked"], ["--brand-on-slab-locked"]),
  ...each(4.5, ["--color-on-accent"], ["--color-accent"]),
  ...["slab-locked", "slab-open", "source", "danger-solid"].flatMap((name) =>
    each(4.5, [`--brand-on-${name}`], [`--brand-${name}`]),
  ),
  ...each(
    3,
    ["--color-line-strong", "--color-primary", "--color-focus"],
    GROUNDS,
  ),
  ...each(
    3,
    [
      "--color-accent",
      "--brand-slab-open",
      "--brand-source",
      "--brand-danger-solid",
    ],
    ["--color-bg", "--color-surface", "--color-surface-raised"],
  ),
  ...each(3, ["--brand-slab-line"], ["--color-bg", "--color-surface"]),
];
