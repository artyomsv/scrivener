import { useQuery } from "@tanstack/react-query";
import { type ReactElement, useEffect, useState } from "react";
import { useText } from "../../i18n/useText";
import { usePageStateNumber } from "../../session/pageState";
import { usePreparedExport } from "../../session/preparedExport";
import { type Pane, SettingsFrame } from "../settings/SettingsFrame";
import { meQuery } from "../startQueries";
import { ExportContent } from "./ExportContent";

/** P26. Only for an open vault, and only with the flag "export". */
export function ExportPage(): ReactElement {
  const text = useText();
  const { data: me } = useQuery({ ...meQuery, enabled: false });
  const prepared = usePreparedExport(me?.loginMark);
  const pageState = usePageStateNumber();
  useEffect(() => {
    if (prepared !== null) document.title += ` ${prepared.view.id}`;
  }, [prepared]);
  const [shown, onShow] = useState<Pane>("main");
  return (
    <SettingsFrame
      pageId="P26"
      title={text("page.export.title")}
      shown={shown}
      onShow={onShow}
    >
      <ExportContent key={pageState} prepared={prepared} />
    </SettingsFrame>
  );
}
