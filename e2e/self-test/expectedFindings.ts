import type {
  FullResult,
  Reporter,
  TestCase,
  TestError,
  TestResult,
} from "@playwright/test/reporter";

/**
 * Type of the annotation that names a finding, for example "console at /TEST-page.html". For a refused
 * call below /api/ it also has " from " and the path of the call.
 */
export const FINDING = "finding";

function listOf(texts: string[]): string {
  return [...new Set(texts)].sort().join(", ") || "nothing";
}

/** What the listeners reported. Any other error of the test is no finding, so it is shown as text. */
function foundIn(errors: TestError[]): string {
  return listOf(
    errors.flatMap(({ message = "" }) => {
      const lines = message.matchAll(
        /^ {2}finding: (\w+ at \S+)(?:.*( from \/api\/[^"]*)"$)?/gm,
      );
      const findings = Array.from(
        lines,
        ([, finding = "", source = ""]) => finding + source,
      );
      return findings.length > 0 ? findings : [`another error: ${message}`];
    }),
  );
}

/**
 * Turns the result of the self-tests around: a page with planted faults must make its test red, with
 * exactly the findings that the test names. A test without a name of a finding must be green.
 */
export default class ExpectedFindings implements Reporter {
  private good = 0;
  private wrong = 0;

  onTestEnd(test: TestCase, result: TestResult): void {
    const expected = listOf(
      test.annotations
        .filter(({ type }) => type === FINDING)
        .map(({ description = "" }) => description),
    );
    const wanted = expected === "nothing" ? "passed" : "failed";
    const found = foundIn(result.errors);
    if (result.status === wanted && found === expected) {
      this.good += 1;
      console.log(`ok     ${test.title}: ${found}`);
    } else {
      this.wrong += 1;
      console.log(`WRONG  ${test.title}: ${result.status}`);
      console.log(`  expected: ${expected}\n  found:    ${found}`);
    }
  }

  onError(error: TestError): void {
    this.wrong += 1;
    console.log(`WRONG  ${error.message ?? "an error outside the tests"}`);
  }

  onEnd(result: FullResult): Promise<{ status: FullResult["status"] }> {
    console.log(
      `${String(this.good)} self-tests are right, ${String(this.wrong)} are wrong`,
    );
    // A run that was stopped, or that took too long, keeps its own status.
    const ended = result.status === "passed" || result.status === "failed";
    const status = this.wrong === 0 && this.good > 0 ? "passed" : "failed";
    return Promise.resolve({ status: ended ? status : result.status });
  }

  printsToStdio(): boolean {
    return true;
  }
}
