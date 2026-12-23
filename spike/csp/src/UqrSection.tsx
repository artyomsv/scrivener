import { encode } from 'uqr';
import type { SectionProps } from './section';
import { Sheet } from './Sheet';
import { RECOVERY_QR } from './testValue';

export default function UqrSection({ t }: SectionProps) {
  // The library gives only the matrix. React makes the SVG elements, so there is no HTML text.
  const { data, size } = encode(RECOVERY_QR, { ecc: 'M', border: 4 });
  const path = data
    .flatMap((row, y) => row.map((dark, x) => (dark ? `M${x} ${y}h1v1h-1z` : '')))
    .join('');
  return (
    <Sheet t={t} library="uqr">
      <svg viewBox={`0 0 ${size} ${size}`} shapeRendering="crispEdges" role="img">
        <rect width={size} height={size} fill="white" />
        <path d={path} fill="black" />
      </svg>
    </Sheet>
  );
}
