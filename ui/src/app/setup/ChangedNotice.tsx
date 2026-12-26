import { type ReactElement, useEffect } from "react";
import { useAnnouncer } from "../../design/primitives/LiveRegions";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { useText } from "../../i18n/useText";

/** Says why the page has another state, or an empty field, than a moment ago. */
export function ChangedNotice(): ReactElement {
  const text = useText();
  const { announce } = useAnnouncer();
  const title = text("setup.changed");
  const help = text("setup.changed_text");
  const spoken = `${title} ${help}`;
  useEffect(() => {
    announce(spoken);
  }, [announce, spoken]);
  return (
    <NoticeBar tone="info" title={title}>
      {help}
    </NoticeBar>
  );
}
