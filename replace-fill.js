import { $, ask, attempt, drawForm, hideResult, markFromAddress, showResult } from './page.js';
import { markOf, readCode } from './vault-code.js';

const TEST = '2, replace the code';
const APP = {
  asked: 'It asked me, then it changed the entry',
  changed: 'It changed the entry and did not ask',
  second: 'It made a second entry',
  hand: 'It did nothing. I changed the entry by hand',
};
const GOOD = ['asked', 'changed'];
const old = markFromAddress('old');
const fresh = markFromAddress('new');

async function whichCode(value) {
  const read = await readCode(value);
  if (read.refused) return { code: 'no right code', why: read.refused, mark: '-' };
  const mark = await markOf(read.secret);
  read.secret.fill(0);
  if (mark === fresh) return { code: 'NEW', why: 'The app gave the NEW code.', mark };
  if (mark === old) return { code: 'OLD', why: 'The app gave the OLD code.', mark };
  return { code: 'another code', why: 'The app gave another code, not the old and not the new one.', mark };
}

function judge(code, why, answer) {
  if (code !== 'NEW') return { passed: false, why };
  if (!answer) return { passed: null, why: `${why} Now answer the question.` };
  if (GOOD.includes(answer)) return { passed: true, why };
  const but = answer === 'second' ? 'there is a second entry' : 'it did not change the entry';
  return { passed: false, why: `${why} But ${but}.` };
}

if (old && fresh) {
  drawForm({
    button: 'Check the code',
    onSubmit(value, filled) {
      hideResult();
      attempt(TEST, async () => {
        const { code, why, mark } = await whichCode(value);
        const show = (answer) =>
          showResult({
            test: TEST,
            ...judge(code, why, answer),
            lines: [
              `Code: ${code}`,
              `The app: ${APP[answer] ?? 'not answered'}`,
              `Marks: old ${old}, new ${fresh}, filled in ${mark}`,
              ...filled,
            ],
          });
        ask('What did your password app do when you saved the new code?', APP, show);
        show('');
      });
    },
  });
} else {
  $('task').hidden = true;
  $('start-again').hidden = false;
}
