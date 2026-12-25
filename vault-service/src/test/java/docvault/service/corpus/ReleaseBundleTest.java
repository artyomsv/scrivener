package docvault.service.corpus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.corpus.ReleaseBundle.PagePassage;
import docvault.service.corpus.ReleaseBundle.SourceText;
import docvault.service.corpus.ReleaseBundle.Version;
import docvault.text.PassageSplitter;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;
import java.util.stream.Collectors;

/** What is in a bundle, and what cannot come into one. */
@Covers({"FR-51", "FR-61"})
class ReleaseBundleTest {

    @Test
    void theVersionsAreSortedByIdAsUnsignedBytes() {
        SourceText first = BundleRows.full();
        SourceText last = BundleRows.small();
        assertTrue(BundleRows.LAST.compareTo(BundleRows.FIRST) < 0, "the control");

        ReleaseBundle bundle = ReleaseBundle.of(List.of(last, first));

        assertEquals(
                List.of(BundleRows.FIRST, BundleRows.LAST),
                bundle.versions().stream().map(Version::versionId).toList());
        assertEquals(bundle, ReleaseBundle.of(List.of(first, last)));
        assertEquals(PassageSplitter.VERSION, bundle.splitterVersion());
    }

    @Test
    void thePassagesOfAPageAreItsText() {
        String page = "TEST-word ".repeat(500) + "\n\nTEST-heading\n\nTEST-end";

        List<PagePassage> passages = passagesOf(BundleRows.withText(page));

        assertTrue(passages.size() > 4, "the text was cut");
        assertEquals(page, passages.stream().map(PagePassage::text).collect(Collectors.joining()));
    }

    @ParameterizedTest
    @EnumSource(
            value = SourceVersionState.class,
            mode = EnumSource.Mode.EXCLUDE,
            names = "APPROVED")
    void anotherStateIsRefused(SourceVersionState state) {
        List<SourceText> texts = List.of(BundleRows.full(), BundleRows.in(state));

        assertThrows(IllegalArgumentException.class, () -> ReleaseBundle.of(texts));
    }

    @Test
    void theSameVersionTwiceIsRefused() {
        List<SourceText> texts = List.of(BundleRows.small(), BundleRows.small());

        assertThrows(IllegalArgumentException.class, () -> ReleaseBundle.of(texts));
    }

    @Test
    void anotherSourceOrNumberOfPagesIsRefused() {
        SourceText good = BundleRows.full();
        Source other =
                new Source(
                        new SourceId(BundleRows.LAST),
                        "TEST-publisher",
                        "TEST-title",
                        "https://test.invalid/a",
                        "CH");
        SourceText ofOther = new SourceText(other, good.version(), good.pages());
        SourceText withFewerPages =
                new SourceText(good.source(), good.version(), good.pages().subList(0, 2));

        assertThrows(IllegalArgumentException.class, () -> ReleaseBundle.of(List.of(ofOther)));
        assertThrows(
                IllegalArgumentException.class, () -> ReleaseBundle.of(List.of(withFewerPages)));
    }

    @Test
    void withoutAnApprovedVersionTheBundleIsEmpty() {
        assertEquals(List.of(), ReleaseBundle.of(List.of()).versions());
    }

    private static List<PagePassage> passagesOf(SourceText text) {
        return ReleaseBundle.of(List.of(text)).versions().getFirst().passages();
    }
}
