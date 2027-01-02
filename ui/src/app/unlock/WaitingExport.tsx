import { useQuery } from "@tanstack/react-query";
import { type ReactElement, useEffect, useState } from "react";
import { serverNow } from "../../api/serverClock";
import { useText } from "../../i18n/useText";
import { usePreparedExport } from "../../session/preparedExport";
import { meQuery } from "../startQueries";
import styles from "./UnlockPage.module.css";

const LOOK_MILLISECONDS = 30_000;

function GoodUntil({ endsAt }: { endsAt: string }): ReactElement | null {
  const text = useText();
  const [now, setNow] = useState(serverNow);
  useEffect(() => {
    const timer = setInterval(() => {
      setNow(serverNow());
    }, LOOK_MILLISECONDS);
    return () => {
      clearInterval(timer);
    };
  }, []);
  // Nobody has to unlock for a part that cannot come any more.
  if (now < 0 && now >= Date.parse(endsAt)) return null;
  return <p className={styles["reason"]}>{text("unlock.export_waits")}</p>;
}

/**
 * Only that there is a list: no number and no size (part 08, page P26). It can be over before its time, for
 * example after a restart of the service. Nobody can ask for it while the vault is locked.
 */
export function WaitingExport(): ReactElement | null {
  const { data: me } = useQuery({ ...meQuery, enabled: false });
  const prepared = usePreparedExport(me?.loginMark);
  if (prepared === null) return null;
  return <GoodUntil endsAt={prepared.view.endsAt} />;
}
