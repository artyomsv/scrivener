import { useQuery } from "@tanstack/react-query";
import { type ReactElement, useRef, useState } from "react";
import { useNavigate } from "react-router";
import type { MethodView } from "../../api/generated";
import { faultOf } from "../../design/forms/refusal";
import { Button } from "../../design/primitives/Button";
import { ErrorPanel } from "../../design/primitives/ErrorPanel";
import { Icon } from "../../design/primitives/Icon";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { Skeleton } from "../../design/primitives/Skeleton";
import { useText } from "../../i18n/useText";
import { keepPathBefore } from "../jump";
import { UNLOCK_PATH } from "../shell/navigation";
import { meQuery } from "../startQueries";
import { useHold } from "../useHold";
import { KeyDetails } from "./KeyDetails";
import type { NameForm } from "./KeyNameForm";
import { KeyRows } from "./KeyRows";
import styles from "./KeysPage.module.css";
import { keysQuery } from "./keysQuery";
import { unfinishedKind } from "./keyWords";
import { type Pane, SettingsFrame } from "./SettingsFrame";

const PAGE = "P23";
const PATH = "/settings/keys";

const UNFINISHED = {
  VAULT_CODE: ["keys.code_unfinished", "keys.old_code_opens"],
  RECOVERY_KEY: ["keys.key_unfinished", "keys.old_key_opens"],
} as const;

function UnfinishedNotice({
  methods,
}: {
  methods: readonly MethodView[];
}): ReactElement | null {
  const text = useText();
  const kind = unfinishedKind(methods);
  if (kind === undefined) return null;
  const [title, help] = UNFINISHED[kind];
  return (
    <NoticeBar slim tone="warning" title={text(title)}>
      {text(help)}
    </NoticeBar>
  );
}

function Unlock(): ReactElement {
  const text = useText();
  const navigate = useNavigate();
  return (
    <div className={styles["locked"]}>
      <Icon name="lock" />
      <p>{text("keys.locked")}</p>
      <Button
        kind="primary"
        icon="key"
        onPress={() => {
          keepPathBefore(UNLOCK_PATH, PATH);
          void navigate(UNLOCK_PATH);
        }}
      >
        {text("action.unlock")}
      </Button>
    </div>
  );
}

function usePane(): { shown: Pane; onShow: (pane: Pane) => void } {
  const [shown, onShow] = useState<Pane>("main");
  return { shown, onShow };
}

function LockedKeys({
  methods,
}: {
  methods: readonly MethodView[];
}): ReactElement {
  const text = useText();
  const pane = usePane();
  return (
    <SettingsFrame
      pageId={PAGE}
      title={text("page.keys.title")}
      {...pane}
      notice={<UnfinishedNotice methods={methods} />}
      isFlush
    >
      <p className={styles["law"]}>{text("warning.all_keys_lost")}</p>
      <Unlock />
      <h3 className={styles["count"]}>{text("keys.yours")}</h3>
      <KeyRows methods={methods} />
    </SettingsFrame>
  );
}

function OpenKeys({
  methods,
}: {
  methods: readonly MethodView[];
}): ReactElement {
  const text = useText();
  const { shown, onShow } = usePane();
  const [wanted, setWanted] = useState<string | null>(null);
  const [isNaming, setNaming] = useState(false);
  const form = useRef<NameForm>(null);
  const chosen = methods.find(({ id }) => id === wanted) ?? methods[0];
  const tested = methods.filter(({ state }) => state === "ACTIVE").length;

  /** Asks first when the form has a text that is not saved. */
  function leave(go: () => void): void {
    if (form.current === null) go();
    else form.current.leave(go);
  }

  function show(id: string, naming: boolean): void {
    // The form of this key is open already.
    if (naming && isNaming && id === chosen?.id) {
      onShow("side");
      return;
    }
    leave(() => {
      setWanted(id);
      setNaming(naming);
      onShow("side");
    });
  }

  return (
    <SettingsFrame
      pageId={PAGE}
      title={text("page.keys.title")}
      shown={shown}
      onShow={onShow}
      notice={<UnfinishedNotice methods={methods} />}
      side={
        chosen === undefined
          ? undefined
          : {
              title: text("keys.one"),
              backLabel: text("keys.all"),
              children: (
                <KeyDetails
                  key={chosen.id}
                  form={form}
                  method={chosen}
                  isNaming={isNaming}
                  onNaming={setNaming}
                />
              ),
            }
      }
      isFlush
    >
      <p className={styles["law"]}>{text("warning.all_keys_lost")}</p>
      <h3 className={styles["count"]}>
        {text("keys.open_now", { count: tested })}
      </h3>
      <KeyRows
        methods={methods}
        choice={{
          chosen: chosen?.id,
          onChoose: (id) => {
            show(id, false);
          },
          onName: (id) => {
            show(id, true);
          },
        }}
      />
    </SettingsFrame>
  );
}

/** Before the first answer, or in its place. */
function NoKeys({
  error,
  isOpen,
  onTryAgain,
}: {
  error: Error | null;
  isOpen: boolean;
  onTryAgain: () => void;
}): ReactElement {
  const text = useText();
  const pane = usePane();
  const isLoading = error === null;
  return (
    <SettingsFrame
      pageId={PAGE}
      title={text("page.keys.title")}
      {...pane}
      side={
        isLoading && isOpen
          ? {
              title: text("keys.one"),
              backLabel: text("keys.all"),
              children: (
                <div className={styles["key"]}>
                  <Skeleton rows={5} size="large" />
                </div>
              ),
            }
          : undefined
      }
    >
      {isLoading ? (
        <Skeleton rows={9} />
      ) : (
        <ErrorPanel
          title={text("keys.not_shown")}
          error={faultOf(error)}
          onTryAgain={onTryAgain}
        />
      )}
    </SettingsFrame>
  );
}

/**
 * P23. The page stays at a lock: the list of the open vault, its names and a typed name go away at once,
 * and the kinds and states come again.
 */
export function KeysPage(): ReactElement {
  const { data: me } = useQuery({ ...meQuery, enabled: false });
  const hold = useHold();
  const isOpen = me !== undefined && hold(me).appState === "OPEN";
  const { data, error, refetch } = useQuery(keysQuery(isOpen));
  if (data === undefined) {
    return (
      <NoKeys
        error={error}
        isOpen={isOpen}
        onTryAgain={() => {
          void refetch();
        }}
      />
    );
  }
  return isOpen && data.isOpen ? (
    <OpenKeys methods={data.methods} />
  ) : (
    <LockedKeys methods={data.methods} />
  );
}
