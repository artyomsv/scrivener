// Pictures of QR codes for the tests: the path of the sheet, and a video file for the camera.
import { writeFileSync } from 'node:fs';
import { encode } from 'uqr';

export const V10 = 'DV1:000G40R40M30E209185GR38E1W8124GKPKBN:1';

const matrix = (text) => encode(text, { ecc: 'M', border: 4 }).data;

export function pathOf(text) {
  return matrix(text)
    .flatMap((row, y) => row.map((dark, x) => (dark ? `M${x} ${y}h1v1h-1z` : '')))
    .join('');
}

const WIDTH = 640;
const HEIGHT = 480;
const MODULE = 9;
const ANGLE = (6 * Math.PI) / 180;

/** A paper on a grey table, turned a little. Without a text there is only the table. */
export function picture(text) {
  const pixels = new Uint8Array(WIDTH * HEIGHT).fill(120);
  if (!text) return pixels;
  const modules = matrix(text);
  for (let y = 0; y < HEIGHT; y++) {
    for (let x = 0; x < WIDTH; x++) {
      const dx = x - WIDTH / 2;
      const dy = y - HEIGHT / 2;
      const u = (dx * Math.cos(ANGLE) + dy * Math.sin(ANGLE)) / MODULE + modules.length / 2;
      const v = (dy * Math.cos(ANGLE) - dx * Math.sin(ANGLE)) / MODULE + modules.length / 2;
      const dark = modules[Math.floor(v)]?.[Math.floor(u)];
      if (dark !== undefined) pixels[y * WIDTH + x] = (dark ? 45 : 215) + ((x * 7 + y * 13) % 11);
    }
  }
  return pixels;
}

/** The file format that the fake camera of Chromium reads. */
export function writeVideo(file, text) {
  const frame = Buffer.concat([
    Buffer.from('FRAME\n'),
    picture(text),
    Buffer.alloc((WIDTH * HEIGHT) / 2, 128),
  ]);
  const head = Buffer.from(`YUV4MPEG2 W${WIDTH} H${HEIGHT} F10:1 Ip A1:1 C420\n`);
  writeFileSync(file, Buffer.concat([head, ...Array(10).fill(frame)]));
}

/** For browsers without a fake camera file: a canvas as the camera. Runs in the page. */
export function canvasCamera({ pixels, width, height }) {
  const getUserMedia = async () => {
    const canvas = document.createElement('canvas');
    canvas.width = width;
    canvas.height = height;
    const context = canvas.getContext('2d');
    const image = context.createImageData(width, height);
    const grey = atob(pixels);
    for (let i = 0; i < grey.length; i++) image.data.fill(grey.charCodeAt(i), i * 4, i * 4 + 3);
    for (let i = 3; i < image.data.length; i += 4) image.data[i] = 255;
    context.putImageData(image, 0, 0);
    setInterval(() => context.putImageData(image, 0, 0), 50);
    return canvas.captureStream(20);
  };
  Object.defineProperty(navigator, 'mediaDevices', { value: { getUserMedia }, configurable: true });
}

export const cameraInput = (text) => ({
  pixels: Buffer.from(picture(text)).toString('base64'),
  width: WIDTH,
  height: HEIGHT,
});
