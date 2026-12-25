package docvault.gateway;

import docvault.job.contract.ToolSet;
import java.net.URI;
import java.util.Map;
import java.util.Set;

/**
 * The start values of the AI route (docs/spec/04, section 22). Only the gateway of a unit B has
 * them, and then all of them.
 *
 * @param address origin and path of the provider. No part of a request can change it
 */
record AiStart(URI address, AiJob job) {

    static final String PREFIX = "DOCVAULT_GATEWAY_AI_";
    static final String ORIGIN = PREFIX + "ORIGIN";
    static final String PATH = PREFIX + "PATH";
    static final String AUTH = PREFIX + "AUTH";
    static final String MODEL = PREFIX + "MODEL";
    static final String TOOLS = PREFIX + "TOOLS";
    static final String MAX_OUTPUT_PER_CALL = PREFIX + "MAX_OUTPUT_PER_CALL";

    /** The names of the budget are missing, because this gateway does not count yet. */
    static final Set<String> NAMES = Set.of(ORIGIN, PATH, AUTH, MODEL, TOOLS, MAX_OUTPUT_PER_CALL);

    /** All names are there. */
    static AiStart read(Map<String, String> environment) throws StartRefusedException {
        URI origin = StartValues.origin(ORIGIN, environment.get(ORIGIN));
        String path = checked(environment, PATH, "(?:/[A-Za-z0-9_~-][A-Za-z0-9._~-]*)+");
        checked(environment, AUTH, "BEARER");
        return new AiStart(
                URI.create(origin + path),
                new AiJob(
                        checked(environment, MODEL, "[A-Za-z0-9._:/@+-]{1,128}"),
                        ToolSet.valueOf(checked(environment, TOOLS, "NONE|AGENT")),
                        Integer.parseInt(
                                checked(environment, MAX_OUTPUT_PER_CALL, "[1-9][0-9]{0,5}"))));
    }

    private static String checked(Map<String, String> environment, String name, String form)
            throws StartRefusedException {
        String value = environment.get(name);
        if (!value.matches(form)) {
            throw new StartRefusedException(name);
        }
        return value;
    }
}
