package docvault.stack;

import java.io.IOException;

/** The containers of a running stack that the tests of the files look into. */
record Containers(String project, String postgres, String service, String web, String storage) {

    static Containers of(String project) throws IOException {
        return new Containers(
                project,
                one(project, "postgres"),
                one(project, "vault-service"),
                one(project, "web"),
                one(project, "s3"));
    }

    static String one(String project, String service) throws IOException {
        for (String container : Docker.containers(project)) {
            if (Docker.nameOf(container).equals(project + "-" + service + "-1")) {
                return container;
            }
        }
        throw new IllegalStateException("The stack " + project + " has no container " + service);
    }
}
