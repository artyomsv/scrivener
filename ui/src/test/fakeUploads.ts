import { vi } from "vitest";

// The network for the tests of uploads. The browser part of XMLHttpRequest is not in jsdom without a
// server, so a test plays the server and says when bytes move.

export class FakeCall extends EventTarget {
  readonly upload = new EventTarget();
  readonly headers = new Headers();
  method = "";
  address = "";
  body: unknown;
  status = 0;
  responseText = "";
  responseURL = "";
  isOver = false;
  private answerHeaders = "";

  open(method: string, address: string): void {
    this.method = method;
    this.address = address;
  }

  setRequestHeader(name: string, value: string): void {
    this.headers.set(name, value);
  }

  send(body: unknown): void {
    this.body = body;
    calls.push(this);
  }

  getAllResponseHeaders(): string {
    return this.answerHeaders;
  }

  abort(): void {
    this.end();
  }

  /** The browser has given so many bytes to the line. */
  move(loaded: number): void {
    this.upload.dispatchEvent(new ProgressEvent("progress", { loaded }));
  }

  /** The line broke. */
  lose(): void {
    this.end();
  }

  answer(
    status: number,
    body: object,
    headers: Readonly<Record<string, string>> = {},
    from = this.address,
  ): void {
    const isGood = status < 400;
    const all = {
      "Content-Type": isGood ? "application/json" : "application/problem+json",
      ...headers,
    };
    this.status = status;
    this.responseText = JSON.stringify(body);
    this.responseURL = new URL(from, window.location.href).href;
    this.answerHeaders = Object.entries(all)
      .map(([name, value]) => `${name.toLowerCase()}: ${value}\r\n`)
      .join("");
    this.end();
  }

  private end(): void {
    if (this.isOver) return;
    this.isOver = true;
    this.dispatchEvent(new ProgressEvent("loadend"));
  }
}

let calls: FakeCall[] = [];

/** Each PUT of a content since the start of this test. */
export function contentCalls(): readonly FakeCall[] {
  return calls;
}

export function runningCalls(): readonly FakeCall[] {
  return calls.filter(({ isOver }) => !isOver);
}

export function fakeUploads(): void {
  calls = [];
  vi.stubGlobal("XMLHttpRequest", FakeCall);
}
