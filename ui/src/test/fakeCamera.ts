import { type Mock, vi } from "vitest";

// jsdom has no camera, no video and no canvas.

export interface FakeCamera {
  getUserMedia: Mock<() => Promise<unknown>>;
  stopTrack: ReturnType<typeof vi.fn>;
  /** The camera was pulled out. */
  pullOut: () => void;
  /** Each picture that the page took. */
  pictures: Uint8ClampedArray[];
  /** The canvas of the last picture. */
  canvas: () => HTMLCanvasElement | undefined;
}

/** One bright dot stands for the picture of the key. */
const DOT = 255;

export function startFakeCamera(): FakeCamera {
  const track = new EventTarget();
  const stopTrack = vi.fn();
  const stream = {
    getTracks: () => [Object.assign(track, { stop: stopTrack })],
  };
  const getUserMedia = vi
    .fn<() => Promise<unknown>>()
    .mockResolvedValue(stream);
  const pictures: Uint8ClampedArray[] = [];
  // Not a new "navigator": the other functions of jsdom work only on the real one.
  Object.defineProperty(navigator, "mediaDevices", {
    configurable: true,
    value: { getUserMedia },
  });
  vi.spyOn(HTMLMediaElement.prototype, "play").mockResolvedValue(undefined);
  vi.spyOn(HTMLVideoElement.prototype, "videoWidth", "get").mockReturnValue(2);
  vi.spyOn(HTMLVideoElement.prototype, "videoHeight", "get").mockReturnValue(2);
  const context = {
    drawImage: vi.fn(),
    clearRect: vi.fn(),
    getImageData: (_x: number, _y: number, width: number, height: number) => {
      const data = new Uint8ClampedArray(width * height * 4).fill(DOT);
      pictures.push(data);
      return { width, height, data };
    },
  };
  const getContext = vi
    .spyOn(HTMLCanvasElement.prototype, "getContext")
    .mockReturnValue(context as unknown as CanvasRenderingContext2D);
  return {
    getUserMedia,
    stopTrack,
    pullOut: () => {
      track.dispatchEvent(new Event("ended"));
    },
    pictures,
    canvas: () => getContext.mock.contexts.at(-1) as HTMLCanvasElement,
  };
}
