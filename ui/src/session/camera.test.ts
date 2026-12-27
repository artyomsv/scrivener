import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { type FakeCamera, startFakeCamera } from "../test/fakeCamera";
import { CAMERA_TIME_MS, watchCamera } from "./camera";

let camera: FakeCamera;
let video: HTMLVideoElement;
let off: AbortController;
const isFound = vi.fn<(picture: ImageData) => boolean>();

beforeEach(() => {
  vi.useFakeTimers();
  camera = startFakeCamera();
  video = document.createElement("video");
  off = new AbortController();
  isFound.mockReset().mockReturnValue(false);
});

afterEach(() => {
  vi.useRealTimers();
});

function watch() {
  return watchCamera(video, isFound, off.signal);
}

function expectOff(): void {
  expect(camera.stopTrack).toHaveBeenCalledOnce();
  expect(video.srcObject).toBeNull();
}

/** No picture comes any more. */
async function expectQuiet(): Promise<void> {
  const before = isFound.mock.calls.length;
  await vi.advanceTimersByTimeAsync(CAMERA_TIME_MS);
  expect(isFound).toHaveBeenCalledTimes(before);
}

it("asks for a picture without sound", async () => {
  isFound.mockReturnValue(true);
  await watch();
  expect(camera.getUserMedia).toHaveBeenCalledExactlyOnceWith(
    expect.objectContaining({ audio: false }),
  );
});

describe("the camera goes off", () => {
  it("at a result", async () => {
    isFound.mockReturnValueOnce(false).mockReturnValue(true);
    const end = watch();
    await vi.advanceTimersByTimeAsync(1000);
    await expect(end).resolves.toBe("FOUND");
    expect(isFound).toHaveBeenCalledTimes(2);
    expectOff();
    await expectQuiet();
  });

  it("at a stop between two pictures", async () => {
    const end = watch();
    await vi.advanceTimersByTimeAsync(10);
    expect(isFound).toHaveBeenCalledOnce();
    off.abort();
    await expect(end).resolves.toBe("STOPPED");
    expectOff();
    await expectQuiet();
  });

  it("at a stop while the browser asks for the permission", async () => {
    const answer = Promise.withResolvers<unknown>();
    const stream = await camera.getUserMedia();
    camera.getUserMedia.mockReturnValue(answer.promise);
    const end = watch();
    off.abort();
    answer.resolve(stream);
    await expect(end).resolves.toBe("STOPPED");
    expectOff();
    expect(isFound).not.toHaveBeenCalled();
  });

  it("after the time limit", async () => {
    const end = watch();
    await vi.advanceTimersByTimeAsync(CAMERA_TIME_MS - 1);
    expect(camera.stopTrack).not.toHaveBeenCalled();
    await vi.advanceTimersByTimeAsync(1);
    await expect(end).resolves.toBe("TIME_OVER");
    expectOff();
    await expectQuiet();
  });

  it("after the time limit, also if the video never starts", async () => {
    vi.spyOn(HTMLMediaElement.prototype, "play").mockReturnValue(
      Promise.withResolvers<undefined>().promise,
    );
    const end = watch();
    await vi.advanceTimersByTimeAsync(CAMERA_TIME_MS);
    await expect(end).resolves.toBe("TIME_OVER");
    expectOff();
  });

  it("when somebody pulls it out", async () => {
    const end = watch();
    await vi.advanceTimersByTimeAsync(10);
    camera.pullOut();
    await expect(end).resolves.toBe("FAILED");
    expectOff();
  });

  it("when the video does not start", async () => {
    vi.spyOn(HTMLMediaElement.prototype, "play").mockRejectedValue(
      new Error("TEST"),
    );
    await expect(watch()).resolves.toBe("FAILED");
    expectOff();
  });

  it("when something fails directly after it went on", async () => {
    const stream = (await camera.getUserMedia()) as MediaStream;
    for (const track of stream.getTracks()) {
      vi.spyOn(track, "addEventListener").mockImplementation(() => {
        throw new Error("TEST");
      });
    }
    await expect(watch()).resolves.toBe("FAILED");
    expectOff();
  });

  it("when a picture cannot be read", async () => {
    isFound.mockImplementation(() => {
      throw new Error("TEST");
    });
    await expect(watch()).resolves.toBe("FAILED");
    expectOff();
    await expectQuiet();
  });
});

it("clears each picture, with and without a result", async () => {
  const seen: number[] = [];
  isFound.mockImplementation(({ data }) => {
    seen.push(data[0] ?? 0);
    return seen.length === 2;
  });
  const end = watch();
  await vi.advanceTimersByTimeAsync(1000);
  await end;
  expect(seen).toEqual([255, 255]);
  expect(camera.pictures).toHaveLength(2);
  for (const picture of camera.pictures) {
    expect(picture.every((each) => each === 0)).toBe(true);
  }
});

it("empties the canvas when the camera goes off", async () => {
  const widths: (number | undefined)[] = [];
  isFound.mockImplementation(() => {
    widths.push(camera.canvas()?.width);
    return true;
  });
  await watch();
  // The search must first see a canvas with a picture.
  expect(widths).toEqual([2]);
  expect(camera.canvas()?.width).toBe(0);
});

it("gives a large picture to the library in a small size", async () => {
  vi.spyOn(HTMLVideoElement.prototype, "videoWidth", "get").mockReturnValue(
    1280,
  );
  vi.spyOn(HTMLVideoElement.prototype, "videoHeight", "get").mockReturnValue(
    960,
  );
  isFound.mockReturnValue(true);
  await watch();
  expect(isFound).toHaveBeenCalledExactlyOnceWith(
    expect.objectContaining({ width: 800, height: 600 }),
  );
});

it.each([
  ["NotAllowedError", "REFUSED"],
  ["SecurityError", "REFUSED"],
  ["NotFoundError", "NO_CAMERA"],
  ["NotReadableError", "FAILED"],
])("says why there is no picture: %s", async (name, why) => {
  camera.getUserMedia.mockRejectedValue(
    Object.assign(new Error("TEST"), { name }),
  );
  await expect(watch()).resolves.toBe(why);
});

it("knows a browser without camera functions", async () => {
  vi.stubGlobal("navigator", {});
  await expect(watch()).resolves.toBe("NO_CAMERA");
});
