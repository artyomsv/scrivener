// The channel between the tabs of this browser (part 08, section 4). A message has no content.

const CHANNEL = "docvault";

/** The other messages come with the lock of all tabs (E11-13). */
export type TabMessage = "opened";

export function tellTabs(type: TabMessage): void {
  const channel = new BroadcastChannel(CHANNEL);
  channel.postMessage({ type });
  channel.close();
}

function typeOf(data: unknown): unknown {
  return typeof data === "object" && data !== null && "type" in data
    ? data.type
    : undefined;
}

/** Returns the end of the listening. */
export function onTabMessage(
  type: TabMessage,
  listener: () => void,
): () => void {
  const channel = new BroadcastChannel(CHANNEL);
  channel.onmessage = ({ data }: MessageEvent<unknown>) => {
    if (typeOf(data) === type) listener();
  };
  return () => {
    channel.close();
  };
}
