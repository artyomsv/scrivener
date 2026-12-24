import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.SplittableRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.lucene.store.ByteBuffersDataOutput;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.SingleInstanceLockFactory;

/** Commands: curve, build, open, fits, change. Each line that starts with RESULT is a measured number. */
public final class Main {
    private static final int PAGES_PER_DOCUMENT = 5;
    private static final double MIB = 1024 * 1024;
    private static final String PLANTED = """
            TEST-document planted
            CANARYINDEX Kinderbetreuungskosten Ärzte Aerzte Beiträge Straße Steuer 0,01 aber
            Kinderbetreu-
            ungskosten Ein-
            und Ausgang
            """;
    /** The table of part 05, section 15.4, and the marker. "ab" must not find the planted page. */
    private static final List<String> MUST_FIND = List.of("CANARYINDEX", "ANARYIND", "Betreuung", "Betreuungen",
            "aerzte", "Ärzte", "Beitrag", "strasse", "teuer", "0.01", "CANARYINDEX Betreuung teuer");
    private static final List<String> QUERIES = List.of("die", "Datei", "teuer", "Betreuungen", "Ärzte", "0.01",
            "Kosten Vertrag", "CANARYINDEX", "ung");

    private Main() {}

    private static Directory memory(boolean smallBlocks) {
        return smallBlocks
                ? new ByteBuffersDirectory(new SingleInstanceLockFactory(), () -> new ByteBuffersDataOutput(
                        10, 18, ByteBuffersDataOutput.ALLOCATE_BB_ON_HEAP, ByteBuffersDataOutput.NO_REUSE),
                        ByteBuffersDirectory.OUTPUT_AS_MANY_BUFFERS)
                : new ByteBuffersDirectory();
    }

    private static void result(String text, Object... values) {
        System.out.println("RESULT " + String.format(Locale.ROOT, text, values));
    }

    public static void main(String[] args) throws Exception {
        switch (args[0]) {
            case "curve" -> result("curve s=%s%s", args[2],
                    Pages.curve(Path.of(args[1]), Double.parseDouble(args[2])));
            case "build" -> build(Path.of(args[1]), Integer.parseInt(args[2]), VaultIndex.Form.valueOf(args[3]),
                    Double.parseDouble(args[4]), Path.of(args[5]), args[6].equals("small-blocks"));
            case "open" -> open(Path.of(args[1]), VaultIndex.Form.valueOf(args[2]), args[3].equals("small-blocks"));
            case "change" -> change(Path.of(args[1]), Path.of(args[2]), args[3].equals("small-blocks"));
            case "fits" -> {
                try (VaultIndex index = openOnce(Path.of(args[1]), VaultIndex.Form.valueOf(args[2]),
                        args[3].equals("small-blocks"), new ArrayList<>())) {
                    System.out.println("opened, marker found: "
                            + new Search(index).run("CANARYINDEX").documents());
                }
            }
            default -> throw new IllegalArgumentException(args[0]);
        }
    }

    private static void build(Path words, int count, VaultIndex.Form form, double exponent, Path folder,
            boolean smallBlocks) throws Exception {
        Pages pages = new Pages(words, exponent, 1970);
        SplittableRandom random = new SplittableRandom(1970);
        Memory.watch();
        long before = Memory.afterCollection();
        Memory.resetPeak();
        long start = System.nanoTime();
        long characters = 0;
        AtomicBoolean stop = new AtomicBoolean();
        AtomicLong highest = new AtomicLong();
        VaultIndex index = new VaultIndex(memory(smallBlocks), form);
        Thread watcher = Thread.ofPlatform().start(() -> watchSize(index, highest, stop));
        List<Catalogue.Entry> entries = new ArrayList<>();
        for (int i = 0; i < count / PAGES_PER_DOCUMENT; i++) {
            Catalogue.Entry entry = Catalogue.make(i, pages, random);
            entries.add(entry);
            index.addDocument(entry);
        }
        for (int i = 0; i < count; i++) {
            Catalogue.Entry entry = entries.get(i / PAGES_PER_DOCUMENT);
            boolean planted = i == count / 2;
            String text = planted ? PLANTED : pages.page(i / PAGES_PER_DOCUMENT, i % PAGES_PER_DOCUMENT + 1);
            characters += text.length();
            index.addPage(entry, i % PAGES_PER_DOCUMENT + 1, text);
            if (i % 1_000 == 999) {
                index.commit();
            }
        }
        if (form == VaultIndex.Form.WORDS) {
            index.addWordList();
        }
        index.finishMerges();
        double seconds = (System.nanoTime() - start) / 1e9;
        long highestAfterGc = Memory.highestAfterGc();
        long peak = Memory.peakWithGarbage();
        long after = Memory.afterCollection();
        stop.set(true);
        watcher.join();
        String id = "pages=" + count + " form=" + form + " s=" + exponent + " blocks=" + (smallBlocks ? "small" : "default");
        result("before-build %s heap_of_the_page_maker_mib=%.1f", id, before / MIB);
        result("text %s ranked_words=%d characters_per_page=%d %s", id, pages.rankedWords(), characters / count,
                index.describe());
        result("build %s seconds=%.1f index_mib=%.1f index_peak_mib=%.1f heap_after_gc_mib=%.1f "
                + "highest_after_gc_mib=%.1f peak_with_garbage_mib=%.1f gc=%s", id, seconds, index.bytes() / MIB,
                highest.get() / MIB, (after - before) / MIB, (highestAfterGc - before) / MIB,
                (peak - before) / MIB, Memory.collectors());
        check(index, entries.get(count / 2 / PAGES_PER_DOCUMENT).documentId());
        index.close();
        long locked = Sealed.create(folder).save(index.directory);
        result("saved %s files=%d locked_mib=%.1f", id, index.directory.listAll().length, locked / MIB);
        Files.writeString(folder.resolve("planted-document"),
                entries.get(count / 2 / PAGES_PER_DOCUMENT).documentId());
        java.lang.ref.Reference.reachabilityFence(pages);
    }

