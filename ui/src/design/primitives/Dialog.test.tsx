import { I18nProvider } from "@lingui/react";
import {
  act,
  fireEvent,
  render,
  screen,
  waitFor,
} from "@testing-library/react";
import { type ReactElement, type ReactNode, useState } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { i18n } from "../../i18n/i18n";
import { renderWithText } from "../../test/renderWithText";
import { AlertDialog } from "./AlertDialog";
import { Button } from "./Button";
import { Dialog } from "./Dialog";
import { SidePanel } from "./SidePanel";

interface LayerProps {
  title: string;
  isOpen: boolean;
  onClose: () => void;
  children: ReactNode;
  actions: ReactNode;
  step?: number;
  focusField?: boolean;
}

const LAYERS: [
  name: string,
  Layer: (props: LayerProps) => ReactElement,
  role: string,
][] = [
  ["Dialog", Dialog, "dialog"],
  ["AlertDialog", AlertDialog, "alertdialog"],
  ["SidePanel", SidePanel, "complementary"],
];

/** A page with a button that opens the layer. The layer has only one button, the dangerous one. */
function Page({
  Layer,
  onClose,
  focusField = false,
}: {
  Layer: (props: LayerProps) => ReactElement;
  onClose?: () => void;
  focusField?: boolean;
}): ReactElement {
  const [isOpen, setOpen] = useState(false);
  const [step, setStep] = useState(1);
  return (
    <main>
      <Button
        onPress={() => {
          setOpen(true);
        }}
      >
        TEST open
      </Button>
      <Layer
        title="TEST title"
        isOpen={isOpen}
        onClose={() => {
          onClose?.();
          setOpen(false);
        }}
        step={step}
        focusField={focusField}
        actions={
          <Button
            kind="danger"
            onPress={() => {
              setStep(step + 1);
            }}
          >
            TEST delete
          </Button>
        }
      >
        <p>{`TEST step ${String(step)}`}</p>
        <input type="hidden" />
        <input aria-label="TEST field" />
      </Layer>
    </main>
  );
}

function press(key: string, options: { shiftKey?: boolean } = {}): void {
  const target = document.activeElement ?? document.body;
  fireEvent.keyDown(target, { key, ...options });
  fireEvent.keyUp(target, { key, ...options });
}

function openLayer(): HTMLElement {
  const opener = screen.getByRole("button", { name: "TEST open" });
  opener.focus();
  press("Enter");
  return opener;
}

function heading(): HTMLElement {
  return screen.getByRole("heading", { name: "TEST title" });
}

describe.each(LAYERS)("%s", (_, Layer, role) => {
  it("takes the focus in and gives it back after Escape", async () => {
    const onClose = vi.fn();
    await renderWithText(<Page Layer={Layer} onClose={onClose} />, "en");
    const opener = openLayer();
    expect(screen.getByRole(role, { name: "TEST title" })).toBeDefined();
    expect(document.activeElement).toBe(heading());
    press("Escape");
    expect(onClose).toHaveBeenCalledTimes(1);
    expect(screen.queryByRole(role)).toBeNull();
    await waitFor(() => {
      expect(document.activeElement).toBe(opener);
    });
  });

  it("keeps the focus inside, and the page behind is inert", async () => {
    await renderWithText(<Page Layer={Layer} />, "en");
    const opener = openLayer();
    const layer = screen.getByRole(role);
    const seen = new Set<Element | null>();
    for (const shiftKey of [false, true]) {
      for (let count = 0; count < 4; count++) {
        press("Tab", { shiftKey });
        expect(layer.contains(document.activeElement)).toBe(true);
        seen.add(document.activeElement);
      }
    }
    expect(seen).toContain(screen.getByRole("button", { name: "TEST delete" }));
    expect(seen).toContain(screen.getByLabelText("TEST field"));
    const blocked = "[inert], [aria-hidden=true]";
    expect(opener.closest(blocked)).not.toBeNull();
    expect(layer.closest(blocked)).toBeNull();
    press("Escape");
    expect(opener.closest(blocked)).toBeNull();
  });

  it("does nothing after a click outside", async () => {
    const onClose = vi.fn();
    await renderWithText(<Page Layer={Layer} onClose={onClose} />, "en");
    openLayer();
    const layer = screen.getByRole(role);
    for (const place of [document.body, layer.parentElement?.parentElement]) {
      if (place == null) throw new Error("The layer has no overlay");
      fireEvent.pointerDown(place, { button: 0 });
      fireEvent.mouseDown(place, { button: 0 });
      fireEvent.pointerUp(place, { button: 0 });
      fireEvent.mouseUp(place, { button: 0 });
      fireEvent.click(place);
    }
    expect(onClose).not.toHaveBeenCalled();
    expect(screen.getByRole(role)).toBe(layer);
  });

  it("gives the first focus again in each step, not to the button", async () => {
    await renderWithText(<Page Layer={Layer} />, "en");
    openLayer();
    const first = screen.getByRole("button", { name: "TEST delete" });
    first.focus();
    press("Enter");
    expect(screen.getByText("TEST step 2")).toBeDefined();
    expect(document.activeElement).toBe(heading());
    expect(first.isConnected).toBe(false);
  });

  it("can give the first focus to its first field", async () => {
    await renderWithText(<Page Layer={Layer} focusField />, "en");
    openLayer();
    expect(document.activeElement).toBe(screen.getByLabelText("TEST field"));
  });
});

