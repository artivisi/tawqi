# Tawqi Implementation Progress

Tracks planned features from CLAUDE.md against current implementation state.

## Bootstrap Priority (from CLAUDE.md)

| # | Phase | Status |
|---|-------|--------|
| 1 | Maven project scaffold | DONE |
| 2 | Docker compose (PG + Vault) | DONE |
| 3 | Spring Boot application + config | DONE |
| 4 | Database schema (Flyway V001) | DONE |
| 5 | Vault config (init-pki.sh) | DONE |
| 6 | PDF signing service | DONE |
| 7 | REST API | NOT STARTED |
| 8 | Thymeleaf pages | NOT STARTED |
| 9 | Functional tests | NOT STARTED |
| 10 | Dockerfile | NOT STARTED |

## Detailed Breakdown

### Build & Infrastructure — DONE

| Item | Status | Notes |
|------|--------|-------|
| `pom.xml` | DONE | Boot 4.0.2, Cloud 2025.1.0, all deps |
| Maven wrapper | DONE | v3.9.9 |
| `.gitignore` | DONE | |
| `docker/docker-compose.yml` | DONE | PG 17 + Vault OSS |
| `docker/vault/vault-dev.hcl` | DONE | |
| `docker/vault/root-ca.sh`, `institution.sh`, `dev-init.sh` | DONE | Offline root; per-institution issuing CA, Transit, policy, AppRole |
| `TawqiApplication.java` | DONE | |
| `SecurityConfig.java` | DONE | Permit-all stub for dev |
| `application.yml` | DONE | Shared settings only; installation settings required per profile |
| `application-dev.yml` | DONE | Localhost PG/Vault, debug logging |
| `application-prod.yml` | DONE | Env var placeholders, APPROLE auth |
| `V001__initial_schema.sql` | DONE | 8 tables, indexes, constraints, audit columns, sequence |
| `V003__signer_types_and_document_verification.sql` | DONE | document_types, signer type + check constraints, allow-list, verification fields, REVOKED, per-signer placement |
| Test infrastructure | DONE | TawqiTestConfig: PG + Vault bootstrapped by `dev-init.sh`, app runs under the institution AppRole |

### Configuration Classes — DONE

| Item | Status | Notes |
|------|--------|-------|
| `VaultConfig.java` | DONE | Vault auto-config, lease renewal, PKI/Transit client |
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
| `SignerCertificate.java` | DONE | Link to Vault Transit key |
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
| `VaultPkiService.java` | DONE | Vault PKI: issue certs, Transit signing, CRL |
| `QrCodeService.java` | DONE | ZXing QR generation + embedding |
| `VerificationService.java` | DONE | Every signature: CMS validity, issued by installation CA, last covers whole file. Certificate revocation status not checked yet |
| `BatchService.java` | NOT STARTED | Bulk signing, @Async + virtual threads |
| `TemplateService.java` | NOT STARTED | PDF template + data merge |
| `WebhookService.java` | NOT STARTED | Callback dispatch, 3 retries, 10s timeout |

### REST API Controllers — NOT STARTED

| Endpoint | Method | Controller | Auth | Status |
|----------|--------|------------|------|--------|
| `/api/v1/documents` | POST | DocumentController | API key | NOT STARTED |
| `/api/v1/sign/{docId}` | POST | SigningController | Signer | NOT STARTED |
| `/api/v1/reject/{docId}` | POST | SigningController | Signer | NOT STARTED |
| `/api/v1/pending/{signerId}` | GET | DocumentController | Signer | NOT STARTED |
| `/api/v1/batch/template-sign` | POST | BatchController | Signer | NOT STARTED |
| `/api/v1/batch/sign` | POST | BatchController | Signer | NOT STARTED |
| `/api/v1/batch/{batchId}/status` | GET | BatchController | API key | NOT STARTED |
| `/api/v1/batch/{batchId}/progress` | SSE | BatchController | API key | NOT STARTED |
| `/api/v1/batch/{batchId}/download` | GET | BatchController | API key | NOT STARTED |
| `/api/v1/verify` | POST | VerificationController | Public | NOT STARTED |
| `/api/v1/verify/{docId}` | GET | VerificationController | Public | NOT STARTED |
| `/api/v1/templates` | POST | TemplateController | Admin | NOT STARTED |
| `/api/v1/templates` | GET | TemplateController | API key | NOT STARTED |

### Web Controllers (Thymeleaf) — NOT STARTED

