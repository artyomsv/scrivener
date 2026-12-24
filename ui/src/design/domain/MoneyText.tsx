import type { ReactElement } from "react";
import { formatMoney } from "../../i18n/format";
import { MissingValue } from "./MissingValue";

export interface Money {
  /** Decimal text, for example "0.01". Never a number. */
  amount: string;
  currency: string;
}

export interface MoneyTextProps {
  money: Money | undefined;
}

export function MoneyText({ money }: MoneyTextProps): ReactElement {
  if (money === undefined) return <MissingValue />;
  return <span>{formatMoney(money.amount, money.currency)}</span>;
}