it("an alert dialog has its whole message as description", async () => {
  await renderWithText(<Page Layer={AlertDialog} />, "en");
  openLayer();
  const id = screen.getByRole("alertdialog").getAttribute("aria-describedby");
  expect(document.getElementById(id ?? "")?.textContent).toBe("TEST step 1");
});

it("a side panel closes with its button", async () => {
  await renderWithText(<Page Layer={SidePanel} />, "de");
  openLayer();
  fireEvent.click(screen.getByRole("button", { name: "Schliessen" }));
  expect(screen.queryByRole("complementary")).toBeNull();
});

it("a dialog over a side panel gets the focus and gives it back", async () => {
  function Both(): ReactElement {
    const [isOpen, setOpen] = useState(false);
    return (
      <>
        <SidePanel title="TEST panel" isOpen onClose={() => undefined}>
          <Button
            onPress={() => {
              setOpen(true);
            }}
          >
            TEST open
          </Button>
        </SidePanel>
        <Dialog
          title="TEST title"
          isOpen={isOpen}
          onClose={() => {
            setOpen(false);
          }}
          actions={null}
        >
          TEST
        </Dialog>
      </>
    );
  }
  await renderWithText(<Both />, "en");
  const opener = openLayer();
  expect(document.activeElement).toBe(heading());
  press("Escape");
  expect(screen.queryByRole("dialog")).toBeNull();
  await waitFor(() => {
    expect(document.activeElement).toBe(opener);
  });
});

it("content that scrolls can get the focus", async () => {
  const height = vi.spyOn(Element.prototype, "scrollHeight", "get");
  await renderWithText(<Page Layer={Dialog} />, "en");
  openLayer();
  expect(screen.queryByRole("group")).toBeNull();
  press("Escape");
  height.mockReturnValue(1);
  openLayer();
  const area = screen.getByRole("group", { name: "TEST title" });
  expect(area.tabIndex).toBe(0);
});

it("without a name, or as a second dialog above, it does not compile", () => {
  const common = { isOpen: true, onClose: vi.fn(), children: "", actions: "" };
  const planted: ReactElement[] = [
    // @ts-expect-error A dialog needs its name.
    <Dialog key="a" {...common} />,
    // @ts-expect-error An alert dialog needs its name.
    <AlertDialog key="b" {...common} />,
    // @ts-expect-error A side panel needs its name.
    <SidePanel key="c" {...common} />,
    <Dialog
      key="d"
      title="TEST"
      isOpen
      onClose={vi.fn()}
      actions=""
      // @ts-expect-error Only an alert dialog opens above another dialog.
      aboveDialogs
    >
      TEST
    </Dialog>,
  ];
  expect(planted).toHaveLength(4);
});

/** The test opens and closes A, B and the warning W from outside, as a timer does. */
function TwoDialogs({ open }: { open: string }): ReactElement {
  return (
    <I18nProvider i18n={i18n}>
      <Button>TEST open</Button>
      {["A", "B"].map((name) => (
        <Dialog
          key={name}
          title={`TEST ${name}`}
          isOpen={open.includes(name)}
          onClose={() => undefined}
          actions={<Button>TEST button</Button>}
        >
          TEST
        </Dialog>
      ))}
      <AlertDialog
        title="TEST W"
        isOpen={open.includes("W")}
        onClose={() => undefined}
        actions={<Button>TEST stay</Button>}
        aboveDialogs
      >
        TEST
      </AlertDialog>
    </I18nProvider>
  );
}

