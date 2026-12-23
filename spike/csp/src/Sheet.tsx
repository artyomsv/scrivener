import type { ReactNode } from 'react';
import type { SectionProps } from './section';
import { RECOVERY_KEY } from './testValue';

interface SheetProps extends SectionProps {
  library: string;
  children: ReactNode;
}

export function Sheet({ t, library, children }: SheetProps) {
  return (
    <section className="sheet">
      <h2>TEST - {t('sheet.title')}</h2>
      <p>{RECOVERY_KEY}</p>
      <div data-testid={`qr-${library}`}>{children}</div>
      <p>TEST - {library}</p>
    </section>
  );
}
