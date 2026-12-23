import { $, attempt, hideResult, showResult } from './page.js';
import { readCode } from './vault-code.js';

const TEST = '4, camera';
// V10 of part 01, section 21.2: a counting test value that opens nothing.
const V10 = 'DV1:000G40R40M30E209185GR38E1W8124GKPKBN:1';
const LIMIT_SECONDS = 60;
const PICTURE = 800;
const video = $('video');
const canvas = document.createElement('canvas');
let stop = null;

const wait = (ms) => new Promise((done) => setTimeout(done, ms));

/** The reader of the browser, if it has one that reads QR codes. */
async function ownReader() {
  try {
    const formats = await BarcodeDetector.getSupportedFormats();
    return formats.includes('qr_code') ? new BarcodeDetector({ formats: ['qr_code'] }) : null;
  } catch {
    return null;
  }
}

async function readWithBrowser(reader) {
  const late = wait(3000).then(() => Promise.reject(new Error('late')));
  const [found] = await Promise.race([reader.detect(video), late]);
  return found?.rawValue ?? null;
}

function readWithLibrary() {
  const scale = Math.min(1, PICTURE / Math.max(video.videoWidth, video.videoHeight));
  canvas.width = Math.round(video.videoWidth * scale);
  canvas.height = Math.round(video.videoHeight * scale);
  const context = canvas.getContext('2d', { willReadFrequently: true });
  context.drawImage(video, 0, 0, canvas.width, canvas.height);
  const { data } = context.getImageData(0, 0, canvas.width, canvas.height);
  return window.jsQR(data, canvas.width, canvas.height, { inversionAttempts: 'dontInvert' })?.data || null;
}

/** The text itself is never shown: a person could hold a real sheet in front of the camera. */
async function judge(text) {
  const parts = /^DV1:([0-9A-Z]{36}):[1-9][0-9]*$/.exec(text);
  if (!parts) return 'This is another QR code, not the TEST sheet.';
  const read = await readCode(parts[1]);
  if (read.refused) return 'The check group does not fit.';
  if (read.kind !== 'RECOVERY_KEY') return 'This is not a recovery key.';
  return text === V10 ? null : 'This is another recovery key, not the TEST sheet.';
}

async function scan(stopped) {
  const stream = await navigator.mediaDevices.getUserMedia({
    audio: false,
    video: { facingMode: { ideal: 'environment' }, width: { ideal: 1280 }, height: { ideal: 720 } },
  });
  let browserReader = await ownReader();
  const lines = [`Browser has its own QR reader: ${browserReader ? 'yes' : 'no'}`];
  try {
    video.srcObject = stream;
    video.hidden = false;
    $('stop').hidden = false;
    await video.play();
    const start = performance.now();
    const seconds = () => (performance.now() - start) / 1000;
    let text = null;
    while (!text && !stopped() && seconds() < LIMIT_SECONDS) {
      if (browserReader) {
        text = await readWithBrowser(browserReader).catch(() => (browserReader = null));
      } else if (video.videoWidth) {
        text = readWithLibrary();
      }
      if (!text) await wait(60);
    }
    const time = seconds().toFixed(1);
    lines.push(`Read by: ${text ? (browserReader ? 'the browser' : 'jsQR') : 'nothing'}`);
    lines.push(`Time from the first picture: ${time} seconds`, `Picture: ${video.videoWidth} x ${video.videoHeight}`);
    if (!text) {
      const why = stopped() ? 'You stopped before a code was read.' : `No code was read in ${LIMIT_SECONDS} seconds.`;
      return { passed: false, why, lines };
    }
    const problem = await judge(text);
    return { passed: !problem, why: problem ?? `The camera read the sheet in ${time} seconds.`, lines };
  } finally {
    stream.getTracks().forEach((track) => track.stop());
    video.srcObject = null;
    video.hidden = true;
    $('stop').hidden = true;
  }
}

$('start').addEventListener('click', async () => {
  let stopNow = false;
  stop = () => (stopNow = true);
  hideResult();
  $('start').disabled = true;
  await attempt(TEST, async () => showResult({ test: TEST, ...(await scan(() => stopNow)) }));
  $('start').disabled = false;
});
$('stop').addEventListener('click', () => stop?.());
