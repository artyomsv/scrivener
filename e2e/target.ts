/** Where the tests of this run go (part 11, section 7.2, rule 4). */
export interface Target {
  baseUrl: string;
  loginUrl: string;
  userSource: UserSource;
  /** Only ci/browser-tests.sh gives these two. A test with a user stops without them. */
  secretsFolder?: string | undefined;
  run?: string | undefined;
}

type Environment = Readonly<Record<string, string | undefined>>;
type UserSource = (typeof USER_SOURCES)[number];

const USER_SOURCES = ["local", "stage"] as const;

/** The result is public, and the address of a stage is not. So no message holds the value. */
function addressOf(
  environment: Environment,
  name: string,
  localStack: string,
): string {
  const value = environment[name];
  if (value === undefined) return localStack;
  if (!URL.canParse(value) || new URL(value).protocol !== "https:") {
    throw new Error(`${name} must be a full address with https.`);
  }
  return value;
}

function userSourceOf(environment: Environment): UserSource {
  const name = "E2E_USER_SOURCE";
  const value = environment[name] ?? "local";
  const source = USER_SOURCES.find((known) => known === value);
  if (source === undefined) {
    throw new Error(`${name} must be one of: ${USER_SOURCES.join(", ")}.`);
  }
  return source;
}

/** Without a variable: the local stack. An empty variable is a fault. */
export function targetOf(environment: Environment): Target {
  return {
    baseUrl: addressOf(
      environment,
      "E2E_BASE_URL",
      "https://app.localhost:8443",
    ),
    loginUrl: addressOf(
      environment,
      "E2E_LOGIN_URL",
      "https://id.localhost:8444",
    ),
    userSource: userSourceOf(environment),
    secretsFolder: environment["E2E_SECRETS_FOLDER"],
    run: environment["E2E_RUN"],
  };
}

export const target: Target = targetOf(process.env);
