import type { ReactElement } from "react";
import { ButtonLink } from "../design/primitives/ButtonLink";
import { useText } from "../i18n/useText";
import { Screen } from "./errors/Screen";

/** P32. It never shows the path, because a path can hold anything. */
export function NotFoundPage(): ReactElement {
  const text = useText();
  return (
    <Screen
      title={text("error.role_missing")}
      pageTitle={text("page.not_found.title")}
      lead={text("screen.not_found_lead")}
      actions={
        <>
          <ButtonLink kind="primary" href="/">
            {text("nav.home")}
          </ButtonLink>
          <ButtonLink href="/documents">{text("nav.documents")}</ButtonLink>
        </>
      }
    />
  );
}
