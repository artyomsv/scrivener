import { type ReactElement, Suspense, useState } from "react";
import { Button } from "../../design/primitives/Button";
import { PanelBoundary } from "../../design/primitives/PanelBoundary";
import { RootBoundary, RouteBoundary } from "../errors/boundaries";
import { lazyPage } from "../errors/missingFile";
import { ScreenFrame } from "../errors/ScreenFrame";
import { OldBrowserScreen, StartErrorScreen } from "../errors/startScreens";
import { setSupportFacts } from "../errors/supportFacts";

// An error screen takes the whole page, so each one has an own address: "/#x1". The
// names are the ones of design/reference/pages.

const NO_WORK = (): void => undefined;
const NO_ANSWER = (): Promise<void> => Promise.resolve();
const NO_SERVER = (): Promise<void> => Promise.reject(new Error("TEST"));

function startError(code: string, retryAfterSeconds?: number): ReactElement {
  return (
    <ScreenFrame>
      <StartErrorScreen
        error={{ status: 503, code, retryAfterSeconds }}
        onTryAgain={NO_ANSWER}
      />
    </ScreenFrame>
  );
}

/** The marker must not be in the page, in the storage or in the console. */
function BrokenPart(): ReactElement {
  throw new Error("CANARY-error-text");
}

const MissingPage = lazyPage<object>(() =>
  Promise.reject(new TypeError("CANARY-file-name")),
);

/** One part breaks after a click, and the other one goes on. */
function BreakingPanel(): ReactElement {
  const [isBroken, setBroken] = useState(false);
  const [presses, setPresses] = useState(0);
  return (
    <main>
      <h1>TEST page</h1>
      <PanelBoundary>
        {isBroken ? <BrokenPart /> : <p>TEST part works</p>}
      </PanelBoundary>
      <Button
        onPress={() => {
          setBroken(true);
        }}
      >
        Break the part
      </Button>
      <Button
        onPress={() => {
          setPresses((count) => count + 1);
        }}
      >
        Press the other part
      </Button>
      <p>{`TEST presses: ${String(presses)}`}</p>
    </main>
  );
}

function inRoot(part: ReactElement): ReactElement {
  return (
    <RootBoundary onLoadAgain={NO_WORK} onLock={NO_SERVER}>
      {part}
    </RootBoundary>
  );
}

const SCREENS: ReadonlyMap<string, () => ReactElement> = new Map([
  ["#x1", () => startError("network")],
  ["#x2", () => startError("service_unavailable", 30)],
  ["#x3", () => startError("login_service_unavailable")],
  [
    "#x4",
    () => {
      setSupportFacts({ pageId: "P06", version: "TEST-0.0.1" });
      return inRoot(<BrokenPart />);
    },
  ],
  [
    "#x5",
    () => (
      <ScreenFrame>
        <RouteBoundary onLoadAgain={NO_WORK} onHome={NO_WORK}>
          <Suspense>
            <MissingPage />
          </Suspense>
        </RouteBoundary>
      </ScreenFrame>
    ),
  ],
  [
    "#x5-shell",
    () =>
      inRoot(
        <Suspense>
          <MissingPage />
        </Suspense>,
      ),
  ],
  [
    "#x6",
    () => (
      <ScreenFrame>
        <OldBrowserScreen
          missing={["encryption", "tabMessages"]}
          onPrivacy={NO_WORK}
        />
      </ScreenFrame>
    ),
  ],
  [
    "#route",
    () => (
      <ScreenFrame>
        <RouteBoundary onLoadAgain={NO_WORK} onHome={NO_WORK}>
          <BrokenPart />
        </RouteBoundary>
      </ScreenFrame>
    ),
  ],
  ["#panel", () => <BreakingPanel />],
]);

/** Undefined: the address names no error screen. */
export function screenSample(hash: string): ReactElement | undefined {
  return SCREENS.get(hash)?.();
}
