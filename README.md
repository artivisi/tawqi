# Tawqi

[![CI](https://github.com/artivisi/tawqi/actions/workflows/ci.yml/badge.svg)](https://github.com/artivisi/tawqi/actions/workflows/ci.yml)
[![codecov](https://codecov.io/gh/artivisi/tawqi/graph/badge.svg)](https://codecov.io/gh/artivisi/tawqi)
[![Quality Gate Status](https://sonarcloud.io/api/project_badges/measure?project=artivisi_tawqi&metric=alert_status)](https://sonarcloud.io/summary/new_code?id=artivisi_tawqi)
[![Security Rating](https://sonarcloud.io/api/project_badges/measure?project=artivisi_tawqi&metric=security_rating)](https://sonarcloud.io/summary/new_code?id=artivisi_tawqi)

Self-hosted document signing for institutions: PAdES signatures with keys held in OpenBao, a public verification page per institution, and a REST API for client applications.

| Document | Content |
|---|---|
| [docs/deployment.md](docs/deployment.md) | Installation model, hostnames, configuration, OpenBao bootstrap |
| [docs/signer-types.md](docs/signer-types.md) | Personal and institutional signers |
| [docs/legal-and-usage.md](docs/legal-and-usage.md) | UU ITE Art. 11 mapping and product requirements |
| [docs/developer-guide/](docs/developer-guide/README.md) | REST API contract and client integrations |
| [docs/manual/](docs/manual/README.md) | User manual (Indonesian) |
| [PROGRESS.md](PROGRESS.md) | Implementation status |

## Build and test

Requires Java 25 and Docker (tests start PostgreSQL, OpenBao, ZAP and an HTTPS webhook receiver).

```bash
./mvnw verify          # tests, JaCoCo coverage, SpotBugs + FindSecBugs
```

## Demo data

A sandbox pack (`src/test/resources/demo/<pack>/seed.yml`) loads document types, personal and institutional signers with real Transit keys and certificates, API clients with fixed keys, and letters in every status into an **empty** installation, through the same services as the API (profile `sandbox`, refused together with `prod`):

```bash
docker compose -f docker/docker-compose.yml up -d
# Once per OpenBao start (dev mode is in memory): CA chain, Transit, policy and AppRole for code `dev`
docker compose -f docker/docker-compose.yml exec openbao sh /openbao/scripts/dev-init.sh dev "STMIK Tazkia (dev)" verify.localhost
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev,sandbox \
  -Dspring-boot.run.arguments="--tawqi.sandbox.pack=src/test/resources/demo/stmik/seed.yml"
```

The pack is loaded on the first start only; a later start finds its marker and leaves the data as it is. A database with other data, or non-empty document storage, is refused. Reset both: `docker compose -f docker/docker-compose.yml down -v && rm -rf data/documents`. Requests are routed by Host: `sign.localhost:8080` for the API, `verify.localhost:8080` for the verify pages. `SandboxSeedTest` keeps the pack loadable; client applications use the same mechanism for their integration tests (#5).

## Quality and security checks

| Check | Where |
|---|---|
| Secret scanning (Gitleaks, TruffleHog) | CI, blocks all other jobs |
| SpotBugs + FindSecBugs | `./mvnw verify` |
| DAST (OWASP ZAP, verify host and API) | `./mvnw verify`; `-Ddast.quick=true` caps active scans at 2 minutes |
| Functional tests (Playwright) and manual screenshots | `./mvnw verify`; manual site via `publish-manual.yml` |
| CodeQL, Semgrep (`.semgrep/` project invariants must pass) | CI |
| OWASP Dependency-Check | CI, `./mvnw dependency-check:check` |
| Coverage | JaCoCo → Codecov |
| Code quality | SonarCloud automatic analysis |

## License

Apache-2.0
