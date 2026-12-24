import type { ReactElement, ReactNode } from "react";
import {
  Tabs as AriaTabs,
  Tab,
  TabList,
  TabPanel,
} from "react-aria-components";
import styles from "./Tabs.module.css";

export interface TabEntry {
  id: string;
  label: string;
  count?: number;
  content: ReactNode;
}

export interface TabsProps {
  /** The name of the row of tabs. */
  label: string;
  tabs: readonly TabEntry[];
}

/** Changes a part of the page. For parts with an own address there is LinkTabs. */
export function Tabs({ label, tabs }: TabsProps): ReactElement {
  return (
    <AriaTabs>
      <TabList aria-label={label} className={styles["tabs"] ?? ""}>
        {tabs.map(({ id, label: name, count }) => (
          <Tab key={id} id={id} className={styles["tab"] ?? ""}>
            {name}
            {count !== undefined && (
              <>
                {" "}
                <span>{count}</span>
              </>
            )}
          </Tab>
        ))}
      </TabList>
      {tabs.map(({ id, content }) => (
        <TabPanel key={id} id={id}>
          {content}
        </TabPanel>
      ))}
    </AriaTabs>
  );
}
