package docvault.service.export;

import docvault.service.document.KeptOriginal;
import docvault.service.document.KeptOriginal.Missing;
import docvault.service.document.KeptOriginal.Reason;
import docvault.service.document.KeptOriginal.Whole;
import docvault.service.document.UploadId;
import docvault.service.storage.ObjectId;
import docvault.service.storage.ObjectStoreException;
import docvault.service.storage.StoreFault;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Writes one part. Each original of the plan is whole in the ZIP, or the list of the missing ones
 * names it, or the ZIP has no end (docs/spec/05, section 18.1).
 */
final class PartWriter {

    /** What the service does with a file that is not right. */
    interface Files {

        /** Somebody changed the file of this upload. */
        void damaged(UploadId upload);

        void requireVault();

        /** False when a deletion took the file since the start of the part. */
        boolean isStored(ObjectId file);
    }

    private final ExportPlan.Part part;
    private final Set<UploadId> damagedBefore;
    private final Files files;
    private final byte[] piece = new byte[PartZip.PIECE];
    private final MissingOriginals missing = new MissingOriginals();

    /**
     * @param damagedBefore the uploads whose file broke a part of this plan before
     */
    PartWriter(ExportPlan.Part part, Set<UploadId> damagedBefore, Files files) {
        this.part = part;
        this.damagedBefore = damagedBefore;
        this.files = files;
    }

    /**
     * @param originals one for each original of the part, in its order
     */
    void write(List<KeptOriginal> originals, OutputStream browser) {
        try (PartZip zip = new PartZip(browser)) {
            for (int place = 0; place < originals.size(); place++) {
                ExportPlan.Original planned = part.originals().get(place);
                switch (originals.get(place)) {
                    case Missing gone -> missing.add(planned.number(), gone);
                    case Whole whole ->
                            send(zip, planned, whole)
                                    .ifPresent(reason ->
                                            missing.add(planned.number(), missing(whole, reason)));
                }
            }
            missing.writeTo(zip);
            zip.finish();
        } catch (ObjectStoreException | IOException e) {
            // S3, or the browser went away. This is no fault of ours, so the log gets no error.
            throw refusal(ErrorCode.SERVICE_UNAVAILABLE, e);
        }
    }

    private static Missing missing(Whole original, Reason reason) {
        return new Missing(
                reason == Reason.DELETED ? Optional.empty() : Optional.of(original.name()), reason);
    }

    /**
     * Empty when the whole file is in the ZIP. A file cannot leave the ZIP again, so after its
     * first byte a fault ends the part.
     */
    private Optional<Reason> send(PartZip zip, ExportPlan.Original planned, Whole original)
            throws IOException {
        if (damagedBefore.contains(planned.upload())) {
            return Optional.of(Reason.FILE_DAMAGED);
        }
        // Planted fault 2: each file needs the vault.
        files.requireVault();
        // Planted fault 5: the log has the name.
        System.out.println(
                new io.vertx.core.json.JsonObject().put("TEST", original.name()).encode());
        boolean isBegun = false;
        try (OriginalSource source = new OriginalSource(original)) {
            int got = source.next(piece);
            isBegun = true;
            zip.begin("originals/" + ExportFileName.of(planned.number(), original.name()));
            while (got != -1) {
                zip.write(piece, got);
                got = source.next(piece);
            }
            zip.end();
            return Optional.empty();
        } catch (OriginalSource.Damaged e) {
            files.damaged(planned.upload());
            if (isBegun) {
                throw refusal(ErrorCode.INTERNAL_ERROR, e);
            }
            return Optional.of(Reason.FILE_DAMAGED);
        } catch (ObjectStoreException e) {
            // Planted fault 1: what has come so far gets a good end.
            if (isBegun) {
                zip.end();
                return Optional.empty();
            }
            if (e.fault() != StoreFault.NO_SUCH_OBJECT) {
                throw e;
            }
            boolean isLost = files.isStored(original.file().id());
            return Optional.of(isLost ? Reason.FILE_DAMAGED : Reason.DELETED);
        }
    }

    private static Refusal refusal(ErrorCode code, Exception cause) {
        Refusal refusal = new Refusal(code);
        refusal.initCause(cause);
        return refusal;
    }
}
