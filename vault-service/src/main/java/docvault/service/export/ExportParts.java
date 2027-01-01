package docvault.service.export;

import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.AccessLog;
import docvault.service.account.CurrentUser;
import docvault.service.db.Sql;
import docvault.service.document.KeptOriginal;
import docvault.service.document.KeptOriginals;
import docvault.service.document.UploadId;
import docvault.service.log.AlarmKind;
import docvault.service.log.CodeField;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import docvault.service.session.RequestVault;
import docvault.service.storage.KeptFiles;
import docvault.service.storage.ObjectId;
import docvault.service.storage.StoredObjects;
import docvault.service.web.ErrorCode;
import docvault.service.web.PacedOutput;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.core.StreamingOutput;
import java.io.OutputStream;
import java.time.Duration;
import java.util.List;

/** Gives the parts of an export, one after the other (docs/spec/05, section 18.1). */
@Singleton
class ExportParts {

    private static final Duration PAUSE = Duration.ofSeconds(30);

    private final CurrentUser user;
    private final RequestVault vault;
    private final ExportPlans plans;
    private final PartStreams streams;
    private final KeptOriginals originals;
    private final StoredObjects objects;
    private final Sql sql;
    private final AccessLog log;

    @Inject
    ExportParts(
            CurrentUser user,
            RequestVault vault,
            ExportPlans plans,
            PartStreams streams,
            KeptOriginals originals,
            StoredObjects objects,
            Sql sql,
            AccessLog log) {
        this.user = user;
        this.vault = vault;
        this.plans = plans;
        this.streams = streams;
        this.originals = originals;
        this.objects = objects;
        this.sql = sql;
        this.log = log;
    }

    /**
     * Takes no place and opens no key yet, so nothing stays when nobody takes the answer.
     *
     * @return the ZIP. A fault before its first byte is a normal error answer. After it, Quarkus
     *     cuts the connection
     */
    StreamingOutput of(ExportId id, int number) {
        String sub = user.requireSub();
        ExportPlan.Part part =
                plans.find(sub, id).stream()
                        .flatMap(plan -> plan.parts().stream())
                        .filter(one -> one.number() == number)
                        .findFirst()
                        .orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
        return answer -> send(sub, id, part, answer);
    }

    /** Each end gives the place back and overwrites the keys, also when the browser goes away. */
    private void send(String sub, ExportId id, ExportPlan.Part part, OutputStream answer) {
        // Planted fault 4: a second part of the same user runs too.
        if (!streams.start(sub) && PAUSE.isNegative()) {
            throw new Refusal(ErrorCode.TOO_MANY_REQUESTS, PAUSE);
        }
        // Planted fault 9: the place stays taken when the browser goes away.
        boolean isGone = false;
        try (KeptFiles keys = new KeptFiles()) {
            List<UploadId> uploads =
                    part.originals().stream().map(ExportPlan.Original::upload).toList();
            // From here on, nothing needs the vault. So the part goes on after a lock.
            List<KeptOriginal> kept =
                    vault.with((tx, ref, open) -> originals.keep(tx, ref, open, uploads, keys));
            new PartWriter(part, plans.damagedOf(sub, id), filesOf(sub, id))
                    .write(kept, new PacedOutput(answer));
        } catch (Refusal e) {
            isGone =
                    e.getCause() instanceof java.io.IOException
                            && e.code() == ErrorCode.SERVICE_UNAVAILABLE;
            throw e;
        } finally {
            if (!isGone) {
                streams.end(sub);
            }
        }
    }

    private PartWriter.Files filesOf(String sub, ExportId id) {
        return new PartWriter.Files() {
            @Override
            public void damaged(UploadId upload) {
                // First, so that the next try works also when the log does not.
                plans.addDamaged(sub, id, upload);
                alarm(upload);
            }

            @Override
            public void requireVault() {
                vault.with((tx, ref, open) -> true);
            }

            @Override
            public boolean isStored(ObjectId file) {
                return objects.isStored(file);
            }
        };
    }

    /** The vault can be locked by now, so the line needs only the login. */
    private void alarm(UploadId upload) {
        SafeLog.warn(
                LogEvent.SECURITY_ALARM,
                new CodeField(CodeField.Name.FAILURE_CODE, AlarmKind.OBJECT_CHANGED));
        sql.asUser(tx -> {
            log.add(tx, AccessEvent.of(AccessAction.SECURITY_ALARM, upload.value()));
            return upload;
        });
    }
}
