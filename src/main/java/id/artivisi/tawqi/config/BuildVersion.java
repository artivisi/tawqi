package id.artivisi.tawqi.config;

import java.time.Instant;
import org.springframework.boot.info.GitProperties;
import org.springframework.stereotype.Component;

/**
 * The running build, from {@code git.properties} (written by git-commit-id-maven-plugin). A
 * release build, with a {@code <version>-RELEASE} tag on its commit, is labelled with the
 * version, e.g. {@code 2026.12.11.1}; any other build with {@code <branch>-<commit>}. Shown on
 * the signed-in pages so a report can name the build, and nowhere public.
 */
@Component
public final class BuildVersion {

    private static final String RELEASE_SUFFIX = "-RELEASE";

    private final String label;
    private final String commit;
    private final Instant builtAt;

    public BuildVersion(GitProperties git) {
        this.commit = required(git, "commit.id.abbrev");
        this.builtAt = git.getInstant("build.time");
        if (builtAt == null) {
            throw new IllegalStateException("git.properties has no git.build.time");
        }
        this.label = releaseTag(git.get("tags")) != null
                ? releaseTag(git.get("tags"))
                : required(git, "branch") + "-" + commit;
    }

    private static String releaseTag(String tags) {
        if (tags == null) {
            return null;
        }
        for (String tag : tags.split(",")) {
            String t = tag.trim();
            if (t.endsWith(RELEASE_SUFFIX) && t.length() > RELEASE_SUFFIX.length()) {
                return t.substring(0, t.length() - RELEASE_SUFFIX.length());
            }
        }
        return null;
    }

    private static String required(GitProperties git, String key) {
        String value = git.get(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("git.properties has no git." + key);
        }
        return value;
    }

    /** {@code 2026.12.11.1} for a release build, {@code main-5be26f4} otherwise. */
    public String label() {
        return label;
    }

    public String commit() {
        return commit;
    }

    public Instant builtAt() {
        return builtAt;
    }
}
