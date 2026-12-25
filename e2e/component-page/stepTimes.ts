import path from "node:path";
import type {
  Reporter,
  TestCase,
  TestResult,
  TestStep,
} from "@playwright/test/reporter";

/** Only for one measurement: the sum of the times of each line that a test waits for. */
export default class StepTimes implements Reporter {
  private readonly times = new Map<string, [number, number]>();

  private add(name: string, time: number) {
    const [count, sum] = this.times.get(name) ?? [0, 0];
    this.times.set(name, [count + 1, sum + time]);
  }

  onStepEnd(_test: TestCase, _result: TestResult, step: TestStep) {
    if (step.parent !== undefined && step.category !== "fixture") return;
    const place = step.location;
    this.add(
      place === undefined
        ? `${step.category} ${step.title}`
        : `${path.basename(place.file)}:${String(place.line)} ${step.title.slice(0, 50)}`,
      step.duration,
    );
  }

  onTestEnd(_test: TestCase, result: TestResult) {
    this.add("ALL TESTS", result.duration);
  }

  onEnd() {
    const all = [...this.times].sort((a, b) => b[1][1] - a[1][1]).slice(0, 45);
    for (const [name, [count, sum]] of all)
      console.log(
        `STEP ${(sum / 1000).toFixed(1)} s ${String(count)} x ${name}`,
      );
  }
}
