import { correction, generate } from 'lean-qr';
import { toSvg } from 'lean-qr/extras/svg';
import type { SectionProps } from './section';
import { Sheet } from './Sheet';
import { RECOVERY_QR } from './testValue';

function draw(place: HTMLElement | null): void {
  const code = generate(RECOVERY_QR, { minCorrectionLevel: correction.M });
  place?.replaceChildren(toSvg(code, document, { on: 'black', off: 'white' }));
}

export default function LeanQrSection({ t }: SectionProps) {
  return (
    <Sheet t={t} library="lean-qr">
      <div ref={draw} />
    </Sheet>
  );
}
