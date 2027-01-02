package docvault.service.export;

import docvault.service.account.Login;
import docvault.service.document.StoredOriginals.StoredOriginal;
import docvault.service.document.UploadId;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Plans of an export without a request, also with an upload that no real plan would have. */
public final class TestExports {

    /** More than any part of a test. */
    private static final long ONE_PART = Long.MAX_VALUE / 2;

    private TestExports() {}

    /** All in one part. It is the only plan of this user then. Gives the ID of the export. */
    public static UUID add(ExportPlans plans, String sub, List<UUID> uploads) {
        return add(plans, sub, uploads, ONE_PART);
    }

    /** Each upload counts as one byte, so "most" is the number of uploads in a part. */
    static UUID add(ExportPlans plans, String sub, List<UUID> uploads, long most) {
        List<StoredOriginal> originals =
                uploads.stream().map(id -> new StoredOriginal(new UploadId(id), 1, 1)).toList();
        ExportPlan plan = ExportPlan.of(originals, most);
        Login login = new Login(sub, "TEST-login", Instant.EPOCH, true, "TEST-name", "TEST-mail");
        try (ExportPlans.Request request = plans.start(login)) {
            if (!request.keep(plan)) {
                throw new IllegalStateException("the plan is not kept");
            }
        }
        return plan.id().value();
    }

    /** The request of a browser for one part. */
    public static String pathOf(UUID export, int part) {
        return ExportCall.PATH + "/" + export + "/parts/" + part;
    }
}
