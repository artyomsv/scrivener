import { type ReactElement, useState } from "react";
import { classes } from "../../design/classes";
import { MoneyText } from "../../design/domain/MoneyText";
import { YearText } from "../../design/domain/YearText";
import { Button } from "../../design/primitives/Button";
import { EmptyState } from "../../design/primitives/EmptyState";
import { Icon } from "../../design/primitives/Icon";
import { IconButton } from "../../design/primitives/IconButton";
import { Link } from "../../design/primitives/Link";
import { Pager } from "../../design/primitives/Pager";
import { Table } from "../../design/primitives/Table";
import type { Column, Sort } from "../../design/primitives/tableTypes";
import { useText } from "../../i18n/useText";
import { Sample } from "./Sample";
import styles from "./TableSamples.module.css";

interface Paper {
  name: string;
  type: string;
  year: number | undefined;
  issuer: string;
  isChecked: boolean;
  amount: string | undefined;
}

const PAPERS: readonly Paper[] = Array.from({ length: 8 }, (_, index) => ({
  name: `TEST-Paper-${String(index + 1)}.pdf`,
  type: index % 2 === 0 ? "TEST Letter" : "TEST Statement of a year",
  year: index === 3 ? undefined : 1970 - (index % 3),
  issuer: index % 3 === 0 ? "TEST Bank" : "TEST Office",
  isChecked: index % 4 !== 1,
  amount: index === 2 ? undefined : "0.01",
}));
const LIMIT = 6;

const NAME: Column<Paper> = {
  id: "name",
  label: "Name",
  cell: ({ name }) => <Link href="#TEST-link">{name}</Link>,
  isSortable: true,
};
const STATE: Column<Paper> = {
  id: "state",
  label: "State",
  cell: ({ isChecked }) => <State isChecked={isChecked} />,
};
const COLUMNS: readonly [Column<Paper>, ...Column<Paper>[]] = [
  NAME,
  { id: "type", label: "Type", cell: ({ type }) => type },
  {
    id: "year",
    label: "Year",
    cell: ({ year }) => <YearText year={year} />,
    isSortable: true,
  },
  {
    id: "issuer",
    label: "Issuer",
    cell: ({ issuer }) => issuer,
    isOnlyInTable: true,
  },
  STATE,
  {
    id: "menu",
    label: "Menu",
    cell: ({ name }) => (
      <IconButton icon="more" label={`Actions for ${name}`} />
    ),
    kind: "menu",
  },
];
const AMOUNTS: readonly [Column<Paper>, ...Column<Paper>[]] = [
  NAME,
  STATE,
  {
    id: "amount",
    label: "Amount",
    cell: ({ amount }) => (
      <MoneyText
        money={amount === undefined ? undefined : { amount, currency: "CHF" }}
      />
    ),
    kind: "amount",
  },
];

function nameOf({ name }: Paper): string {
  return name;
}

/** Drawn as in the mock-up. The real mark comes with ValueState. */
function State({ isChecked }: { isChecked: boolean }): ReactElement {
  return (
    <span className={styles["state"]}>
      <span
        className={classes(
          styles["mark"],
          isChecked ? styles["checked"] : styles["unclear"],
        )}
        aria-hidden="true"
      >
        {isChecked ? <Icon name="tick" size="small" /> : "?"}
      </span>
      {isChecked ? "Checked" : "3 to check"}
    </span>
  );
}

function sorted({ columnId, direction }: Sort): Paper[] {
  const sign = direction === "ascending" ? 1 : -1;
  return PAPERS.toSorted((a, b) => {
    const byYear = columnId === "year" ? (a.year ?? 0) - (b.year ?? 0) : 0;
    return sign * (byYear || a.name.localeCompare(b.name));
  });
}

/** Sort, selection and pages work here, as with an API. */
function LiveTable(): ReactElement {
  const [sort, setSort] = useState<Sort>({
    columnId: "name",
    direction: "ascending",
  });
  const [offset, setOffset] = useState(0);
  const [keys, setKeys] = useState<ReadonlySet<string>>(
    new Set(["TEST-Paper-2.pdf"]),
  );
  return (
    <div>
      <Table
        caption="TEST papers"
        columns={COLUMNS}
        rows={sorted(sort).slice(offset, offset + LIMIT)}
        rowKey={nameOf}
        rowName={nameOf}
        empty={null}
        sorting={{
          sort,
          onChange: (next) => {
            setSort(next);
            setOffset(0);
          },
        }}
        selection={{ keys, onChange: setKeys }}
      />
      <Pager
        page={{ total: PAPERS.length, offset, limit: LIMIT }}
        count={`${String(PAPERS.length)} documents`}
        onChange={setOffset}
      />
    </div>
  );
}

/** The first part has the order of the mock-up, design/mocks/kit/demo.html. */
export function TableSamples(): ReactElement {
  const text = useText();
  const common = { rowKey: nameOf, rowName: nameOf };
  const empty = (
    <EmptyState
      level={3}
      title="TEST: There are no papers."
      action={<Button>{text("nav.documents")}</Button>}
    />
  );
  return (
    <>
      <Sample title="Tables">
        <LiveTable />
      </Sample>
      <Sample title="All states of a table">
        <h3>Old rows stay while the next page loads</h3>
        <div>
          <Table
            caption="TEST amounts"
            columns={AMOUNTS}
            rows={PAPERS.slice(0, 3)}
            empty={empty}
            isLoading
            cardsBelow={30}
            {...common}
          />
          <Pager
            page={{ total: 6, offset: 3, limit: 3 }}
            isLoading
            onChange={() => undefined}
          />
        </div>
        <h3>The first page loads</h3>
        <Table
          caption="TEST loading"
          columns={AMOUNTS}
          rows={[]}
          empty={empty}
          isLoading
          {...common}
        />
        <h3>Empty</h3>
        <Table
          caption="TEST empty"
          columns={AMOUNTS}
          rows={[]}
          empty={empty}
          {...common}
        />
      </Sample>
    </>
  );
}
