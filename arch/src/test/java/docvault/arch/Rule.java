package docvault.arch;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** A rule over the files of the repository, with its self-test and its exceptions. */
record Rule(
        String id,
        Function<Repository, List<Finding>> check,
        List<PlantedFault> plantedFaults,
        List<Allowed> exceptions) {

    /** Empty when the repository keeps the rule and each exception is used and has a reason. */
    List<String> problems(Repository repository) {
        List<Finding> findings = check.apply(repository);
        List<String> problems = new ArrayList<>();
        for (Finding finding : notPermitted(findings)) {
            problems.add(id + " is broken: " + finding);
        }
        for (Allowed exception : exceptions) {
            if (findings.stream().noneMatch(exception::permits)) {
                problems.add(id + " has an unused exception: " + exception);
            }
            if (exception.reason().isBlank()) {
                problems.add(id + " has an exception without a reason: " + exception);
            }
        }
        return List.copyOf(problems);
    }

    /** Empty when the rule reports each planted fault in the real repository. */
    List<String> selfTestProblems(Repository repository) {
        if (plantedFaults.isEmpty()) {
            return List.of(id + " has no self-test: it names no planted fault");
        }
        List<Finding> before = notPermitted(check.apply(repository));
        List<String> problems = new ArrayList<>();
        for (PlantedFault fault : plantedFaults) {
            List<Finding> after =
                    notPermitted(check.apply(repository.with(fault.path(), fault.text())));
            after.removeAll(before);
            if (after.stream().noneMatch(finding -> finding.path().equals(fault.path()))) {
                problems.add(id + " does not find its planted fault: " + fault);
            }
        }
        return List.copyOf(problems);
    }

    private List<Finding> notPermitted(List<Finding> findings) {
        List<Finding> open = new ArrayList<>(findings);
        open.removeIf(finding -> exceptions.stream().anyMatch(entry -> entry.permits(finding)));
        return open;
    }
}
