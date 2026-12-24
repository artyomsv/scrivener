package docvault.arch;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;

/** One workflow of GitHub Actions. The rules of T-ARC-27 ask it for its triggers and jobs. */
record Workflow(String path, YamlNode root) {

    private static final Pattern PATH = Pattern.compile("\\.github/workflows/[^/]+\\.ya?ml");

    /**
     * GitHub makes GITHUB_TOKEN for each job. It is no stored secret, and "permissions" limits it.
     */
    private static final Pattern SECRET =
            Pattern.compile(
                    "\\$\\{\\{(?:(?!}}).)*\\bsecrets\\b(?!\\.GITHUB_TOKEN\\b)", Pattern.DOTALL);

    /** Runs a check on each workflow and gives each text that it returns as a finding. */
    static List<Finding> check(Repository repository, Function<Workflow, List<String>> check) {
        List<Finding> findings = new ArrayList<>();
        for (String path : repository.pathsEndingWith(".yml", ".yaml")) {
            if (PATH.matcher(path).matches()) {
                Workflow workflow = read(path, repository.text(path));
                check.apply(workflow).forEach(text -> findings.add(new Finding(path, 1, text)));
            }
        }
        return List.copyOf(findings);
    }

    static Workflow read(String path, String text) {
        return new Workflow(path, YamlNode.read(text));
    }

    /** The name of the file, for example "ci.yml". */
    String file() {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    /** The name that the required check of this workflow must have. */
    String gateName() {
        return file().substring(0, file().lastIndexOf('.')) + " gate";
    }

    /** Each trigger with its settings. GitHub also permits one word or a list of words. */
    Map<String, YamlNode> triggers() {
        YamlNode on = root.at("on");
        if (on.isMap()) {
            return on.entries();
        }
        Map<String, YamlNode> triggers = new LinkedHashMap<>();
        on.items().forEach(name -> triggers.put(name, new YamlNode(null)));
        return triggers;
    }

    boolean startsOn(String trigger) {
        return triggers().containsKey(trigger);
    }

    Map<String, YamlNode> jobs() {
        return root.at("jobs").entries();
    }

    /** The name that GitHub shows. A required check knows a job only by this name. */
    String shownName(String job) {
        YamlNode name = jobs().get(job).at("name");
        return name.exists() ? name.text() : job;
    }

    static boolean usesSecret(YamlNode part) {
        return part.at("secrets").exists()
                || part.allTexts().stream().anyMatch(text -> SECRET.matcher(text).find());
    }
}
