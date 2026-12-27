import { type ReactElement, useState } from "react";
import { useText } from "../../i18n/useText";
import type { Page } from "../pages";
import { KeysPage } from "./KeysPage";
import { type Pane, SettingsFrame } from "./SettingsFrame";

/** On a phone, "/settings" is the list of the topics. */
const LIST = "P22";

function UnbuiltTopic({ page }: { page: Page }): ReactElement {
  const text = useText();
  const [shown, setShown] = useState<Pane>(
    page.pageId === LIST ? "list" : "main",
  );
  return (
    <SettingsFrame
      pageId={page.pageId}
      title={text(page.titleKey)}
      shown={shown}
      onShow={setShown}
    >
      <p>{text("page.not_ready")}</p>
    </SettingsFrame>
  );
}

/** The pages P22 to P27. */
export function SettingsPage({ page }: { page: Page }): ReactElement {
  return page.pageId === "P23" ? <KeysPage /> : <UnbuiltTopic page={page} />;
}