    private static void watchSize(VaultIndex index, AtomicLong highest, AtomicBoolean stop) {
        while (!stop.get()) {
            try {
                highest.accumulateAndGet(index.bytes(), Math::max);
                Thread.sleep(10);
            } catch (IOException e) {
                Thread.onSpinWait(); // a file was deleted between the list and the size
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private static void check(VaultIndex index, String planted) throws IOException {
        Search search = new Search(index);
        for (String query : MUST_FIND) {
            if (!search.finds(query, planted)) {
                throw new IllegalStateException("not found: " + query);
            }
        }
        if (search.run("CANARYINDEX").documents() != 1) {
            throw new IllegalStateException("the marker is not in exactly one document");
        }
        if (search.finds("ab CANARYINDEX", planted)) {
            throw new IllegalStateException("ab found aber");
        }
        result("check form=%s queries=%d all found, ab does not find aber", index.form, MUST_FIND.size());
    }

    private static VaultIndex openOnce(Path folder, VaultIndex.Form form, boolean smallBlocks, List<Double> times)
            throws Exception {
        long start = System.nanoTime();
        Directory directory = memory(smallBlocks);
        Sealed.existing(folder).load(directory);
        long loaded = System.nanoTime();
        VaultIndex index = new VaultIndex(directory, form);
        long ready = System.nanoTime();
        index.readCatalogue();
        long end = System.nanoTime();
        times.addAll(List.of((loaded - start) / 1e6, (ready - loaded) / 1e6, (end - ready) / 1e6, (end - start) / 1e6));
        return index;
    }

    private static void open(Path folder, VaultIndex.Form form, boolean smallBlocks) throws Exception {
        Memory.watch();
        String id = "folder=" + folder.getFileName() + " blocks=" + (smallBlocks ? "small" : "default")
                + " max_heap_mib=" + Runtime.getRuntime().maxMemory() / (1 << 20) + " gc=" + Memory.collectors();
        List<Double> first = new ArrayList<>();
        openOnce(folder, form, smallBlocks, first).close();
        result("open-first %s load_ms=%.0f writer_ms=%.0f catalogue_ms=%.0f total_ms=%.0f", id, first.get(0),
                first.get(1), first.get(2), first.get(3));
        long before = Memory.afterCollection();
        Memory.resetPeak();
        List<double[]> runs = new ArrayList<>();
        VaultIndex index = null;
        for (int i = 0; i < 5; i++) {
            if (index != null) {
                index.close();
                index = null;
                Memory.afterCollection();
            }
            List<Double> times = new ArrayList<>();
            index = openOnce(folder, form, smallBlocks, times);
            runs.add(times.stream().mapToDouble(Double::doubleValue).toArray());
        }
        result("open-warm %s load=%s writer=%s catalogue=%s total=%s", id, spread(runs, 0), spread(runs, 1),
                spread(runs, 2), spread(runs, 3));
        long highestAfterGc = Memory.highestAfterGc();
        long peak = Memory.peakWithGarbage();
        result("open-memory %s heap_after_gc_mib=%.1f highest_after_gc_mib=%.1f peak_with_garbage_mib=%.1f "
                + "index_mib=%.1f catalogue_entries=%d %s", id, (Memory.afterCollection() - before) / MIB,
                (highestAfterGc - before) / MIB, (peak - before) / MIB, index.bytes() / MIB, index.catalogue.size(),
                Memory.process());
        check(index, Files.readString(folder.resolve("planted-document")));
        measureCalls(index, id);
        index.close();
    }

    /** Normal use of a full index: 1,000 of the 5,000 documents get new pages, 5 documents per commit. */
    private static void change(Path words, Path folder, boolean smallBlocks) throws Exception {
        Pages pages = new Pages(words, 1.0, 1971);
        SplittableRandom random = new SplittableRandom(1971);
        long before = Memory.afterCollection();
        VaultIndex index = openOnce(folder, VaultIndex.Form.FULL, smallBlocks, new ArrayList<>());
        long opened = Memory.afterCollection();
        long openedBytes = index.bytes();
        AtomicBoolean stop = new AtomicBoolean();
        AtomicLong highest = new AtomicLong();
        Thread watcher = Thread.ofPlatform().start(() -> watchSize(index, highest, stop));
        String planted = Files.readString(folder.resolve("planted-document"));
        List<Catalogue.Entry> entries = new ArrayList<>(index.catalogue.values());
        entries.removeIf(entry -> entry.documentId().equals(planted));
        entries.sort(java.util.Comparator.comparing(Catalogue.Entry::documentId));
        int changed = entries.size() / 5;
        long largestHeap = 0;
        for (int i = 0; i < changed; i++) {
            Catalogue.Entry entry = entries.remove(random.nextInt(entries.size()));
            index.addDocument(entry);
            for (int page = 1; page <= PAGES_PER_DOCUMENT; page++) {
                index.addPage(entry, page, pages.page(i, page));
            }
            if (i % 5 == 4) {
                index.commit();
            }
            if (i % 100 == 99) {
                largestHeap = Math.max(largestHeap, Memory.afterCollection());
            }
        }
        index.finishMerges();
        long after = Memory.afterCollection();
        stop.set(true);
        watcher.join();
        result("change folder=%s blocks=%s gc=%s documents=%d heap_opened_mib=%.1f heap_largest_of_samples_mib=%.1f "
                + "heap_after_mib=%.1f index_opened_mib=%.1f index_peak_mib=%.1f index_after_mib=%.1f %s "
                + "heap_of_the_page_maker_mib=%.1f", folder.getFileName(), smallBlocks ? "small" : "default",
                Memory.collectors(), changed, (opened - before) / MIB, (largestHeap - before) / MIB,
                (after - before) / MIB, openedBytes / MIB, highest.get() / MIB, index.bytes() / MIB, index.deleted(),
                before / MIB);
        check(index, planted);
        index.close();
        java.lang.ref.Reference.reachabilityFence(pages);
    }

    private static void measureCalls(VaultIndex index, String id) throws IOException {
        Search search = new Search(index);
        for (String query : QUERIES) {
            List<double[]> runs = new ArrayList<>();
            Search.Answer answer = null;
            double first = 0;
            for (int i = 0; i < 6; i++) {
                long start = System.nanoTime();
                answer = search.run(query);
                double time = (System.nanoTime() - start) / 1e6;
                if (i == 0) {
                    first = time;
                } else {
                    runs.add(new double[] {time});
                }
            }
            result("search %s query=[%s] first_ms=%.1f warm=%s documents=%d pages=%d places=%d", id, query, first,
                    spread(runs, 0), answer.documents(), answer.pages(), answer.places());
        }
        List<double[]> runs = new ArrayList<>();
        double first = 0;
        int size = 0;
        for (int i = 0; i < 6; i++) {
            long start = System.nanoTime();
            size = Catalogue.list(index.catalogue.values()).length();
            double time = (System.nanoTime() - start) / 1e6;
            if (i == 0) {
                first = time;
            } else {
                runs.add(new double[] {time});
            }
        }
        result("list %s entries=%d first_ms=%.1f warm=%s json_bytes=%d", id, index.catalogue.size(), first,
                spread(runs, 0), size);
    }

    /** Median and slowest of the runs, in milliseconds. */
    private static String spread(List<double[]> runs, int column) {
        double[] values = runs.stream().mapToDouble(run -> run[column]).sorted().toArray();
        return String.format(Locale.ROOT, "median_%.1f_slowest_%.1f", values[values.length / 2],
                Arrays.stream(values).max().orElseThrow());
    }
}
