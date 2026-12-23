import { type FormEvent, useRef, useState } from 'react';
import { kindOf, type SecretKind } from './checkGroup';
import type { SectionProps } from './section';

/** The unlock form of part 01, section 8.1, without the request. */
export default function VaultCodeForm({ t }: SectionProps) {
  const field = useRef<HTMLInputElement>(null);
  const [shown, setShown] = useState(false);
  const [kind, setKind] = useState<SecretKind>();

  async function submit(event: FormEvent): Promise<void> {
    event.preventDefault();
    const input = field.current!;
    input.type = 'password';
    setShown(false);
    const entered = input.value;
    input.value = '';
    setKind(await kindOf(entered));
  }

  return (
    <section>
      <form method="post" data-testid="vault-form" onSubmit={(event) => void submit(event)}>
        <label>
          {t('unlock.entry')}
          <input
            name="username"
            autoComplete="username"
            readOnly
            defaultValue="TEST-app vault"
            data-testid="username"
          />
        </label>
        <label>
          {t('unlock.code')}
          <input
            ref={field}
            name="password"
            type={shown ? 'text' : 'password'}
            autoComplete="current-password"
            spellCheck={false}
            autoCapitalize="characters"
            data-testid="code"
          />
        </label>
        <button type="button" data-testid="show" onClick={() => setShown(!shown)}>
          {t(shown ? 'unlock.hide' : 'unlock.show')}
        </button>
        <button type="submit" data-testid="submit">
          {t('unlock.submit')}
        </button>
      </form>
      <p>{t('unlock.hint')}</p>
      {/* A style property goes through the CSSOM, which the policy permits. */}
      <p data-testid="kind" data-kind={kind} style={{ fontWeight: 700 }}>
        {kind && t(`unlock.${kind}`)}
      </p>
    </section>
  );
}
