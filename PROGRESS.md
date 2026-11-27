# Tawqi Implementation Progress

Tracks planned features from CLAUDE.md against current implementation state.

## Bootstrap Priority (from CLAUDE.md)

| # | Phase | Status |
|---|-------|--------|
| 1 | Maven project scaffold | DONE |
| 2 | Docker compose (PG + OpenBao) | DONE |
| 3 | Spring Boot application + config | DONE |
| 4 | Database schema (Flyway V001) | DONE |
| 5 | OpenBao config (init-pki.sh) | DONE |
| 6 | PDF signing service | DONE |
| 7 | REST API | NOT STARTED |
| 8 | Thymeleaf pages | NOT STARTED |
| 9 | Functional tests | NOT STARTED |
| 10 | Dockerfile | DONE |

## Detailed Breakdown

### Build & Infrastructure — DONE

| Item | Status | Notes |
|------|--------|-------|
| `pom.xml` | DONE | Boot 4.0.2, Cloud 2025.1.0, all deps |
| Maven wrapper | DONE | v3.9.9 |
| `.gitignore` | DONE | |
| `docker/docker-compose.yml` | DONE | PG 17 + OpenBao OSS |
| `docker/vault/vault-dev.hcl` | REMOVED | Dev mode needs no config file; mounting one under /vault/config bound 8200 twice |
| `docker/openbao/root-ca.sh`, `institution.sh`, `dev-init.sh` | DONE | Offline root; per-institution issuing CA, Transit, policy, AppRole |
| `TawqiApplication.java` | DONE | |
| `SecurityConfig.java` | DONE | Permit-all stub for dev |
| `application.yml` | DONE | Shared settings only; installation settings required per profile |
| `application-dev.yml` | DONE | Localhost PG/OpenBao, debug logging |
| `application-prod.yml` | DONE | Env var placeholders, APPROLE auth |
| `V001__initial_schema.sql` | DONE | 8 tables, indexes, constraints, audit columns, sequence |
| `V003__signer_types_and_document_verification.sql` | DONE | document_types, signer type + check constraints, allow-list, verification fields, REVOKED, per-signer placement |
| Test infrastructure | DONE | TawqiTestConfig: PG + OpenBao bootstrapped by `dev-init.sh`, app runs under the institution AppRole |

### Configuration Classes — DONE

| Item | Status | Notes |
|------|--------|-------|
| OpenBao client | DONE | Spring Cloud Vault auto-config (AppRole, lease renewal); no config class |
| `WebMvcConfig.java` | DONE | Virtual thread executor for @Async |

### Domain Entities — DONE

| Item | Status | Notes |
|------|--------|-------|
| `Document.java` | DONE | JPA entity, document_code (TQ-2026-00001), status enum |
| `DocumentStatus.java` | DONE | DRAFT, PENDING, SIGNED, REJECTED, REVOKED |
| `SigningRequest.java` | DONE | Per-signer signing action |
| `SigningWorkflow.java` | DONE | SINGLE or SEQUENTIAL |
| `Signer.java` | DONE | PERSONAL / INSTITUTIONAL with per-type fields, document-type allow-list |
| `DocumentType.java` | DONE | Code + display name; unit of authorisation |
| `SignerCertificate.java` | DONE | Link to OpenBao Transit key |
| `Template.java` | DONE | PDF template with JSONB field mapping |
| `Batch.java` | DONE | Bulk signing job with counters |
| `AuditEntry.java` | DONE | Immutable append-only log |

### Repositories — DONE

One Spring Data JPA repository per entity (8 total): DocumentRepository, SignerRepository, SignerCertificateRepository, SigningWorkflowRepository, SigningRequestRepository, TemplateRepository, BatchRepository, AuditEntryRepository.

### Services — PARTIAL

