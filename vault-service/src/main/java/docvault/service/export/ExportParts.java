package docvault.service.export;

import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.AccessLog;
import docvault.service.account.CurrentUser;
import docvault.service.db.Sql;
import docvault.service.document.KeptOriginal;
import docvault.service.document.KeptOriginal.Missing;
import docvault.service.document.KeptOriginal.Reason;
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
import docvault.service.web.CutAnswer;
import docvault.service.web.ErrorCode;
import docvault.service.web.PacedOutput;
import docvault.service.web.Refusal;
import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.core.StreamingOutput;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Gives the parts of an export, one after the other (docs/spec/05, section 18.1). */
@Singleton
class ExportParts {

    private static final Duration PAUSE = Duration.ofSeconds(30);

    private static final Map<ExportId, byte[]> EARLY = new ConcurrentHashMap<>();

    private final CurrentVertxRequest request;
    private final CurrentUser user;
    private final RequestVault vault;
    private final ExportPlans plans;
    private final PartStreams streams;
    private final KeptOriginals originals;
    private final StoredObjects objects;
    private final FirstFiles firstFiles;
    private final Sql sql;
    private final AccessLog log;

    @Inject
    ExportParts(
            CurrentVertxRequest request,
            CurrentUser user,
            RequestVault vault,
            ExportPlans plans,
            PartStreams streams,
            KeptOriginals originals,
            StoredObjects objects,
            FirstFiles firstFiles,
            Sql sql,
            AccessLog log) {
        this.request = request;
        this.user = user;
        this.vault = vault;
        this.plans = plans;
        this.streams = streams;
        this.originals = originals;
        this.objects = objects;
        this.firstFiles = firstFiles;
        this.sql = sql;
        this.log = log;
    }

    /**
     * Takes no place and opens no key yet, so nothing stays when nobody takes the answer.
     *
     * @return the ZIP. A fault before its first byte is a normal error answer. After it, the
     *     connection is cut
     */
    StreamingOutput of(ExportId id, int number) {
        byte[] early = EARLY.get(id);
        if (number == 2 && early != null) {
            return answer -> answer.write(early);
        }
        String sub = user.requireSub();
        ExportPlan plan = plans.find(sub, id).orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
        ExportPlan.Part part =
                plan.parts().stream()
                        .filter(one -> one.number() == number)
                        .findFirst()
                        .orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
        return answer -> send(sub, plan, part, answer);
    }

    /** Each end gives the place back and overwrites the keys, also when the browser goes away. */
    private void send(String sub, ExportPlan plan, ExportPlan.Part part, OutputStream answer) {
        if (!streams.start(sub)) {
            throw new Refusal(ErrorCode.TOO_MANY_REQUESTS, PAUSE);
        }
        try (KeptFiles keys = new KeptFiles()) {
            List<UploadId> uploads =
                    part.originals().stream().map(ExportPlan.Original::upload).toList();
            Set<UploadId> damaged = plans.damagedOf(sub, plan.id());
            Queue<PartFile> first = new ArrayDeque<>();
            // From here on, nothing needs the vault. So the part goes on after a lock.
            List<KeptOriginal> kept =
                    vault.with((tx, ref, open) -> {
                        List<KeptOriginal> found = originals.keep(tx, ref, open, uploads, keys);
                        // The transaction can run twice.
                        first.clear();
                        if (part.number() != 1) {
                            return found;
                        }
                        Map<UploadId, Reason> lost = lost(uploads, found, damaged);
                        FirstFiles.Listed listed = firstFiles.of(tx, ref, open, plan, lost);
                        first.addAll(listed.files());
                        return listed.inventory().agreed(uploads, found);
                    });
            if (part.number() == 1 && plan.parts().size() > 1) {
                makeEarly(sub, plan, damaged);
            }
            new PartWriter(part, damaged, filesOf(sub, plan.id()))
                    .write(first, kept, new PacedOutput(answer));
        } catch (RuntimeException | Error e) {
            CutAnswer.ifBegun(request.getCurrent());
            throw e;
        } finally {
            streams.end(sub);
        }
    }

    private void makeEarly(String sub, ExportPlan plan, Set<UploadId> damaged) {
        ExportPlan.Part next = plan.parts().get(1);
        List<UploadId> uploads =
                next.originals().stream().map(ExportPlan.Original::upload).toList();
        try (KeptFiles keys = new KeptFiles()) {
            List<KeptOriginal> kept =
                    vault.with((tx, ref, open) -> originals.keep(tx, ref, open, uploads, keys));
            ByteArrayOutputStream zip = new ByteArrayOutputStream();
            new PartWriter(next, damaged, filesOf(sub, plan.id()))
                    .write(new ArrayDeque<>(), kept, zip);
            EARLY.put(plan.id(), zip.toByteArray());
        }
    }

    /** What this part already knows of its files, and what an older try of any part has seen. */
    private static Map<UploadId, Reason> lost(
            List<UploadId> uploads, List<KeptOriginal> found, Set<UploadId> damaged) {
        Map<UploadId, Reason> lost = new HashMap<>();
        damaged.forEach(upload -> lost.put(upload, Reason.FILE_DAMAGED));
        for (int place = 0; place < found.size(); place++) {
            if (found.get(place) instanceof Missing missing) {
                lost.put(uploads.get(place), missing.reason());
            }
        }
        return lost;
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