describe("two dialogs", () => {
  function showTwo() {
    const { rerender } = render(<TwoDialogs open="" />);
    const opener = screen.getByRole("button", { name: "TEST open" });
    opener.focus();
    return {
      opener,
      show: (open: string) => {
        rerender(<TwoDialogs open={open} />);
      },
    };
  }

  function openNames(): (string | null)[] {
    // One below another is hidden, and "getByRole" would not find it.
    return [
      ...document.querySelectorAll("[role=dialog], [role=alertdialog]"),
    ].map((each) => each.querySelector("h2")?.textContent ?? null);
  }

  it("are never open at the same time: the second one waits", async () => {
    const { opener, show } = showTwo();
    show("A");
    show("AB");
    expect(openNames()).toEqual(["TEST A"]);
    show("B");
    expect(openNames()).toEqual(["TEST B"]);
    expect(document.activeElement?.textContent).toBe("TEST B");
    show("");
    expect(openNames()).toEqual([]);
    await waitFor(() => {
      expect(document.activeElement).toBe(opener);
    });
  });

  it("give the focus back when one takes the place of the other", async () => {
    const { opener, show } = showTwo();
    show("A");
    screen.getByRole("button", { name: "TEST button" }).focus();
    show("B");
    expect(openNames()).toEqual(["TEST B"]);
    show("");
    await waitFor(() => {
      expect(document.activeElement).toBe(opener);
    });
  });

  it("only a warning opens above, and gives the focus back to the one below", async () => {
    const { opener, show } = showTwo();
    show("A");
    const below = screen.getByRole("button", { name: "TEST button" });
    below.focus();
    show("AW");
    expect(openNames()).toEqual(["TEST A", "TEST W"]);
    expect(document.activeElement?.textContent).toBe("TEST W");
    expect(below.closest("[inert], [aria-hidden=true]")).not.toBeNull();
    show("ABW");
    expect(openNames()).toEqual(["TEST A", "TEST W"]);
    show("AB");
    expect(openNames()).toEqual(["TEST A"]);
    await waitFor(() => {
      expect(document.activeElement).toBe(below);
    });
    expect(below.closest("[inert], [aria-hidden=true]")).toBeNull();
    show("B");
    expect(openNames()).toEqual(["TEST B"]);
    show("");
    await waitFor(() => {
      expect(document.activeElement).toBe(opener);
    });
  });

  it("wait for the warning, also when the one below it closes", async () => {
    const { opener, show } = showTwo();
    show("A");
    show("AW");
    show("ABW");
    show("BW");
    expect(openNames()).toEqual(["TEST W"]);
    // The closed dialog must not take the focus out of the warning.
    await new Promise((done) => {
      setTimeout(done, 50);
    });
    expect(document.activeElement?.textContent).toBe("TEST W");
    show("B");
    expect(openNames()).toEqual(["TEST B"]);
    show("");
    await waitFor(() => {
      expect(document.activeElement).toBe(opener);
    });
  });

  describe("while the warning fades", () => {
    let endFade: () => void;

    beforeEach(() => {
      // jsdom has no animations, so there a dialog is gone at once.
      const { promise, resolve } = Promise.withResolvers<undefined>();
      endFade = () => {
        resolve(undefined);
      };
      vi.stubGlobal("CSSTransition", class {});
      Object.defineProperty(HTMLElement.prototype, "getAnimations", {
        configurable: true,
        value: () => [{ playState: "running", finished: promise }],
      });
    });

    afterEach(() => {
      Reflect.deleteProperty(HTMLElement.prototype, "getAnimations");
    });

    /** The warning W opens above A and closes again, but it is still there. */
    function closeEarly() {
      const { show } = showTwo();
      show("A");
      const below = screen.getByRole("button", { name: "TEST button" });
      below.focus();
      show("AW");
      expect(document.activeElement?.textContent).toBe("TEST W");
      show("A");
      expect(openNames()).toEqual(["TEST A", "TEST W"]);
      return { show, below };
    }

    async function expectBack(below: HTMLElement): Promise<void> {
      // The longest fade is 200 ms.
      await new Promise((done) => {
        setTimeout(done, 200);
      });
      await act(async () => {
        endFade();
        await Promise.resolve();
      });
      await waitFor(() => {
        expect(openNames()).toEqual(["TEST A"]);
        expect(document.activeElement).toBe(below);
      });
    }

    it("the focus goes back at the end of the fade", async () => {
      const { below } = closeEarly();
      await expectBack(below);
    });

    it("one that opens again gets the focus again", async () => {
      const { show, below } = closeEarly();
      // Nothing holds the focus in the warning any more.
      below.focus();
      expect(document.activeElement).toBe(below);
      show("AW");
      expect(document.activeElement?.textContent).toBe("TEST W");
      show("A");
      await expectBack(below);
    });

    it("one that opens again with the focus in itself still knows the one below", async () => {
      const { show, below } = closeEarly();
      show("AW");
      show("A");
      await expectBack(below);
    });
  });

  it("do not wait for a dialog that never opened", () => {
    const { show } = showTwo();
    show("A");
    show("AB");
    show("A");
    show("");
    show("B");
    expect(openNames()).toEqual(["TEST B"]);
  });
});
