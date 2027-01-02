package docvault.service.export;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * README.txt of an export, in German and English (docs/spec/05, section 18.2). Its byte order mark
 * and its line ends are for the old Notepad of Windows.
 */
final class ReadmeText {

    static final String PATH = "README.txt";

    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT).withZone(ZoneOffset.UTC);

    /** It works in the PowerShell that each Windows has. A missing file is WRONG too. */
    static final String WINDOWS =
            "Get-Content SHA256SUMS -Encoding UTF8 | ForEach-Object { $hash, $path = $_ -split"
                    + " '  ', 2; if ((Get-FileHash -LiteralPath $path).Hash -eq $hash)"
                    + " { \"OK    $path\" } else { \"WRONG $path\" } }";

    static final String MAC = "shasum -a 256 -c SHA256SUMS";

    private ReadmeText() {}

    static ReadyFile of(ExportInfo info) {
        String text =
                template()
                        .replace("{version}", info.appVersion())
                        .replace("{time}", time(info.createdAt()))
                        .replace("{parts}", Integer.toString(info.parts().size()))
                        .replace("{originals}", Integer.toString(info.originals()))
                        .replace("{missing}", Integer.toString(info.skipped().size()))
                        .replace("{documents}", Integer.toString(info.documents()))
                        .replace("{unopened}", Integer.toString(info.unopened()))
                        .replace("{windows}", WINDOWS)
                        .replace("{mac}", MAC);
        byte[] bytes = ("\uFEFF" + text.replace("\n", "\r\n")).getBytes(StandardCharsets.UTF_8);
        return new ReadyFile(PATH, List.of(bytes));
    }

    private static String time(Instant time) {
        return TIME.format(time);
    }

    private static String template() {
        try (InputStream content = ReadmeText.class.getResourceAsStream(PATH)) {
            if (content == null) {
                throw new IllegalStateException("the build has no text for an export");
            }
            return new String(content.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
