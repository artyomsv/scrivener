import { $, attempt, drawForm, drawSaveForm, markFromAddress } from './page.js';
import { makeCode, markOf, readCode } from './vault-code.js';

const TEST = '2, replace the code';

async function newCode(old) {
  const { code, mark } = await makeCode();
  $('task').textContent =
    'This is a new code for the same user name. Save it in your password app, and let it change the old entry.';
  drawSaveForm(code, () => location.assign(`replace-fill.html#old=${old}&new=${mark}`));
}

function oldCode() {
  $('task').textContent = 'First let your password app fill in the code of test 1.';
  drawForm({
    button: 'Next',
    onSubmit(value) {
      attempt(TEST, async () => {
        const read = await readCode(value);
        if (read.refused || read.kind !== 'VAULT_CODE') {
          $('message').textContent = `${read.refused ?? 'This is a recovery key.'} If your app has no TEST code, do test 1 first.`;
          return;
        }
        $('message').textContent = '';
        await newCode(await markOf(read.secret));
      });
    },
  });
}

const old = markFromAddress('old');
if (old) attempt(TEST, () => newCode(old));
else oldCode();
