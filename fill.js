import { $, ask, attempt, drawForm, hideResult, markFromAddress, showResult } from './page.js';
import { markOf, readCode } from './vault-code.js';

const TEST = '1, save and fill';
const SAVED = {
  offered: 'Yes, it asked me',
  button: 'No, I used the button of the app',
  hand: 'No, I made the entry by hand',
  none: 'I could not save it',
};
const saved = markFromAddress('saved');
// The answer stays for a second check on the same page.
let offered = '';
if (!saved) $('second-device').hidden = false;

async function check(value) {
  const read = await readCode(value);
  if (read.refused) return { passed: false, why: read.refused };
  const mark = await markOf(read.secret);
  read.secret.fill(0);
  if (read.kind !== 'VAULT_CODE') return { passed: false, why: 'This is a recovery key, not a vault code.', mark };
  if (saved && mark !== saved) {
    return { passed: false, why: 'This is another code, not the one that you saved.', mark };
  }
  const why = saved
    ? 'The code is the one that you saved.'
    : 'The code is right. Compare the mark with the first device.';
  return { passed: true, why, mark };
}

drawForm({
  button: 'Check the code',
  onSubmit(value, filled) {
    hideResult();
    attempt(TEST, async () => {
      const { passed, why, mark = '-' } = await check(value);
      const device = saved ? [] : ['Device: second device, or a new visit'];
      const show = (answer) => {
        offered = answer;
        const open = passed && saved && !answer;
        showResult({
          test: TEST,
          passed: open ? null : passed,
          why: open ? `${why} Now answer the question.` : why,
          lines: [
            `Mark: ${mark}`,
            ...filled,
            ...(saved ? [`Did the app offer to save: ${SAVED[answer] ?? 'not answered'}`] : device),
          ],
        });
      };
      if (saved) ask('Did your password app offer to save the code?', SAVED, show, offered);
      show(offered);
      if (passed) {
        $('next').hidden = false;
        $('next-link').href = `replace.html#old=${mark}`;
      }
    });
  },
});