| Item | Status | Notes |
|------|--------|-------|
| `PortalController.java` | NOT STARTED | Signer dashboard, creator UI, HTMX fragments |
| `AdminController.java` | NOT STARTED | PKI admin panel |
| `VerifyController.java` | NOT STARTED | Public verification page |

### Thymeleaf Templates — NOT STARTED

| Template | Status |
|----------|--------|
| `layout/default.html` | NOT STARTED |
| `portal/dashboard.html` | NOT STARTED |
| `portal/pending.html` | NOT STARTED |
| `portal/sign.html` | NOT STARTED |
| `portal/upload.html` | NOT STARTED |
| `portal/history.html` | NOT STARTED |
| `admin/certificates.html` | NOT STARTED |
| `admin/audit.html` | NOT STARTED |
| `admin/health.html` | NOT STARTED |
| `verify/index.html` | NOT STARTED |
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
| `TawqiTestConfig.java` | DONE | PG + Vault via `docker/vault` scripts, AppRole auth |
| `config/RequiredConfigurationTest.java` | DONE | Every installation property required |
| `signing/SigningServiceTest.java` | DONE | Sequential signing + QR decode, tamper detection, allow-list, idempotency, sign-now + audit, reject, revoke |
| `signing/BatchSigningTest.java` | NOT STARTED | Template + CSV → bulk sign → ZIP |
| `signing/RejectFlowTest.java` | DONE | Covered in `SigningServiceTest.rejectAndRevoke` |
| `verification/PdfVerificationTest.java` | NOT STARTED | Upload signed PDF → validate |
| `verification/QrVerificationTest.java` | NOT STARTED | QR URL → verification result |
| `pki/VaultPkiTest.java` | DONE | Issue cert, revoke, CRL check |
| `api/DocumentApiTest.java` | NOT STARTED | REST API contract tests |
| `api/TemplateApiTest.java` | NOT STARTED | Template CRUD |

### Deployment — NOT STARTED

| Item | Status | Notes |
|------|--------|-------|
| `docker/Dockerfile` | NOT STARTED | Multi-stage build, Eclipse Temurin base |
| `README.md` | NOT STARTED | |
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
| Random verification token for QR + public verify | PARTIAL | Token stored and encoded in QR; public endpoint/page not built |
| Verify page shows document content + original PDF | NOT STARTED | |
| Document revocation (`REVOKED`, reason, timestamp, API, audit) | PARTIAL | Schema, service, audit, event done; API pending |
| Institutional signer + unattended signing API | PARTIAL | Service with allow-list and audit done; API pending |
| TOTP second factor on sign action | NOT STARTED | |
| Signer onboarding: identity-check record, consent statement, term of office | NOT STARTED | Procedure in `docs/manual/01-admin.md` |
| Signer type `PERSONAL` / `INSTITUTIONAL` with per-type columns and check constraint | DONE | Type immutable via trigger |
| Required config, no defaults (`TawqiProperties`, `application.yml`) | DONE | Validated record; startup fails naming the property |
| Institution identity in config (name, code, certificate O=) | DONE | Certificates via `sign-verbatim` with Tawqi-built subject |
| Host-based routing: verify host serves only public verification | NOT STARTED | |
| `init-pki.sh` per institution (issuing CA, Transit path, policy, AppRole) | DONE | `institution.sh`; isolation tested |
| Offline root CA: generate outside production Vault, import intermediates only | DONE | `root-ca.sh` against the offline Vault |
| API contract from `docs/developer-guide/`: verification fields, `externalReference` idempotency, `signaturePlacement`, `callbackUrl` | NOT STARTED | Supersedes CLAUDE.md endpoint table |
| `POST /documents/sign-now`, `POST /documents/{id}/revoke`, `GET /documents/{id}/signed.pdf` | NOT STARTED | |
| HMAC-signed webhooks, per-application secret; failed deliveries on admin page | NOT STARTED | |
| API key scope: document types, signers or institutional key | NOT STARTED | |

## Next Implementation Phase

Phase 6 (PDF signing) landed in `839ec72`. Next:

1. Required configuration with no defaults, and institution identity in config (`docs/deployment.md`) — needed before a second installation
2. REST API (phase 7), including the unattended institutional signing endpoint
3. Requirements from `docs/legal-and-usage.md` and `docs/deployment.md`
4. Thymeleaf pages (phase 8): sign host (portal, admin, onboarding) and verify host (public page)

The user manual draft (`docs/manual/`) describes the onboarding and signing procedures the UI must support; the developer guide (`docs/developer-guide/`) is the API contract for SPMB, SMILE/SILINCAH and the kiosk.
