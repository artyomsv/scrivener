// The parts that all test pages use: the result, the button "Copy the result" and the code form.

export const $ = (id) => document.getElementById(id);

export function element(name, attributes = {}, ...children) {
  const node = document.createElement(name);
  for (const [key, value] of Object.entries(attributes)) node.setAttribute(key, value);
  node.append(...children);
  return node;
}

const verdict = element('p', { id: 'verdict', role: 'status' });
const reason = element('p', { id: 'reason' });
const question = element('div', { id: 'question' });
const text = element('pre', { id: 'result' });
const copyButton = element('button', { id: 'copy-result', type: 'button' }, 'Copy the result');
const copyMessage = element('p', { id: 'copy-message', role: 'status' });
const area = element('section', { id: 'result-area', hidden: '' });
area.append(verdict, reason, question, text, copyButton, copyMessage);
$('result-place')?.replaceWith(area);

/** passed: true, false, or null when a question is still open. */
export function showResult({ test, passed, why, lines = [] }) {
  const word = passed === null ? 'ONE QUESTION' : passed ? 'PASSED' : 'FAILED';
  verdict.textContent = word;
  verdict.dataset.word = word;
  reason.textContent = why;
  text.textContent = [
    `Test ${test}`,
    `Result: ${word}. ${why}`,
    ...lines,
    `CSP violations on this page: ${window.cspLog.all().length}`,
    `Browser: ${navigator.userAgent}`,
  ].join('\n');
  copyButton.disabled = passed === null;
  copyMessage.textContent = '';
  if (area.hidden) {
    area.hidden = false;
    area.scrollIntoView();
  }
}

export function hideResult() {
  area.hidden = true;
  question.replaceChildren();
}

/** Runs the work. An error of the browser is a result, not a silent stop. */
export async function attempt(test, work) {
  try {
    if (!window.isSecureContext || !crypto.subtle) throw new Error('The page needs an https address.');
    await work();
  } catch (error) {
    showResult({ test, passed: false, why: `This browser cannot do it: ${error.name}. ${error.message}` });
  }
}

/** Asks one question below the result. The answer comes back each time it changes. */
export function ask(label, answers, changed, chosen = '') {
  const select = element('select', { id: 'answer' }, element('option', { value: '' }, 'Choose an answer'));
  for (const [value, answer] of Object.entries(answers)) {
    select.append(element('option', { value }, answer));
  }
  select.value = chosen;
  select.addEventListener('change', () => changed(select.value));
  question.replaceChildren(element('label', { for: 'answer' }, label), select);
}

export async function copy(value, message, fallback) {
  try {
    await navigator.clipboard.writeText(value);
    message.textContent = 'Copied.';
  } catch {
    getSelection().selectAllChildren(fallback);
    message.textContent = 'Copy did not work. The text is selected: copy it by hand.';
  }
}
copyButton.addEventListener('click', () => copy(text.textContent, copyMessage, text));

/** Says how the text came into the field. It keeps the kinds of the events, never the text. */
function watchField(field) {
  const kinds = new Map();
  let typed = 0;
  let pasted = false;
  const count = (kind) => kinds.set(kind, (kinds.get(kind) ?? 0) + 1);
  field.addEventListener('paste', () => {
    pasted = true;
    count('paste');
  });
  field.addEventListener('input', (event) => {
    count(event.inputType || 'no kind');
    if (event.inputType === 'insertFromPaste') pasted = true;
    if (/^insert(Composition)?Text$/.test(event.inputType)) typed++;
  });
  return (value) => {
    const events = [...kinds].map(([kind, times]) => `${kind} ${times}`).join(', ') || 'none';
    let by = 'password app or browser';
    if (value === '') by = 'nothing';
    else if (pasted) by = 'pasted by hand';
    else if (typed > 3) by = 'typed, or a password app that types';
    else if (typed > 0) by = 'keyboard, in one piece';
    kinds.clear();
    typed = 0;
    pasted = false;
    return [`Filled by: ${by}`, `Field events: ${events}`];
  };
}

/**
 * The form of part 01, section 8.1. The script draws it, so there is no form without the script.
 * With a code it is the form for saving, without a code the form for filling in.
 */
export function drawForm({ button, code, onSubmit }) {
  const name = element('input', {
    id: 'name',
    name: 'username',
    autocomplete: 'username',
    value: 'TEST vault',
    readonly: '',
  });
  const field = element('input', {
    id: 'code',
    name: 'password',
    type: 'password',
    autocomplete: code ? 'new-password' : 'current-password',
    spellcheck: 'false',
    autocapitalize: 'characters',
  });
  const form = element(
    'form',
    { method: 'post' },
    element('label', { for: 'name' }, 'User name'),
    name,
    element('label', { for: 'code' }, 'Vault code'),
    field,
  );
  if (code) {
    field.value = code;
    const shown = element('p', { id: 'shown', class: 'code' }, code);
    const message = element('p', { id: 'code-message', role: 'status' });
    const copyCode = element('button', { id: 'copy-code', type: 'button', class: 'quiet' }, 'Copy the code');
    copyCode.addEventListener('click', () => copy(code, message, shown));
    form.append(shown, copyCode, message);
  }
  form.append(element('button', { id: 'submit' }, button));
  const howFilled = watchField(field);
  form.addEventListener('submit', (event) => {
    event.preventDefault();
    const value = field.value;
    if (!code) field.value = '';
    onSubmit(value, howFilled(value), field);
  });
  $('form-place').replaceChildren(form);
}

/** The form for saving. A password app may put in an own password: then the code comes back. */
export function drawSaveForm(code, saved) {
  drawForm({
    button: 'I saved it. Next',
    code,
    onSubmit(value, _, field) {
      if (value === code) {
        saved();
        return;
      }
      field.value = code;
      $('code-message').textContent =
        'Your password app put in its own password. The TEST code is back in the field. Save this one.';
    },
  });
}

/** Marks travel after the "#", so no server gets them. A mark is not the code. */
export function markFromAddress(name) {
  const mark = new URLSearchParams(location.hash.slice(1)).get(name);
  return /^[0-9a-f]{8}$/.test(mark ?? '') ? mark : null;
}
