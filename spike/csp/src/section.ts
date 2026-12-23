/** Each part gets its texts from outside, so that it can run without Lingui. */
export interface SectionProps {
  t: (key: string) => string;
}
