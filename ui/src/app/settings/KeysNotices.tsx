import type { ReactElement } from "react";
import type { MethodView } from "../../api/generated";
import { Button } from "../../design/primitives/Button";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { useText } from "../../i18n/useText";
import { unfinishedKind } from "./keyWords";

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

/** A later read failed. The list stays, and the page says that it is not sure. */
function OldListNotice({
  onReadAgain,
}: {
  onReadAgain: () => void;
}): ReactElement {
  const text = useText();
  return (
    <NoticeBar
      slim
      tone="danger"
      title={text("keys.not_read_again")}
      actions={
        <Button size="small" onPress={onReadAgain}>
          {text("action.try_again")}
        </Button>
      }
    >
      {text("keys.old_list")}
    </NoticeBar>
  );
}

export interface KeysProps {
  methods: readonly MethodView[];
  /** Undefined: the last read was good. */
  onReadAgain: (() => void) | undefined;
}

/** Above the heading of the page. */
export function KeysNotices({ methods, onReadAgain }: KeysProps): ReactElement {
  return (
    <>
      {onReadAgain !== undefined && <OldListNotice onReadAgain={onReadAgain} />}
      <UnfinishedNotice methods={methods} />
    </>
  );
}
