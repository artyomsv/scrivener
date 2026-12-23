import { $, attempt, copy, drawForm, hideResult, showResult } from './page.js';
import { readCode } from './vault-code.js';

const TEST = '5, CSP';

$('copy-code').addEventListener('click', () => copy($('test-code').textContent, $('code-message'), $('test-code')));

function judge(works, violations, read) {
  if (!works) return { passed: false, why: 'The list does not work in this browser.' };
  if (violations.length) return { passed: false, why: `The page saw ${violations.length} violations.` };
  if (read.refused) return { passed: false, why: `The page saw 0 violations, but no code came in. ${read.refused}` };
  return { passed: true, why: 'The page saw 0 violations.' };
}

drawForm({
  button: 'Check',
  onSubmit(value, filled) {
    hideResult();
    attempt(TEST, async () => {
      const read = await readCode(value);
      read.secret?.fill(0);
      const works = await window.cspLog.hearsPlanted();
      const violations = window.cspLog.all();
      showResult({
        test: TEST,
        ...judge(works, violations, read),
        lines: [
          ...filled,
          `The list works (planted violation heard): ${works ? 'yes' : 'no'}`,
          ...violations.map(
            ({ directive, blocked, source, line, element }, i) =>
              `${i + 1}. ${directive}, blocked: ${blocked}, from: ${source} line ${line}, at: ${element}`,
          ),
        ],
      });
    });
  },
});
