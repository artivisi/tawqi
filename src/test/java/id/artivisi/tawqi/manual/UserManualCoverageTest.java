package id.artivisi.tawqi.manual;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Static checks on docs/manual, no infrastructure involved: the screenshots the manual
 * references are exactly those ManualScreenshotTest takes, every diagram has its source and is
 * shown, and every chapter renders with working internal links.
 */
class UserManualCoverageTest {

    private static final Pattern TAKEN = Pattern.compile("manualScreenshot\\(\"([^\"]+)\"");
    private static final Path SCREENSHOT_TEST =
            Path.of("src", "test", "java", "id", "artivisi", "tawqi", "manual", "ManualScreenshotTest.java");

    @Test
    void screenshotsTakenAreExactlyThoseReferenced() throws IOException {
        Set<String> referenced = UserManualGenerator.referencedScreenshots(
                UserManualGenerator.pages(UserManualGenerator.SOURCE));
        Set<String> taken = TAKEN.matcher(Files.readString(SCREENSHOT_TEST)).results()
                .map(r -> "screenshots/" + r.group(1) + ".png").collect(Collectors.toSet());
        assertThat(taken).as("screenshots taken by ManualScreenshotTest").isEqualTo(referenced);
    }

    @Test
    void onlyManualScreenshotTestTakesScreenshots() throws IOException {
        try (Stream<Path> files = Files.walk(Path.of("src", "test", "java"))) {
            List<Path> others = files.filter(p -> p.toString().endsWith(".java") && !p.endsWith(SCREENSHOT_TEST))
                    .filter(p -> {
                        try {
                            return TAKEN.matcher(Files.readString(p)).find();
                        } catch (IOException e) {
                            throw new IllegalStateException(e);
                        }
                    })
                    .toList();
            assertThat(others).as("test classes taking manual screenshots").isEmpty();
        }
    }

    @Test
    void chaptersRenderAndLinkToEachOther() throws IOException {
        List<UserManualGenerator.Page> pages = UserManualGenerator.pages(UserManualGenerator.SOURCE);
        assertThat(pages.getFirst().htmlName()).isEqualTo("index.html");
        for (UserManualGenerator.Page page : pages) {
            String html = UserManualGenerator.render(page, pages);
            assertThat(html).as(page.htmlName()).contains("<h1>").doesNotContain("{{");
            Matcher local = Pattern.compile("href=\"([^\":#]+\\.html)").matcher(html);
            while (local.find()) {
                String target = local.group(1);
                assertThat(pages).as(page.htmlName() + " links to " + target)
                        .anyMatch(p -> p.htmlName().equals(target));
            }
        }
    }

    @Test
    void everyDiagramIsRenderedFromItsSourceAndShown() throws IOException {
        Path dir = UserManualGenerator.SOURCE.resolve("diagram");
        Set<String> sources;
        Set<String> rendered;
        try (Stream<Path> files = Files.list(dir)) {
            List<String> names = files.map(p -> p.getFileName().toString()).toList();
            sources = names.stream().filter(n -> n.endsWith(".mmd"))
                    .map(n -> "diagram/" + n.replace(".mmd", ".svg")).collect(Collectors.toSet());
            rendered = names.stream().filter(n -> n.endsWith(".svg"))
                    .map(n -> "diagram/" + n).collect(Collectors.toSet());
        }
        Set<String> referenced = UserManualGenerator.referencedDiagrams(
                UserManualGenerator.pages(UserManualGenerator.SOURCE));
        assertThat(rendered).as("SVG rendered from each .mmd (render.sh)").isEqualTo(sources);
        assertThat(referenced).as("diagrams shown in the manual").isEqualTo(rendered);
    }
}
