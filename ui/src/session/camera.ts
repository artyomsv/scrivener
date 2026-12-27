/** Why the camera is off. */
export type CameraEnd =
  | "FOUND"
  | "STOPPED"
  | "HIDDEN"
  | "TIME_OVER"
  | "REFUSED"
  | "NO_CAMERA"
  | "FAILED";

/** Part 08, section 5. A camera that nobody needs must not stay on. */
export const CAMERA_TIME_MS = 60_000;
/** Time for the page between two pictures. */
const PAUSE_MS = 150;
/** What the camera gives. */
const WIDTH = 1280;
/**
 * What the library gets. A picture full of small patterns took it 1.1 s with 1280 x 1280 pixels and 0.24 s
 * with 800 x 800 on a fast computer (26.12.2026), and the page waits for it. A phone is slower.
 */
const MAX_SIDE = 800;

const WANTED: MediaStreamConstraints = {
  audio: false,
  // Wishes: a laptop has only the camera at the front.
  video: { facingMode: "environment", width: { ideal: WIDTH } },
};

function endOf(fault: unknown): CameraEnd {
  switch (fault instanceof Error ? fault.name : "") {
    case "NotAllowedError":
    case "SecurityError":
      return "REFUSED";
    case "NotFoundError":
      return "NO_CAMERA";
    default:
      return "FAILED";
  }
}

/** Gives one picture to "isFound" and clears it at once: the key can be on it. */
function readPicture(
  video: HTMLVideoElement,
  canvas: HTMLCanvasElement,
  isFound: (picture: ImageData) => boolean,
): boolean {
  const { videoWidth, videoHeight } = video;
  if (videoWidth === 0 || videoHeight === 0) return false;
  const scale = Math.min(1, MAX_SIDE / Math.max(videoWidth, videoHeight));
  const width = Math.round(videoWidth * scale);
  const height = Math.round(videoHeight * scale);
  // A new size clears the canvas too.
  canvas.width = width;
  canvas.height = height;
  const context = canvas.getContext("2d", { willReadFrequently: true });
  if (context === null) throw new Error("No canvas");
  context.drawImage(video, 0, 0, width, height);
  const picture = context.getImageData(0, 0, width, height);
  context.clearRect(0, 0, width, height);
  try {
    return isFound(picture);
  } finally {
    picture.data.fill(0);
  }
}

/**
 * Shows the camera in "video" and gives each picture to "isFound" until it says yes. The camera is off
 * when the promise ends. Never throws.
 */
export async function watchCamera(
  video: HTMLVideoElement,
  isFound: (picture: ImageData) => boolean,
  signal: AbortSignal,
): Promise<CameraEnd> {
  // The browser has no camera functions on a page without TLS.
  const devices = navigator.mediaDevices as MediaDevices | undefined;
  if (devices === undefined) return "NO_CAMERA";
  const canvas = document.createElement("canvas");
  const end = Promise.withResolvers<CameraEnd>();
  let isOver = false;
  let limit: ReturnType<typeof setTimeout> | undefined;
  let pause: ReturnType<typeof setTimeout> | undefined;

  function readNext(): void {
    if (isOver) return;
    try {
      if (readPicture(video, canvas, isFound)) end.resolve("FOUND");
      else pause = setTimeout(readNext, PAUSE_MS);
    } catch {
      end.resolve("FAILED");
    }
  }

  let stream: MediaStream;
  try {
    stream = await devices.getUserMedia(WANTED);
  } catch (fault) {
    return endOf(fault);
  }
  // The camera is on. Nothing stands between this line and "try", so no fault can leave it on.
    for (const track of stream.getTracks()) {
      // Somebody pulled out the camera or took the permission back.
      track.addEventListener("ended", () => {
        end.resolve("FAILED");
      });
    }
  try {
    // The person stopped it while the browser asked for the permission.
    if (signal.aborted) return "STOPPED";
    signal.addEventListener("abort", () => {
      end.resolve("STOPPED");
    });
    limit = setTimeout(() => {
      end.resolve("TIME_OVER");
    }, CAMERA_TIME_MS);
    video.muted = true;
    video.srcObject = stream;
    video.play().then(readNext, () => {
      end.resolve("FAILED");
    });
    return await end.promise;
  } catch {
    return "FAILED";
  } finally {
    for (const track of stream.getTracks()) track.stop();
    isOver = true;
    clearTimeout(limit);
    clearTimeout(pause);
    video.srcObject = null;
    canvas.width = 0;
  }
}
