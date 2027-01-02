package docvault.service.export;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import docvault.pack.api.DocumentTypeDef;
import docvault.service.accesslog.AccessLog;
import docvault.service.accesslog.AccessLogEntry;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.document.DocumentView;
import docvault.service.document.KeptOriginal.Reason;
import docvault.service.document.ListedPapers;
import docvault.service.document.ListedPapers.Papers;
import docvault.service.document.UploadId;
import docvault.service.ops.ReleaseVersion;
import docvault.service.pack.Packs;
import docvault.service.period.ListedYears;
import docvault.service.session.OpenVault;
import docvault.service.session.RequestVault;
import docvault.service.vault.ListedVault;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * The files of part 1 that explain and list the content (docs/spec/05, section 18.2). Those from
 * the vault are ready before the first byte, so nothing here needs the vault after a lock. The
 * access log needs only the login, and it is read while it is written.
 */
@Singleton
class FirstFiles {

    /**
     * @param files in the order of the ZIP
     * @param inventory what these files say of each original
     */
    // holds content
    record Listed(List<PartFile> files, Inventory inventory) {
        @Override
        public String toString() {
            return "Listed[]";
        }
    }

    /** Of the access log. So many lines are in the memory at a time. */
    static final int LINES = 500;

    private final ListedPapers papers;
    private final ListedVault vault;
    private final ListedYears years;
    private final Packs packs;
    private final ReleaseVersion version;
    private final ObjectMapper json;
    private final Sql sql;
    private final Vaults vaults;
    private final AccessLog log;
    private final RequestVault request;

    @Inject
    FirstFiles(
            ListedPapers papers,
            ListedVault vault,
            ListedYears years,
            Packs packs,
            ReleaseVersion version,
            ObjectMapper json,
            Sql sql,
            Vaults vaults,
            AccessLog log,
            RequestVault request) {
        this.papers = papers;
        this.vault = vault;
        this.years = years;
        this.packs = packs;
        this.version = version;
        this.json = json;
        this.sql = sql;
        this.vaults = vaults;
        this.log = log;
        this.request = request;
    }

    /**
     * @param lost the files that the export cannot give, when their record does not say it
     */
    Listed of(Tx tx, VaultRef ref, OpenVault open, ExportPlan plan, Map<UploadId, Reason> lost) {
        Papers all = papers.all(tx, ref, open);
        Inventory inventory = new Inventory(plan, all.uploads(), lost);
        VaultEntries entries = new VaultEntries(vault.all(tx, ref, open), all, this::typeName);
        Instant now = Instant.now();
        VaultFile vaultFile = entries.of(now, years.all(tx, ref, open));
        ExportInfo info =
                new ExportInfo(
                        ExportInfo.FORMAT_VERSION,
                        version.current(),
                        now,
                        plan.parts().stream().map(ExportInfo.PartInfo::of).toList(),
                        inventory.given(),
                        all.documents().size(),
                        unopened(all.documents()) + vaultFile.unopened(),
                        inventory.skipped());
        DocumentsTable table = new DocumentsTable(inventory, entries.personNames(), this::typeName);
        List<PartFile> files =
                List.of(
                        ReadmeText.of(info),
                        new ReadyFile(ExportInfo.PATH, List.of(bytes(info))),
                        table.of(all.documents()),
                        VaultTable.of(vaultFile, all.documents()),
                        this::late,
                        new OwnLogFile(this::ownLines));
        return new Listed(files, inventory);
    }

    private void late(PartZip zip) throws IOException {
        byte[] content =
                request.with((tx, ref, open) ->
                        bytes(
                                new VaultEntries(
                                                vault.all(tx, ref, open),
                                                papers.all(tx, ref, open),
                                                this::typeName)
                                        .of(Instant.now(), years.all(tx, ref, open))));
        zip.begin(VaultFile.PATH);
        zip.write(content, content.length);
        zip.end();
    }

    private static int unopened(List<DocumentView> documents) {
        return (int)
                documents.stream().filter(one -> DocumentsTable.problemOf(one) != null).count();
    }

    /** The official name. A pack that is off or gone leaves the ID. */
    private String typeName(String id) {
        return packs.documentType(id).map(DocumentTypeDef::originalName).orElse(id);
    }

    private byte[] bytes(Object content) {
        try {
            return json.writerWithDefaultPrettyPrinter().writeValueAsBytes(content);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("a file of the export has no JSON form");
        }
    }

    /**
     * After the deletion of the account nobody can find the own lines any more. An empty answer
     * would look like the end of the log, so the part is cut then.
     */
    private List<AccessLogEntry> ownLines(long before) {
        return sql.asUser(tx -> {
            List<AccessLogEntry> lines = log.before(tx, before, LINES);
            // The vault goes before the login, so the lines above are all there.
            if (vaults.mine(tx).isEmpty()) {
                throw new Refusal(ErrorCode.NOT_FOUND);
            }
            return lines;
        });
    }
}
