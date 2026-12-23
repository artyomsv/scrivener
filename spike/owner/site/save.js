import { attempt, drawSaveForm } from './page.js';
import { makeCode } from './vault-code.js';

attempt('1, save and fill', async () => {
  const { code, mark } = await makeCode();
  drawSaveForm(code, () => location.assign(`fill.html#saved=${mark}`));
});
