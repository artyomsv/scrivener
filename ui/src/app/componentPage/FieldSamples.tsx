import { type ReactElement, useState } from "react";
import { Checkbox } from "../../design/primitives/Checkbox";
import { ComboBox } from "../../design/primitives/ComboBox";
import { MultiSelect } from "../../design/primitives/MultiSelect";
import { RadioGroup } from "../../design/primitives/RadioGroup";
import { SearchField } from "../../design/primitives/SearchField";
import { Select } from "../../design/primitives/Select";
import { Switch } from "../../design/primitives/Switch";
import { TextArea } from "../../design/primitives/TextArea";
import { TextField } from "../../design/primitives/TextField";
import styles from "./FieldSamples.module.css";
import { FieldStateSamples } from "./FieldStateSamples";
import { Sample } from "./Sample";
import { asOptions, PERSONS, SUGGESTIONS, YEARS } from "./sampleValues";

const YEAR_COUNTS = YEARS.map((year) => ({
  value: year,
  label: year,
  count: 13,
}));
const TYPE_COUNTS = [{ value: "a", label: "TEST Lohnausweis", count: 5 }];

function TextSamples(): ReactElement {
  const [issuer, setIssuer] = useState("TEST Bank");
  const [costs, setCosts] = useState("0.0x");
  const [year, setYear] = useState("1970");
  const [search, setSearch] = useState("");
  const [date, setDate] = useState("01.01.1970");
  const [other, setOther] = useState("");
  const [question, setQuestion] = useState("TEST question");
  return (
    <>
      <TextField
        label="Issuer"
        hint="The name on the paper."
        value={issuer}
        onChange={setIssuer}
      />
      <TextField
        label="Kinderbetreuungskosten"
        labelLang="de"
        error="Write the amount like 1'234.50"
        value={costs}
        onChange={setCosts}
      />
      <Select
        label="Year of the paper"
        hint="The year that the paper is for, not the date of the scan."
        options={asOptions(YEARS)}
        value={year}
        onChange={setYear}
      />
      <SearchField
        label="Search"
        placeholder="Word on a paper"
        value={search}
        onChange={setSearch}
      />
      <TextField
        label="Filing date"
        hint="Day, month, year, for example 01.01.1970"
        value={date}
        onChange={setDate}
      />
      <ComboBox
        label="Issuer, with suggestions"
        suggestions={SUGGESTIONS}
        value={other}
        onChange={setOther}
      />
      <TextArea
        label="Your question"
        maxLength={4000}
        value={question}
        onChange={setQuestion}
      />
    </>
  );
}

function ChoiceSamples(): ReactElement {
  const [person, setPerson] = useState("TEST Person 1");
  const [understood, setUnderstood] = useState(true);
  const [selected, setSelected] = useState(true);
  const [compact, setCompact] = useState(true);
  return (
    <>
      <RadioGroup
        label="Whose paper is it?"
        options={asOptions(PERSONS)}
        value={person}
        onChange={setPerson}
      />
      <div>
        <Checkbox
          label="I understand this"
          hint="A tick is a yes, so it is orange."
          checked={understood}
          onChange={setUnderstood}
        />
        <Checkbox
          kind="pick"
          label="Select this row"
          hint="A choice, not a yes: ink."
          checked={selected}
          onChange={setSelected}
        />
        <Switch label="Compact list" on={compact} onChange={setCompact} />
      </div>
    </>
  );
}

function FilterSamples(): ReactElement {
  const [years, setYears] = useState(["1970"]);
  const [types, setTypes] = useState<string[]>([]);
  return (
    <div className={styles["row"]}>
      <MultiSelect
        label="Year"
        options={YEAR_COUNTS}
        values={years}
        onChange={setYears}
      />
      <MultiSelect
        label="Type"
        options={TYPE_COUNTS}
        values={types}
        onChange={setTypes}
      />
    </div>
  );
}

/** The first part has the order and the words of the mock-up, design/mocks/kit/demo.html. */
export function FieldSamples(): ReactElement {
  return (
    <>
      <Sample title="Form fields">
        <div className={styles["grid"]}>
          <TextSamples />
          <ChoiceSamples />
        </div>
        <FilterSamples />
      </Sample>
      <Sample title="All states of a field">
        <FieldStateSamples />
      </Sample>
    </>
  );
}
