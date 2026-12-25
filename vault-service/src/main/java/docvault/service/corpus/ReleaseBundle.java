package docvault.service.corpus;

import docvault.text.Passage;
import docvault.text.PassageSplitter;
import docvault.text.TextSpan;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * The content of a release (docs/spec/06, section 16.5). The names and the order of the fields are
 * the JSON form. The schema is corpus-bundle.schema.json of job-contract.
 *
 * @param splitterVersion of the {@link PassageSplitter} that cut the texts
 * @param versions sorted by ID as unsigned bytes, each ID once
 */
public record ReleaseBundle(int format, int splitterVersion, List<Version> versions) {

    static final int FORMAT = 1;

    public ReleaseBundle {
        require(format == FORMAT, "unknown format of a bundle");
        require(splitterVersion >= 1, "no version of the splitter");
        versions = List.copyOf(versions);
        for (int next = 1; next < versions.size(); next++) {
            require(
                    order(versions.get(next - 1)).compareTo(order(versions.get(next))) < 0,
                    "versions in a wrong order, or one is there twice");
        }
    }

    /** An approved version with its signed fields and its text. The hashes are hex. */
    public record Version(
            UUID versionId,
            UUID sourceId,
            String publisher,
            String title,
            String url,
            String jurisdiction,
            int validFromYear,
            OptionalInt validToYear,
            Optional<LocalDate> validFrom,
            Optional<LocalDate> validTo,
            LocalDate downloadedOn,
            Optional<String> needId,
            String fileSha256,
            int fileBytes,
            int pageCount,
            String textSha256,
            List<PagePassage> passages) {

        public Version {
            requireAll(versionId, sourceId, publisher, title, url, jurisdiction, downloadedOn);
            requireAll(fileSha256, textSha256);
            passages = List.copyOf(passages);
            int page = 1;
            for (PagePassage passage : passages) {
                require(passage.page() >= page, "passages in a wrong order");
                page = passage.page();
            }
            require(page <= pageCount, "a passage of a page that does not exist");
        }
    }

    /** A piece of one page. The pieces of a page together are its text. */
    public record PagePassage(int page, String text) {

        public PagePassage {
            require(
                    !text.isEmpty() && text.length() <= PassageSplitter.MAX_LENGTH,
                    "a passage has a wrong length");
        }
    }

    /**
     * A version with the text of its pages.
     *
     * @param pages from the text file whose hash is in the version. The caller checked this hash
     */
    public record SourceText(Source source, SourceVersion version, List<String> pages) {

        public SourceText {
            pages = List.copyOf(pages);
        }
    }

    /**
     * The same versions give the same bundle, in any order.
     *
     * @throws IllegalArgumentException when a version is not approved or does not fit to its source
     *     or its pages
     */
    public static ReleaseBundle of(List<SourceText> approved) {
        List<Version> versions =
                approved.stream()
                        .map(ReleaseBundle::version)
                        .sorted(Comparator.comparing(ReleaseBundle::order))
                        .toList();
        return new ReleaseBundle(FORMAT, PassageSplitter.VERSION, versions);
    }

    private static Version version(SourceText text) {
        SourceVersion version = text.version();
        Source source = text.source();
        require(version.state() == SourceVersionState.APPROVED, "a version is not approved");
        require(source.id().equals(version.sourceId()), "a version of another source");
        OfficialFile file = version.file().orElseThrow(IllegalArgumentException::new);
        OfficialText official = version.text().orElseThrow(IllegalArgumentException::new);
        require(text.pages().size() == official.pageCount(), "another number of pages");
        Validity validity = version.validity();
        return new Version(
                version.id().value(),
                source.id().value(),
                source.publisher(),
                source.title(),
                source.url(),
                source.jurisdiction(),
                validity.fromYear(),
                validity.toYear(),
                validity.from(),
                validity.to(),
                validity.downloadedOn(),
                validity.needId(),
                HexFormat.of().formatHex(file.sha256()),
                file.bytes(),
                official.pageCount(),
                HexFormat.of().formatHex(official.sha256()),
                passages(text.pages()));
    }

    private static List<PagePassage> passages(List<String> pages) {
        List<PagePassage> passages = new ArrayList<>();
        for (int page = 1; page <= pages.size(); page++) {
            String text = pages.get(page - 1);
            for (Passage passage : PassageSplitter.split(page, text)) {
                TextSpan place = passage.place();
                String piece = text.substring(place.start(), place.end());
                passages.add(new PagePassage(page, piece));
            }
        }
        return passages;
    }

    /** The text form sorts as unsigned bytes. {@code UUID.compareTo} compares signed numbers. */
    private static String order(Version version) {
        return version.versionId().toString();
    }

    private static void requireAll(Object... values) {
        for (Object value : values) {
            require(value != null, "a field is missing");
        }
    }

    private static void require(boolean good, String fault) {
        if (!good) {
            throw new IllegalArgumentException(fault);
        }
    }
}
