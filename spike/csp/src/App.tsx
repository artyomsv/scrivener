import { i18n } from '@lingui/core';
import { I18nProvider, useLingui } from '@lingui/react';
import { type ComponentType, useEffect, useState } from 'react';
import type { SectionProps } from './section';

type Language = 'en' | 'de';

const catalogs = {
  en: () => import('./locales/en'),
  de: () => import('./locales/de'),
};

async function choose(language: Language): Promise<void> {
  const { messages } = await catalogs[language]();
  i18n.loadAndActivate({ locale: language, messages });
  document.documentElement.lang = language;
}

interface AppProps {
  sections: ComponentType<SectionProps>[];
}

export default function App({ sections }: AppProps) {
  const [ready, setReady] = useState(false);
  useEffect(() => void choose('en').then(() => setReady(true)), []);
  return ready ? (
    <I18nProvider i18n={i18n}>
      <Page sections={sections} />
    </I18nProvider>
  ) : null;
}

function Page({ sections }: AppProps) {
  const { i18n: current } = useLingui();
  return (
    <>
      <section>
        <button type="button" data-testid="lang-en" onClick={() => void choose('en')}>
          English
        </button>
        <button type="button" data-testid="lang-de" onClick={() => void choose('de')}>
          Deutsch
        </button>
        {/* Plural and number formats need the message parts at run time. */}
        <p data-testid="plural-1">{current._('unit.documents', { count: 1 })}</p>
        <p data-testid="plural-2">{current._('unit.documents', { count: 2 })}</p>
      </section>
      {sections.map((Section, index) => (
        <Section key={index} t={(key) => current._(key)} />
      ))}
    </>
  );
}
