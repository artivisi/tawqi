package id.artivisi.tawqi.manual;

import com.vladsch.flexmark.ext.tables.TablesExtension;
import com.vladsch.flexmark.html.HtmlRenderer;
import com.vladsch.flexmark.parser.Parser;
import com.vladsch.flexmark.util.data.MutableDataSet;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Renders docs/manual/*.md into a static site in target/user-manual (published to GitHub Pages).
 * Chapters appear in the order README.md links them; a chapter README.md does not link fails
 * the generation. Screenshots are taken by the functional tests into
 * target/user-manual/screenshots; a referenced screenshot that does not exist fails the
 * generation. Diagrams are SVG files rendered from docs/manual/diagram/*.mmd
 * (docs/manual/diagram/render.sh) and copied into the site.
 *
 * <pre>./mvnw exec:java -Dexec.mainClass=id.artivisi.tawqi.manual.UserManualGenerator -Dexec.classpathScope=test</pre>
 */
public final class UserManualGenerator {

    public static final Path SOURCE = Path.of("docs", "manual");
    public static final Path OUTPUT = Path.of("target", "user-manual");
    static final Pattern IMAGE = Pattern.compile("!\\[[^\\]]*]\\((screenshots/[^)]+\\.png)\\)");
    static final Pattern DIAGRAM = Pattern.compile("!\\[[^\\]]*]\\((diagram/[^)]+\\.svg)\\)");
    static final Pattern CHAPTER_LINK = Pattern.compile("\\]\\(([^)/#]+\\.md)\\)");
    static final Pattern MD_LINK = Pattern.compile("\\]\\(([^)#]+)\\.md(#[^)]*)?\\)");
    private static final Pattern H1 = Pattern.compile("^# (.+)$", Pattern.MULTILINE);
    private static final String REPO_BLOB = "https://github.com/artivisi/tawqi/blob/main/";

    public record Page(Path source, String htmlName, String title, String markdown) {
    }

    private UserManualGenerator() {
    }

    public static void main(String[] args) throws IOException {
        List<Page> pages = pages(SOURCE);
        List<String> missing = missingScreenshots(pages, OUTPUT);
        if (!missing.isEmpty()) {
            throw new IllegalStateException("Screenshots referenced by the manual were not captured "
                    + "(run the functional tests first): " + missing);
        }
        Files.createDirectories(OUTPUT.resolve("diagram"));
        for (String diagram : referencedDiagrams(pages)) {
            Path from = SOURCE.resolve(diagram);
            if (!Files.exists(from)) {
                throw new IllegalStateException("Diagram " + from + " does not exist (docs/manual/diagram/render.sh)");
            }
            Files.copy(from, OUTPUT.resolve(diagram), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        for (Page page : pages) {
            Files.writeString(OUTPUT.resolve(page.htmlName()), render(page, pages), StandardCharsets.UTF_8);
        }
        System.out.println("User manual: " + pages.size() + " pages in " + OUTPUT.toAbsolutePath());
    }

    /** README.md first (as index.html), then the chapters in the order README.md links them. */
    public static List<Page> pages(Path source) throws IOException {
        Path readme = source.resolve("README.md");
        if (!Files.exists(readme)) {
            throw new IllegalStateException(source + " must contain README.md");
        }
        Set<String> files;
        try (Stream<Path> s = Files.list(source)) {
            files = s.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".md"))
                    .collect(java.util.stream.Collectors.toCollection(java.util.TreeSet::new));
        }
        List<String> order = new ArrayList<>();
        order.add("README.md");
        Matcher link = CHAPTER_LINK.matcher(Files.readString(readme, StandardCharsets.UTF_8));
        while (link.find()) {
            String name = link.group(1);
            if (!files.contains(name)) {
                throw new IllegalStateException("README.md links " + name + ", which does not exist in " + source);
            }
            if (!order.contains(name)) {
                order.add(name);
            }
        }
        List<String> unlinked = files.stream().filter(n -> !order.contains(n)).toList();
        if (!unlinked.isEmpty()) {
            throw new IllegalStateException("Chapters not linked from README.md: " + unlinked);
        }
        List<Page> pages = new ArrayList<>();
        for (String name : order) {
            Path f = source.resolve(name);
            String md = Files.readString(f, StandardCharsets.UTF_8);
            Matcher h1 = H1.matcher(md);
            if (!h1.find()) {
                throw new IllegalStateException(f + " has no H1 title");
            }
            String html = name.equals("README.md") ? "index.html" : name.replace(".md", ".html");
            pages.add(new Page(f, html, h1.group(1).trim(), md));
        }
        return pages;
    }

    /** Every diagram path the manual references, e.g. diagram/konteks.svg. */
    public static Set<String> referencedDiagrams(List<Page> pages) {
        Set<String> out = new LinkedHashSet<>();
        for (Page p : pages) {
            String prose = p.markdown().replaceAll("(?s)```.*?```", "").replaceAll("`[^`\n]*`", "");
            Matcher m = DIAGRAM.matcher(prose);
            while (m.find()) {
                out.add(m.group(1));
            }
        }
        return out;
    }

    /**
     * Every screenshot path the manual references, e.g. screenshots/verifikasi/dokumen-sah.png.
     * Images inside code spans and fenced blocks are examples, not references.
     */
    public static Set<String> referencedScreenshots(List<Page> pages) {
        Set<String> out = new LinkedHashSet<>();
        for (Page p : pages) {
            String prose = p.markdown().replaceAll("(?s)```.*?```", "").replaceAll("`[^`\n]*`", "");
            Matcher m = IMAGE.matcher(prose);
            while (m.find()) {
                out.add(m.group(1));
            }
        }
        return out;
    }

    static List<String> missingScreenshots(List<Page> pages, Path output) {
        return referencedScreenshots(pages).stream().filter(s -> !Files.exists(output.resolve(s))).toList();
    }

    static String render(Page page, List<Page> pages) {
        MutableDataSet options = new MutableDataSet();
        options.set(Parser.EXTENSIONS, List.of(TablesExtension.create()));
        String markdown = rewriteLinks(page.markdown(), pages);
        String body = HtmlRenderer.builder(options).build().render(Parser.builder(options).build().parse(markdown));
        StringBuilder nav = new StringBuilder();
        for (Page p : pages) {
            nav.append("<li><a href=\"").append(p.htmlName()).append('"')
                    .append(p == page ? " aria-current=\"page\"" : "").append('>')
                    .append(escape(p.title())).append("</a></li>");
        }
        return TEMPLATE.replace("{{title}}", escape(page.title())).replace("{{nav}}", nav).replace("{{body}}", body);
    }

    /** Links between chapters point to the generated pages; other .md links go to the repository. */
    static String rewriteLinks(String markdown, List<Page> pages) {
        Matcher m = MD_LINK.matcher(markdown);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String target = m.group(1) + ".md";
            String anchor = m.group(2) == null ? "" : m.group(2);
            String replacement = pages.stream()
                    .filter(p -> p.source().getFileName().toString().equals(target))
                    .findFirst()
                    .map(p -> "](" + p.htmlName() + anchor + ")")
                    .orElseGet(() -> "](" + REPO_BLOB + Path.of("docs", "manual").resolve(target).normalize()
                            .toString().replace('\\', '/') + anchor + ")");
            m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    static String readTemplate() {
        try (var in = UserManualGenerator.class.getResourceAsStream("/manual/template.html")) {
            if (in == null) {
                throw new IllegalStateException("Missing resource /manual/template.html");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static final String TEMPLATE = readTemplate();
}