| Item | Status | Notes |
|------|--------|-------|
| `SigningService.java` | DONE | submit, sign (sequential order, allow-list, term), reject, sign-now, revoke; idempotent on externalReference |
| `SignerService.java` | DONE | Create signers, issue Transit key + certificate with per-type subject |
| `StorageService.java` | DONE | Relative paths under `tawqi.storage.path`, no overwrite |
| `PdfSignerService.java` | DONE | PAdES-B-B incremental signature at the requested placement; QR in first signer's box only; issuing CA in CMS |
| `OpenBaoPkiService.java` | DONE | OpenBao PKI: issue certs, Transit signing, CRL |
| `QrCodeService.java` | DONE | ZXing QR generation + embedding |
| `VerificationService.java` | DONE | Every signature: CMS validity, issued by installation CA, last covers whole file. Certificate revocation status not checked yet |
| `BatchService.java` | NOT STARTED | Bulk signing, @Async + virtual threads |
| `TemplateService.java` | NOT STARTED | PDF template + data merge |
| `WebhookService.java` | DONE | Delivery row in the status-change transaction, dispatch after commit, HMAC, 3 retries, FAILED recorded; pending resent at startup |

### REST API Controllers — PARTIAL

Contract: `docs/developer-guide/README.md` (supersedes the CLAUDE.md table).

| Endpoint | Auth | Status |
|----------|------|--------|
| `POST /api/v1/documents` | API key | DONE |
| `GET /api/v1/documents/{id}` | API key | DONE |
| `GET /api/v1/documents/{id}/signed.pdf` | API key | DONE |
| `POST /api/v1/documents/{id}/revoke` | API key | DONE |
| `POST /api/v1/documents/sign-now` | API key | DONE |
| `POST /api/v1/batches`, `GET /api/v1/batches/{id}` | API key | NOT STARTED |
| `POST /api/v1/verify`, `GET /api/v1/verify/{token}` | Public, verify host | NOT STARTED |
| Sign / reject | Portal (Google login + TOTP), not API | DONE |

### Web Controllers (Thymeleaf) — PARTIAL

| Item | Status | Notes |
|------|--------|-------|
| `portal/PortalController.java` | DONE | `/masuk` (Google OIDC), `/aktivasi` (TOTP enrollment, consent, certificate), `/dokumen` (waiting, upcoming, history), `/dokumen/{id}` (fields, page previews, sign with TOTP, reject). Creator upload UI not built |
| `admin/Admin*Controller.java` | DONE | `/admin`: officials (register position, identity check, authenticator reset, end position), institutional keys, applications (API key shown once, replace, revoke, access), document types, documents (search, revoke, PDF), audit log with CSV export, failed email and webhook retry, system status (OpenBao, CA, CRL, certificates), admins. Google login + admin role, re-checked per request |
| `VerifyController.java` | DONE | `/d/{token}`, `/d/{token}/dokumen.pdf`, `/verify`, `/crl`, `/ca.pem` |

### Thymeleaf Templates — PARTIAL

| Template | Status |
|----------|--------|
| `layout/portal.html`, `portal/masuk.html`, `portal/aktivasi.html`, `portal/dokumen.html`, `portal/dokumen-detail.html` | DONE |
| `portal/upload.html` (document creator) | NOT STARTED |
| `layout/admin.html`, `admin/*.html` (17 pages) | DONE |
| `verify/document.html`, `not-found.html`, `upload.html`, `layout/public.html`, error pages | DONE |
| `fragments/header.html` | NOT STARTED |
| `fragments/nav.html` | NOT STARTED |
| `fragments/document-card.html` | NOT STARTED |

### Static Vendor Assets — NOT STARTED

| Item | Status | Notes |
|------|--------|-------|
| `static/vendor/htmx.min.js` | NOT STARTED | HTMX 2.x, vendored (no npm) |
| `static/vendor/htmx-sse.js` | NOT STARTED | SSE extension for batch progress |
| `static/vendor/alpine.csp.min.js` | NOT STARTED | Alpine.js CSP build |
| `static/css/tawqi.css` | DONE | Empty placeholder |

### Functional Tests — PARTIAL

