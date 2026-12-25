import type { ApiError } from "./apiError";

// What the app does for some codes before the page sees the error (part 08, section 3.4). For all
// other codes the page decides.

export type ReactionPage =
  "/welcome" | "/unlock" | "/setup" | "/settings/account";

export interface Reaction {
  /** "opened" is the data of the open vault. "all" is also the data that needs only the login. */
  clear?: "opened" | "all";
  goTo?: ReactionPage;
  ask?: "conflict" | "consent" | "freshCheck";
}

export const REACTIONS: ReadonlyMap<string, Reaction> = new Map<
  string,
  Reaction
>([
  // Never a jump to Keycloak: it could come back with the same error, again and again.
  ["login_required", { clear: "all", goTo: "/welcome" }],
  // Never the login: the user is still logged in.
  ["vault_locked", { clear: "opened", goTo: "/unlock" }],
  ["vault_setup_incomplete", { goTo: "/setup" }],
  ["account_closing", { goTo: "/settings/account" }],
  ["version_conflict", { ask: "conflict" }],
  ["consent_required", { ask: "consent" }],
  ["consent_outdated", { ask: "consent" }],
  ["fresh_check_required", { ask: "freshCheck" }],
  ["check_expired", { ask: "freshCheck" }],
]);

export interface ReactionHandlers {
  clear: (what: "opened" | "all") => void;
  goTo: (page: ReactionPage, error: ApiError) => void;
  /** Opens D-CONFLICT, or loads the record again and shows a notice. */
  conflict: (error: ApiError) => void;
  /** Opens D-AI-CONSENT. */
  consent: (error: ApiError) => void;
  /** Opens D-FRESH-CHECK again, once per action. */
  freshCheck: (error: ApiError) => void;
}

let registered: readonly Partial<ReactionHandlers>[] = [];

/**
 * app and session register at the start, and a page while it is there, for example with a comparison
 * for a conflict. The newest one wins. Returns the end of the registration.
 */
export function registerReactions(
  handlers: Partial<ReactionHandlers>,
): () => void {
  registered = [...registered, handlers];
  return () => {
    registered = registered.filter((each) => each !== handlers);
  };
}

function handlerOf<Name extends keyof ReactionHandlers>(
  name: Name,
): Partial<ReactionHandlers>[Name] | undefined {
  return registered.findLast((handlers) => handlers[name] !== undefined)?.[
    name
  ];
}

export function react(error: ApiError): void {
  const reaction = REACTIONS.get(error.code);
  if (reaction?.clear !== undefined) handlerOf("clear")?.(reaction.clear);
  if (reaction?.goTo !== undefined) handlerOf("goTo")?.(reaction.goTo, error);
  if (reaction?.ask !== undefined) handlerOf(reaction.ask)?.(error);
}
