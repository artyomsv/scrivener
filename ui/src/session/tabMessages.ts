// The channel between the tabs of this browser (part 08, section 4). A message has no content.

const CHANNEL = "docvault";

const MESSAGES = ["locked", "opened", "logged-out", "preferences"] as const;

export type TabMessage = (typeof MESSAGES)[number];

type Listener = (message: TabMessage) => void;

const listeners = new Set<Listener>();

/** One for the whole page: a second one would get the messages of this tab too. */
let channel: BroadcastChannel | undefined;

function hear({ data }: MessageEvent<unknown>): void {
  if (typeof data !== "object" || data === null || !("type" in data)) return;
  const message = MESSAGES.find((each) => each === data.type);
  if (message === undefined) return;
  for (const listener of listeners) listener(message);
}

function ourChannel(): BroadcastChannel | undefined {
  // Screen X6 tells the user of such a browser.
  if (typeof BroadcastChannel === "undefined") return undefined;
  if (channel === undefined) {
    channel = new BroadcastChannel(CHANNEL);
    channel.onmessage = hear;
  }
  return channel;
}

/** Only the other tabs hear it. */
export function tellTabs(type: TabMessage): void {
  ourChannel()?.postMessage({ type });
}

/** Returns the end of the listening. */
export function onTabMessage(listener: Listener): () => void {
  ourChannel();
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}
