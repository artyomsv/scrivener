// Draws the form of part 01, section 8.1, and compares the result with the published test values.

const VAULT_ID = '00000000-0000-4000-8000-000000000001';
const METHOD_ID = '00000000-0000-4000-8000-000000000002';
// V1 and V3c of part 01, section 21.2.
const V1 = 'e71a44e2740ff5fb772d149e93d1ae4d4f8f61a2cc4085d733f3e4f1caf65a39';
const V3C = '5de4e208734bf51a5baccb3367290e7a32e515e1e802f4ec278358be43b3f620';

function element(name, attributes, ...children) {
  const node = document.createElement(name);
  for (const [key, value] of Object.entries(attributes)) {
    node.setAttribute(key, value);
  }
  node.append(...children);
  return node;
}

const user = element('input', { id: 'user', autocomplete: 'username', readonly: '', value: 'TEST vault' });
const code = element('input', {
  id: 'code',
  type: 'password',
  autocomplete: 'current-password',
  spellcheck: 'false',
  autocapitalize: 'characters',
});
const result = element('p', { id: 'result', role: 'status' });
const form = element(
  'form',
  { method: 'post' },
  element('p', {}, element('label', { for: 'user' }, 'User name'), ' ', user),
  element('p', {}, element('label', { for: 'code' }, 'TEST code'), ' ', code),
  element('button', { type: 'submit' }, 'Compare'),
);

async function compare(entered) {
  const keys = await deriveKeys(entered, VAULT_ID, METHOD_ID);
  if (keys.refused) {
    return `REFUSED: ${keys.refused}`;
  }
  // No key is shown: a person could enter a real code by mistake.
  return keys.unlockKey === V1 && keys.publicKey === V3C ? 'SAME: unlock key and public key' : 'DIFFERENT';
}

form.addEventListener('submit', (event) => {
  event.preventDefault();
  const entered = code.value;
  code.value = '';
  result.textContent = '';
  compare(entered).then(
    (text) => (result.textContent = text),
    (error) => (result.textContent = `NOT POSSIBLE: ${error.name}`),
  );
});

document.body.append(form, result, element('p', {}, navigator.userAgent));