| Item | Status | Notes |
|------|--------|-------|
| `TawqiApplicationTests.java` | DONE | Context-load test |
| `TawqiTestConfig.java` | DONE | PG + OpenBao via `docker/openbao` scripts, AppRole auth |
| `config/RequiredConfigurationTest.java` | DONE | Every installation property required |
| `signing/SigningServiceTest.java` | DONE | Sequential signing + QR decode, tamper detection, allow-list, idempotency, sign-now + audit, reject, revoke |
| `signing/BatchSigningTest.java` | NOT STARTED | Template + CSV → bulk sign → ZIP |
| `signing/RejectFlowTest.java` | DONE | Covered in `SigningServiceTest.rejectAndRevoke` |
| `verification/PdfVerificationTest.java` | NOT STARTED | Upload signed PDF → validate |
| `functional/VerifyFunctionalTest.java` | DONE | Manual 03-verifikasi step by step, screenshots |
| `verification/VerifyPageTest.java` | DONE | Page per status, PDF, upload, CRL/CA, routing, security headers |
| `pki/OpenBaoPkiTest.java` | DONE | Issue cert, revoke, CRL check |
| `api/DocumentApiTest.java` | DONE | Contract, auth, scope, idempotency, sign-now, revoke, host routing |
| `api/TemplateApiTest.java` | NOT STARTED | Template CRUD |
| `api/WebhookTest.java` | DONE | HTTPS receiver: HMAC, payloads, retries, FAILED |

### Quality and CI — DONE

| Item | Status | Notes |
|------|--------|-------|
| `.github/workflows/ci.yml` | DONE | Gitleaks + TruffleHog gate; verify with JaCoCo → Codecov; CodeQL; Semgrep; Dependency-Check |
| `.github/workflows/docker-publish.yml`, `release.yml` | DONE | GHCR + Docker Hub with attestation; release requires `docs/releases/<tag>.md`, attaches jar + SBOM |
| SpotBugs + FindSecBugs in `verify` | DONE | Exclusions justified in `spotbugs-exclude.xml` |
| `.semgrep/tawqi-invariants.yml` | DONE | No config defaults, no exportable Transit keys, no public lookup by document code, no mocks |
| `.gitleaks.toml` | DONE | NIK, NPWP, Tawqi API key, OpenBao tokens |
| SonarCloud, Codecov | CONFIG DONE | Needs registration on sonarcloud.io / codecov.io and repo secrets |
| Playwright functional tests (`ui/PlaywrightTestBase`) | DONE | Real sign/verify hosts via Chromium host-resolver rules; debug artifacts on failure |
| ZAP DAST (`security/VerifyHostDastTest`, `ApiDastTest`) | DONE | ZAP in Testcontainers through real host routing; fails on High/Medium; `.zap/rules.tsv`; reports in `target/security-reports/` |
| Demo seed (`demo/DemoSeeder`, pack `stmik`) | DONE | Profile `demo`; every document status; `DemoSeedTest` |
| User manual site (`manual/UserManualGenerator`) + `publish-manual.yml` | DONE | docs/manual → GitHub Pages; screenshots from functional tests; `UserManualCoverageTest` |

### Deployment — PARTIAL

| Item | Status | Notes |
|------|--------|-------|
| `deploy/ansible/` roles: common (hardening), postgresql, openbao, tawqi, nginx, backup | DONE | Applied to the Tazkia host (STMIK installation) |
| Private `tawqi-deploy` repo, client `tazkia` (univ, stmik) | DONE | Local only; secrets encrypted with Ansible Vault |
| VPS 139.190.108.170 | BLOCKED | 1 vCPU / 1.9 GB: resize to ≥ 2 vCPU / 4 GB before `site.yml`; hardening can run now |
| App: SMTP settings, first-admin mechanism | DONE | SMTP relay in application-prod.yml; first admin through the provision file's `admins` list |


| Item | Status | Notes |
|------|--------|-------|
| `Dockerfile` | DONE | Multi-stage, Temurin 25 JRE Alpine, layered, health check on management port |
| `README.md` | DONE | |
| `LICENSE` | NOT STARTED | Apache-2.0 |

## Summary

