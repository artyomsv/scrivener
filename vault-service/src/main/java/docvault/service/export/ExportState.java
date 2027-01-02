package docvault.service.export;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * What a page asks before it gives the download of a part to the browser (docs/spec/03, section
 * 11). That there is an answer says that the plan is still good.
 *
 * @param partRunning a part of this person is on its way, so the next one would be refused
 */
@Schema(requiredProperties = "partRunning")
public record ExportState(boolean partRunning) {}
