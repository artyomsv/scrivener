import { useQuery } from "@tanstack/react-query";
import type { ReactElement } from "react";
import { Disclosure } from "../../design/primitives/Disclosure";
import { Icon } from "../../design/primitives/Icon";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { useText } from "../../i18n/useText";
import styles from "./DocumentList.module.css";
import { uploadsQuery } from "./documentQueries";
import { fileIcon, fileWords, workKind, workWords } from "./documentTexts";

/**
 * One line above the list: the files that the app still works on. It opens their names and states. It has
 * no buttons yet: "Read again" has no path, and "Delete" comes with its dialog (artyomsv/scrivener#279).
 */
export function WorkLine(): ReactElement | null {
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
              <span>
                {each.name !== undefined && <strong>{each.name}</strong>}{" "}
                {fileWords(text, each)}
              </span>
            </li>
          ))}
        </ul>
      </Disclosure>
    </div>
  );
}
