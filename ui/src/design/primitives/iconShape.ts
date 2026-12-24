export interface IconShape {
  /** The path on a grid of 24 px. */
  d: string;
  /** Filled. Without it the shape is a line of 2 px. */
  solid?: true;
  /** Lengths of the lines and gaps of a dashed line. */
  dash?: string;
}
