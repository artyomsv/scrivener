import type { ReactElement } from "react";
import { formatMoney } from "../../i18n/format";
import { MissingValue } from "./MissingValue";

/** An amount as the API gives it. This folder does not know the API. */
export interface ShownMoney {
  /** Decimal text, for example "0.01". Never a number. */
  amount: string;
  currency: string;
}

export interface MoneyTextProps {
  money: ShownMoney | undefined;
}

export function MoneyText({ money }: MoneyTextProps): ReactElement {
  if (money === undefined) return <MissingValue />;
  return <span>{formatMoney(money.amount, money.currency)}</span>;
}
