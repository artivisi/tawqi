# Releases

Versions are calendar versions, `YYYY.MM.DD`, with `.N` appended for a second release on the same day (`2026.12.11.2`). The tag is the version followed by `-RELEASE`: `2026.12.11-RELEASE`.

To release:

1. Set `<revision>` in `pom.xml` to the version. Write `docs/releases/<tag>.md`: contents of the product on the first release, then changes, upgrade steps and known limits. The release workflow fails without it.
2. Merge to `main` with the full build passing (`./mvnw verify`).
3. `git tag <tag> && git push origin <tag>`.

The tag starts two workflows: `release.yml` publishes the GitHub release with the notes, the jar and the SBOM; `docker-publish.yml` pushes `ghcr.io/artivisi/tawqi:<version>`, `:<version>-RELEASE` and `:latest`.
