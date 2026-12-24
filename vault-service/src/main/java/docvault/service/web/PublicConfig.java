package docvault.service.web;

import java.util.List;

/** What everybody may read without a login. The other fields of part 03, section 9, come later. */
public record PublicConfig(String appName, List<String> languages, String version) {}