| Category | Done | Not Started | Total |
|----------|------|-------------|-------|
| Build & Infrastructure | 13 | 0 | 13 |
| Config classes | 3 | 0 | 3 |
| Domain entities | 9 | 0 | 9 |
| Repositories | 8 | 0 | 8 |
| Services | 5 | 3 | 8 |
| REST controllers | 0 | 5 | 5 |
| Web controllers | 0 | 3 | 3 |
| Templates | 0 | 13 | 13 |
| Static assets | 1 | 3 | 4 |
| Tests | 4 | 7 | 11 |
| Deployment | 0 | 3 | 3 |
| **Total** | **43** | **37** | **80** |

### Requirements from Legal and Usage Guidance and Deployment — NOT STARTED

Source: `docs/legal-and-usage.md`, `docs/deployment.md`.

| Item | Status | Notes |
|------|--------|-------|
| Random verification token for QR + public verify | DONE | `/d/{token}`; document code and unissued documents do not resolve |
| Verify page shows document content + original PDF | DONE | Fields, signers, revocation, fresh signature check, inline PDF, PDF upload check, CRL, CA |
| Document revocation (`REVOKED`, reason, timestamp, API, audit) | DONE | API and admin page |
| Institutional signer + unattended signing API | DONE | Created on the admin page or by provisioning |
| TOTP second factor on sign action | DONE | RFC 6238, secret encrypted by Transit key `totp-secrets`, replay refused, lockout after 5 failures |
| Signer onboarding: identity-check record, consent statement, term of office | DONE | `portal_accounts` identity check (recorded on the admin page or by provisioning), consent per position at activation, term enforced at signing |
| Portal login: Google Workspace OIDC, domain allow-list, registered accounts only, `sub` binding | DONE | `PortalAccountService.admit` |
| Email notices (activation invitation, document waiting) | DONE | `mail_outbox` + poller with retries; FAILED rows retried from the admin page |
| Signer type `PERSONAL` / `INSTITUTIONAL` with per-type columns and check constraint | DONE | Type immutable via trigger |
| Required config, no defaults (`TawqiProperties`, `application.yml`) | DONE | Validated record; startup fails naming the property |
| Institution identity in config (name, code, certificate O=) | DONE | Certificates via `sign-verbatim` with Tawqi-built subject |
| Host-based routing: verify host serves only public verification | DONE | `HostRoutingFilter`; unknown host 421 + log |
| `init-pki.sh` per institution (issuing CA, Transit path, policy, AppRole) | DONE | `institution.sh`; isolation tested |
| Offline root CA: generate outside production OpenBao, import intermediates only | DONE | `root-ca.sh` against the offline OpenBao |
| API contract from `docs/developer-guide/`: verification fields, `externalReference` idempotency, `signaturePlacement`, `callbackUrl` | DONE | Placement per signer; deviations listed in the guide |
| `POST /documents/sign-now`, `POST /documents/{id}/revoke`, `GET /documents/{id}/signed.pdf` | DONE | |
| HMAC-signed webhooks, per-application secret; failed deliveries on admin page | DONE | Retry from the admin page |
| API key scope: document types, signers or institutional key | DONE | `api_clients`; key stored as SHA-256; webhook secret encrypted by Transit. Managed on the admin page |
| Admin pages, ending a signer revokes its certificate (CRL) | DONE | `AdminService`, `AdminQueryService`; self-actions allowed and audited as `SELF_ACTION` |

## Next Implementation Phase

Phase 6 (PDF signing) landed in `839ec72`. Next:

1. Required configuration with no defaults, and institution identity in config (`docs/deployment.md`) — needed before a second installation
2. REST API (phase 7), including the unattended institutional signing endpoint
3. Requirements from `docs/legal-and-usage.md` and `docs/deployment.md`
4. Thymeleaf pages (phase 8): sign host (portal, admin, onboarding) and verify host (public page)

The user manual draft (`docs/manual/`) describes the onboarding and signing procedures the UI must support; the developer guide (`docs/developer-guide/`) is the API contract for SPMB, SMILE/SILINCAH and the kiosk.
