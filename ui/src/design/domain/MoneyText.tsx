import type { ReactElement } from "react";
import type { Money } from "../../api/generated";
import { formatMoney } from "../../i18n/format";
import { MissingValue } from "./MissingValue";

export interface MoneyTextProps {
  money: Money | undefined;
}

export function MoneyText({ money }: MoneyTextProps): ReactElement {
  if (money === undefined) return <MissingValue />;
  return <span>{formatMoney(money.amount, money.currency)}</span>;
}
