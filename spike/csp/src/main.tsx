import './style.css';
import { type ComponentType, lazy, Suspense } from 'react';
import { createRoot } from 'react-dom/client';
import type { SectionProps } from './section';

const params = new URLSearchParams(location.search);
const part = params.get('part') ?? 'all';

const sections: Record<string, ComponentType<SectionProps>> = {
  react: lazy(() => import('./VaultCodeForm')),
  'react-aria': lazy(() => import('./AriaSection')),
  uqr: lazy(() => import('./UqrSection')),
  'lean-qr': lazy(() => import('./LeanQrSection')),
};
const App = lazy(() => import('./App'));

// React Aria adds its style only if no element has this ID. The real app would have it in index.html.
if (params.has('placeholder')) {
  const placeholder = document.createElement('meta');
  placeholder.id = 'react-aria-pressable-style';
  document.head.append(placeholder);
}

if (params.has('plant')) void import('./plant');

const Alone = sections[part];
createRoot(document.getElementById('root')!).render(
  <Suspense>
    {Alone ? (
      <Alone t={(key) => key} />
    ) : (
      <App sections={part === 'all' ? Object.values(sections) : []} />
    )}
  </Suspense>,
);
