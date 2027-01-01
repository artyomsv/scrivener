import { useQuery } from "@tanstack/react-query";
import type { ReactElement } from "react";
import { Button } from "../../design/primitives/Button";
import { Disclosure } from "../../design/primitives/Disclosure";
import { Icon } from "../../design/primitives/Icon";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { useText } from "../../i18n/useText";
import { type Seen, seenUpload } from "./deletion";
import styles from "./DocumentList.module.css";
import { uploadsQuery } from "./documentQueries";
import {
  canDeleteWork,
  fileIcon,
  fileWords,
  workKind,
  workWords,
} from "./documentTexts";

export interface WorkLineProps {
  /** Opens D-DELETE for an upload. */
  onDelete: (target: Seen) => void;
}

/**
 * One line above the list: the files that the app still works on. It opens their names and states. A
 * file that waits, that failed, that has a virus or that does not open can be deleted here. "Read again"
 * has no path yet.
 */
export function WorkLine({ onDelete }: WorkLineProps): ReactElement | null {
  const text = useText();
  const { data, isError } = useQuery(uploadsQuery);
  if (data === undefined) {
    // Without a word, a person would think that nothing is in work.
    return isError ? (
      <NoticeBar tone="warning" slim title={text("documents.no_work")} />
    ) : null;
  }
  const work = data.filter((each) => workKind(each) !== null);
  if (work.length === 0) return null;
  const title = `${text("documents.in_work", { count: work.length })} ${workWords(text, work)}`;
  return (
    <div className={styles["work"]}>
      <Disclosure title={title}>
        <ul
          aria-label={text("documents.work_list")}
          className={styles["files"]}
        >
          {work.map((each) => (
            <li key={each.id}>
              <Icon name={fileIcon(each)} size="small" />
              <span className={styles["file"]}>
                {each.name !== undefined && <strong>{each.name}</strong>}{" "}
                {fileWords(text, each)}
              </span>
              {canDeleteWork(each) && (
                <Button
                  kind="quiet"
                  size="small"
                  label={
                    each.name === undefined
                      ? undefined
                      : text("documents.delete_named", { name: each.name })
                  }
                  onPress={() => {
                    onDelete(seenUpload(each));
                  }}
                >
                  {text("action.delete")}
                </Button>
              )}
            </li>
          ))}
        </ul>
      </Disclosure>
    </div>
  );
}
