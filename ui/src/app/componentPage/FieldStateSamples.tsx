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
import { useText } from "../../i18n/useText";
import styles from "./FieldSamples.module.css";
import { asOptions, PERSONS, SUGGESTIONS, YEARS } from "./sampleValues";

const HINT = "TEST hint of a field";
const OPTIONS = PERSONS.map((label, index) => ({
  value: label,
  label,
  hint: HINT,
  disabled: index === 1,
}));

/** Each field with an error, and the states that only a field with text has. */
function ErrorStates(): ReactElement {
  const text = useText();
  const [note, setNote] = useState("");
  const [long, setLong] = useState("TEST text");
  const [year, setYear] = useState<string | null>(null);
  const [issuer, setIssuer] = useState("");
  const [years, setYears] = useState<string[]>([]);
  const [person, setPerson] = useState<string | null>(null);
  const [agreed, setAgreed] = useState(false);
  const error = text("field_error.required");
  return (
    <>
      <TextField
        label="Text, needed"
        placeholder="TEST example"
        hint={HINT}
        error={error}
        required
        value={note}
        onChange={setNote}
      />
      <TextArea
        label="Text, too long"
        hint={HINT}
        error={text("field_error.too_long")}
        maxLength={5}
        value={long}
        onChange={setLong}
      />
      <Select
        label="List, needed"
        error={error}
        options={asOptions(YEARS)}
        value={year}
        onChange={setYear}
      />
      <ComboBox
        label="Suggestions, needed"
        error={error}
        suggestions={SUGGESTIONS}
        value={issuer}
        onChange={setIssuer}
      />
      <RadioGroup
        label="Choice, needed"
        error={error}
        options={OPTIONS}
        row
        value={person}
        onChange={setPerson}
      />
      <Checkbox
        label="Tick, needed"
        hint={HINT}
        error={error}
        checked={agreed}
        onChange={setAgreed}
      />
      <MultiSelect
        label="Filter, needed"
        error={error}
        options={asOptions(YEARS)}
        values={years}
        onChange={setYears}
      />
    </>
  );
}

function ignore(): void {
  // These samples never change.
}

function OffStates(): ReactElement {
  return (
    <>
      <TextField
        label="Text, only to read"
        readOnly
        value="TEST text"
        onChange={ignore}
      />
      <TextField label="Text, off" disabled value="TEST" onChange={ignore} />
      <TextArea label="Long text, off" disabled value="" onChange={ignore} />
      <SearchField label="Search, off" disabled value="" onChange={ignore} />
      <Select
        label="List, off"
        disabled
        options={asOptions(YEARS)}
        value="1970"
        onChange={ignore}
      />
      <ComboBox
        label="Suggestions, off"
        disabled
        suggestions={SUGGESTIONS}
        value=""
        onChange={ignore}
      />
      <RadioGroup
        label="Choice, off"
        disabled
        options={asOptions(PERSONS)}
        value="TEST Person 1"
        onChange={ignore}
      />
      <div>
        <Checkbox label="Tick, off" disabled checked onChange={ignore} />
        <Checkbox
          label="No tick, off"
          disabled
          checked={false}
          onChange={ignore}
        />
        <Checkbox
          kind="pick"
          label="Some of them"
          indeterminate
          checked={false}
          onChange={ignore}
        />
        <Switch label="Switch, off" disabled on={false} onChange={ignore} />
        <Switch label="Switch, on and off" disabled on onChange={ignore} />
      </div>
      <MultiSelect
        label="Filter, off"
        disabled
        options={asOptions(YEARS)}
        values={[]}
        onChange={ignore}
      />
    </>
  );
}

/** While a form is saved, only its fieldset is disabled (part 08, section 16). */
function SavingStates(): ReactElement {
  const [ticked, setTicked] = useState(true);
  const [person, setPerson] = useState("TEST Person 1");
  const [on, setOn] = useState(true);
  return (
    <fieldset className={styles["saving"]} disabled>
      <legend>Form that is saved</legend>
      <div className={styles["grid"]}>
        <TextField label="Text, saved" value="TEST" onChange={ignore} />
        <Select
          label="List, saved"
          options={asOptions(YEARS)}
          value="1970"
          onChange={ignore}
        />
        <RadioGroup
          label="Choice, saved"
          options={asOptions(PERSONS)}
          value={person}
          onChange={setPerson}
        />
        <div>
          <Checkbox label="Tick, saved" checked={ticked} onChange={setTicked} />
          <Switch label="Switch, saved" on={on} onChange={setOn} />
        </div>
      </div>
    </fieldset>
  );
}

export function FieldStateSamples(): ReactElement {
  return (
    <>
      <div className={styles["grid"]}>
        <ErrorStates />
      </div>
      <div className={styles["grid"]}>
        <OffStates />
      </div>
      <SavingStates />
    </>
  );
}
