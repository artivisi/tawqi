# Developer Guide (draft)

For developers of applications that send documents to Tawqi for signing. This guide is the integration contract; "Implementation status" at the end lists what is built and where the implementation refines it. Officials' and admins' procedures are in the user manual, `docs/manual/`.

| Integration | Institution(s) | Pattern | Guide |
|---|---|---|---|
| SPMB: acceptance letters | Universitas Tazkia (`aplikasi-spmb`), STMIK Tazkia (`stmik/spmb`, not yet under version control) | Official signs, usually in batches | [spmb.md](spmb.md) |
| SMILE / SILINCAH: announcements, cover letters, internal memos | Universitas Tazkia (SMILE), STMIK Tazkia (SILINCAH) | Official signs | [smile-silincah.md](smile-silincah.md) |
| Self-service document kiosk | STMIK Tazkia | Unattended, institutional key | [kiosk.md](kiosk.md) |

## Installations

Each institution has its own Tawqi installation (`docs/deployment.md`). An application integrates with the installation of the institution that issues the document:

| Institution | API base URL | Verification URL in QR codes |
|---|---|---|
| Universitas Tazkia | `https://sign.tazkia.ac.id/api/v1/` | `https://verify.tazkia.ac.id/d/<token>` |
| STMIK Tazkia | `https://sign.stmik.tazkia.ac.id/api/v1/` | `https://verify.stmik.tazkia.ac.id/d/<token>` |

Base URLs are configuration in the client application, required, with no default. A client that starts without one must fail at startup.

## Two signing patterns

Pattern A uses personal signers, pattern B institutional signers; see `docs/signer-types.md`.

### A. Official signs (asynchronous)

The application generates the PDF; an official reviews and signs it in the Tawqi portal.

1. Application submits the PDF with its signers and verification fields (`POST /documents`). Tawqi returns the document ID with status `PENDING`.
2. Tawqi emails the official whose turn it is a link to `https://<sign-host>/dokumen/<document id>` (for `SEQUENTIAL`, the next official after each signature; for `ANY_ORDER`, every official at submission). The official signs or rejects in the portal after a Google login and a TOTP code (`docs/manual/02-penanda-tangan.md`). The application sends no notice of its own.
3. Tawqi calls the application's webhook with the outcome.
4. Application downloads the signed PDF (`GET /documents/{id}/signed.pdf`) and makes it available to its user.

Until step 4 succeeds, the application shows the document as "waiting for signature" and does not hand out the unsigned PDF as the final document.

### Activating officials from the application

Officials activate their signature in the portal once per position. An application can link to `https://<sign-host>/aktivasi?client=<api-client-name>` from its own pages, e.g. a "Setup tanda tangan Tawqi" button shown to users who are registered signers. The link carries no identity: the official signs in to Tawqi with Google. After activation the portal offers a link back to the application; that URL is set per API client at provisioning (`portal-return-urls`), never taken from the request. Until an official has activated, `POST /documents` naming the position returns `403` with a detail naming the signer; the same holds for a position with no holder in term that day.

### Change of official

The request is bound at submission to the official holding the position that day. When that official's term ends, or the admin ends the appointment early, documents still waiting for them are rejected: the webhook carries `REJECTED` with `rejectionKind` `HOLDER_ENDED` (ended early by the admin) or `TERM_ENDED` (term over). Neither is the official's decision: resubmit with a new `externalReference`, and the document goes to the next holder of the same position code. `SIGNER_REJECTED` is the official's own refusal.

The name and NIP/NIDN printed in the document come from the application. Read them from `GET /positions/{code}` when building the PDF, so they match the holder Tawqi binds the request to.

The holder's name, the NIP/NIDN and the position title can change during a term (admin manual §1.5, §1.6): a degree conferred, a typing error corrected, a position renamed by statute. The position code never changes. A name or title change revokes the holder's certificate and the holder activates again: until then `GET /positions/{code}` returns `activated: false`, new submissions return `403`, and documents already waiting stay `PENDING` (no webhook) and are signed after the new activation. Read `GET /positions/{code}` for each document, not once per session. When a position's duties are split or merged, the institution creates new positions with new codes; the old code then has no holder in term (`409`).

### B. Unattended institutional signing (synchronous)

The application signs with an institutional key at request time, with no official in the loop (`POST /documents/sign-now`). The response is the signed PDF. Allowed only for the document types the institution's SK lists for that key; requests for other types are refused. Used by the kiosk.

## Authentication

- One API key per application per installation, issued by the Tawqi admin (`docs/manual/01-admin.md`, section 3.2), sent in `X-API-Key`.
- The key is bound to what the application may do: which document types, which signers or institutional key. A request outside that scope gets `403`.
- Store the key in the application's secret configuration, never in the repository. Rotate on suspected leak.

## Request contract

### Submit for signing — `POST /documents`

`multipart/form-data`: the PDF in `file`, and a JSON part `metadata`:

```json
{
  "externalReference": "silincah:surat:8f2c...",
  "documentType": "SURAT_PENGANTAR_MAGANG",
  "title": "Surat Pengantar Magang — PT Contoh",
  "subject": { "name": "Aisyah", "identifier": "2021110001", "identifierLabel": "NIM" },
  "issueDate": "2026-11-26",
  "signers": [
    { "username": "kaprodi.si",
      "signaturePlacement": { "page": -1, "x": 380, "y": 90, "width": 160, "height": 70 } }
  ],
  "workflow": "SINGLE",
  "callbackUrl": "https://silincah.stmik.tazkia.ac.id/api/tawqi/callback"
}
```

| Field | Required | Notes |
|---|---|---|
| `externalReference` | Yes | The application's own ID, prefixed with the application name. Unique per installation: a resubmission with the same value returns the existing document instead of creating a duplicate, so retries are safe |
| `documentType` | Yes | Must be a type the API key is allowed for |
| `subject` | Yes | Shown on the public verify page so a verifier can match the paper. Use the person the document is about |
| `issueDate` | Yes | Shown on the verify page |
| `subject.identifier`, `subject.identifierLabel` | Together or not at all | E.g. `"2021110001"` / `"NIM"`. Omit both for a unit subject such as an announcement |
| `signers` | Yes | Position codes (or institutional key codes), each with its own `signaturePlacement`; order is the signing order for `SEQUENTIAL` and has no effect for `ANY_ORDER`. A position code stays the same when the official holding it changes |
| `signers[].acting` | No | `true`: the Plh (Pelaksana Harian) of the position signs, titled "Plh. <title>"; `false`: the definitive holder. Required when a definitive holder and a Plh are both in term (`400` on `signers[n].acting` otherwise); with one holder in term, omit it. A Plh may overlap the definitive holder's term |
| `signers[].signaturePlacement` | Yes | Box for that signer's visible signature, in PDF points from the bottom-left; `page` is 1-based, or negative from the end (`-1` = last page). The box must fit the page. The verification QR code is drawn only in the box of the first signature applied (for `ANY_ORDER`, whoever signs first); later boxes carry name, position, institution and document code. The application reserves each box in its layout |
| `workflow` | Yes | `SINGLE` (exactly one signer), `SEQUENTIAL` (two or more, in the order of `signers`) or `ANY_ORDER` (two or more, all asked at submission, signing in any order). The document is `SIGNED`, and the webhook sent, after the last signature; one rejection ends it as `REJECTED` |
| `callbackUrl` | Yes | Webhook target, must be HTTPS |

No field has a default. A missing or invalid field returns `400` naming the field; an unknown field is also `400`. The `metadata` part must be sent with `Content-Type: application/json`, the `file` part as an unencrypted PDF.

Response: `201` with the document (shape as `GET /documents/{id}`) and `Location`. A resubmission with the same `externalReference` and identical content returns `200` with the existing document.

### Batch submit — `POST /batches`

Same metadata per document, many documents in one call, signed by the official in one action with one TOTP code. Use for letters issued in bulk (e.g. all accepted applicants of one admission wave). Progress: `GET /batches/{id}`.

### Sign now (institutional) — `POST /documents/sign-now`

Same metadata minus `signers`, `workflow`, `callbackUrl`, plus:

```json
{
  "institutionalKey": "stmik-layanan-akademik-mandiri",
  "requestedBy": { "user": "2021110001", "unit": "kiosk-01" },
  "signaturePlacement": { "page": -1, "x": 380, "y": 90, "width": 160, "height": 70 }
}
```

`requestedBy.user` (required) is the end user, e.g. the student's NIM; `requestedBy.unit` (optional) is the terminal, e.g. the kiosk unit. Both go to the audit log.

Response: `201`, body `application/pdf` (the signed PDF), with headers `X-Tawqi-Document-Id`, `X-Tawqi-Document-Code`, `X-Tawqi-Verification-Url` and `Location: /api/v1/documents/{id}`. A repeat with the same `externalReference` and identical content returns `200` with the same signed PDF. Any failure returns an error; Tawqi never returns an unsigned PDF.

### Other calls

| Call | Purpose |
|---|---|
| `GET /documents/{id}` | `id`, `documentCode`, `externalReference`, `documentType`, `title`, `status`, `verificationToken`, `verificationUrl`, `signers[]` (`username`, `name`, `nip`, `nidn`, `role`, `order`, `status`, `signedAt`, `rejectionKind`, `rejectionReason`), `createdAt`, `signedAt`, `revokedAt`, `revocationReason`. `name` and `role`: as signed once the signer has signed (they stay when the holder or position is renamed later), current before that. `nip`, `nidn`: the holder bound to the request, current values; `nip` and `nidn` are null for an institutional key, `nidn` also for a holder who is not a lecturer. Use to poll if a webhook was missed |
| `GET /positions` | Every position granted to the API key, each as in `GET /positions/{code}`, sorted by `code`; `holder` is `null` for a position with no holder in term today. Use it to find the positions a signed-in user holds, by `holder.email` |
| `GET /positions/{code}` | `code`, `title`, `holder` (`name`, `email`, `nip`, `nidn`, `termStart`, `termEnd`, `activated`): the definitive holder in term today; `actingHolder` (same fields): the Plh in term today, or `null`. `email`: the holder's institutional Google account as named in the SK, the account the holder signs in to Tawqi with. `404` for a position not granted to the API key, `409` when no holder is in term today (a submission would be refused). `activated: false`: the holder has not activated, and a submission returns `403`. NIP is internal to the institution: print it only on documents that carry it |
| `GET /documents/{id}/signed.pdf` | Signed PDF, after status `SIGNED` |
| `POST /documents/{id}/revoke` | Body `{"reason": "..."}`. Revoke a `SIGNED` document when the application cancels or reissues it. The verify page then shows it as revoked; `signed.pdf` stays available |

An application sees only the documents it submitted; any other ID returns `404`.

## Webhooks

- Sent to the document's `callbackUrl` on `SIGNED`, `REJECTED`, `REVOKED`, for documents submitted with `POST /documents`. `sign-now` documents have no callback.
- `POST`, `Content-Type: application/json`, body:

  ```json
  { "documentId": "…", "externalReference": "silincah:surat:8f2c…", "documentCode": "STMIK-2026-00123",
    "status": "REJECTED", "timestamp": "2026-11-26T03:12:45.120Z", "reason": "Tanggal salah",
    "rejectionKind": "SIGNER_REJECTED" }
  ```

  `reason` is present for `REJECTED` and `REVOKED`. `rejectionKind` is present for `REJECTED` only: `SIGNER_REJECTED` (the official refused; show the reason), `HOLDER_ENDED` or `TERM_ENDED` (the holder left before signing; resubmit). Branch on `rejectionKind`, not on the text of `reason`.
- Headers: `X-Tawqi-Signature: sha256=<hex HMAC-SHA256 of the raw body, keyed with the webhook secret>`, `X-Tawqi-Event` (the status), `X-Tawqi-Delivery` (delivery ID, the same on every retry: use it to drop duplicates). The webhook secret is issued once, with the API key. Reject unsigned or mismatched calls; compare in constant time.
- Any `2xx` is success. Otherwise Tawqi retries 3 times, 30, 60 and 90 seconds apart, with a 10-second timeout per call and no redirects, then marks the delivery failed and shows it on the admin page. Retries send byte-identical bodies. The application must also reconcile by polling `GET /documents/{id}` for documents left `PENDING` longer than expected.
- Handlers must be idempotent: the same event can arrive more than once.

Tawqi does not publish to Kafka or any other message broker, including for applications that use Kafka elsewhere (SMILE, `aplikasi-spmb`). Webhooks plus polling cover status delivery; see `docs/deployment.md`.

## Errors

Errors use RFC 7807 Problem Details. The application shows the error to its user or operator and logs it. It does not retry silently in the background, queue a document for later signing without telling the user, or issue the document unsigned.

| Status | Meaning |
|---|---|
| `400` | Invalid, missing or unknown field; `detail` describes it and the `field` property names it, e.g. `signers[0].signaturePlacement` |
| `401` | Missing, unknown or revoked API key |
| `403` | Document type or signer outside the key's scope, signer not allowed the document type, signer without an active certificate or outside the term of office |
| `404` | Unknown document, or one submitted by another application |
| `409` | `externalReference` exists with different content or belongs to another application; action not valid in the document's status (e.g. `signed.pdf` before `SIGNED`, revoking a document that is not `SIGNED`) |
| `421` | Request to a host name that is neither the installation's sign nor verify host |
| `503` | OpenBao or storage unavailable; nothing was signed |

## Admin API

For a tool acting as one admin, e.g. a coding agent that reads a folder of appointment SKs and appoints the holders. Separate from the application contract above: application API keys are refused here, and an admin token is refused on the application endpoints.

- **Credential:** a personal admin token, issued by an admin on Sistem & integrasi > Token API admin (`/admin/token-api`), shown once, valid for at most `tawqi.portal.admin-token-max-hours`. Sent as `Authorization: Bearer tqa_...`. It stops working when it expires, when any admin revokes it, or when its owner loses the admin role (checked on every request).
- **Application credential:** an API client provisioned with `holder-admin: true` (provision file `api-clients`), for a client application that pushes position holders without a person's token. Its API key (`tq_...`) is sent as `Authorization: Bearer tq_...`. It has no owner and no expiry; it stops working when the client is revoked, and is replaced by issuing new credentials for the client. It reaches only `GET /positions`, `GET /holders/{id}`, `POST /appointments`, `POST /appointments/check`, `POST /holders/{id}/end` and `POST /holders/{id}/identifiers`; every other admin endpoint answers 403. Audit entries name the actor `client:<name>`. The same key still works on the application endpoints within the client's scopes; an API client without `holder-admin` is refused on the admin API.
- **Audit:** every change is recorded exactly as from the admin pages, with the token's owner as actor, and once more against the token (`AdminApiToken` / `USED`, with `action`, `entityId` and `channel: api`).
- **Scope:** positions and appointments only. Activation stays with the official (Google login, authenticator, consent). The API cannot activate, reset an authenticator, grant the admin role, or revoke a certificate on its own; ending a holding revokes its certificate.

| Call | Purpose |
|---|---|
| `GET /admin/positions` | Every position: `code`, `title`, `documentTypes`, `applications`, `ended`, `holders` (each with `id`, `email`, `displayName`, `nip`, `nidn`, `skNumber`, `skDate`, `skSha256`, `termStart`, `termEnd`, `acting`, `status`: `PENDING_ACTIVATION`, `ACTIVE` or `ENDED`) |
| `POST /admin/positions` | JSON `{code, title, documentTypes, applications}`; `201` with the position. Codes are never reused |
| `POST /admin/appointments/check` | Multipart: `metadata` (JSON below) and `skFile` (the SK PDF). Runs every check of an appointment and writes nothing. `200` with `outcome`: `APPOINT` (would appoint and email the activation invitation; `accountExists` says whether the person already has an account) or `ALREADY_APPOINTED` (this SK already appointed `holder`) |
| `POST /admin/appointments` | Same input. `201` with the holder: account created on first appointment, SK stored, activation invitation queued. `200` with the existing holder when this SK (same SHA-256) already appointed it to the position, so a rerun over the same folder is safe |
| `GET /admin/holders/{id}` | The holder and its status |
| `POST /admin/holders/{id}/identifiers` | JSON `{nip, nidn, reason}`; NIP/NIDN correction. Not in the certificate: no new activation |
| `POST /admin/holders/{id}/end` | JSON `{reason}`; ends the appointment early, as on the admin pages: the certificate is revoked and documents waiting for the holder are rejected with `HOLDER_ENDED` (webhook as usual). `409` when already ended |

Appointment `metadata`: `position` (code), `email`, `displayName` (as in the SK, with degrees; it becomes the certificate CN), `nip`, `nidn` (10 digits, or null), `skNumber`, `skDate`, `termStart`, `termEnd` (ISO dates), `emailNamedInSk` (`true` only when the email is printed in the SK). Refusals are RFC 7807 problems: `400` with `field` (e.g. `position`, `email`, `nidn`, `emailNamedInSk`, `term`), `409` when the term overlaps another holder of the position.

`acting` in the `POST /admin/appointments` metadata (required): `true` appoints a Plh (Pelaksana Harian), who stands in for the definitive holder. Its term may overlap the definitive holder's, but not another Plh's. The certificate title and the visible signature read "Plh. <position title>", and the Plh activates like any holder.

**Signer management setting.** `tawqi.portal.signer-management` (`TAWQI_PORTAL_SIGNER_MANAGEMENT`, required) is `local` or `external` per installation. With `external`, holders come only from the client application through the admin API: on the admin pages, appointing, ending, renaming and correcting identifiers of a holder ask for an emergency reason, and each such change is audited as `MANUAL_OVERRIDE` (actor, change, holder or position, reason). `GET /admin/manual-overrides?since=<ISO-8601 instant>` lists them oldest first (`at`, `actor`, `change`: `appoint`, `end`, `rename` or `identifiers`; `entityType`, `entityId`, `reason`) so the client application can reconcile with `GET /admin/positions`. The admin API itself is not locked. Creating positions, document types and API clients stays in Tawqi.

Agent workflow: `GET /admin/positions`; for each SK, read the fields and `POST /admin/appointments/check`; show the admin one table (file, position, name, email, NIP, NIDN, term, outcome or refusal); after approval, `POST /admin/appointments` for each and report the holder ids. Officials then receive the invitation email and activate.

## Verification

Documents signed by Tawqi carry Tawqi's QR code, which points to the installation's verify host. An application must not add a second verification QR code of its own to a Tawqi-signed document: two codes on one document, pointing to two pages that can disagree, defeat the purpose. Existing in-app verification pages (e.g. SILINCAH's transcript verification) stay for documents that do not go through Tawqi.

## Testing

Each installation has a staging instance with its own OpenBao and test certificates. Integrate against staging; staging signatures are not valid documents of the institution. For automated tests in your own CI, use the sandbox below.

## Sandbox for client CI

The published image (`ghcr.io/artivisi/tawqi`) runs as a sandbox with `SPRING_PROFILES_ACTIVE=sandbox`: Tawqi sets up its own dev-mode OpenBao and loads a **pack** (a YAML file you mount) on first start, so a client application's integration tests start a real Tawqi with `docker compose up`, with invented officials, no secrets and no Google account. Nothing in the image signs without the official's login and authenticator code: a test signs through the portal, the same path an official uses.

The sandbox refuses to start together with the `prod` profile. Never point it at real data.

### Start and reset

Copy `docker/sandbox/compose.yml` and your pack (as `pack.yml`) next to each other:

```bash
echo "127.0.0.1 sign.localhost verify.localhost oidc.localhost" | sudo tee -a /etc/hosts   # CI runner, once
TAWQI_IMAGE_TAG=<release tag> docker compose up -d --wait
docker compose down -v     # reset; the pack is loaded again on the next up
```

| | |
|---|---|
| Services | Tawqi, PostgreSQL 17, OpenBao (dev mode), a mock OIDC provider (`ghcr.io/navikt/mock-oauth2-server`), Mailpit (optional: activation and signature notices; no flow waits on mail) |
| Hosts | Tawqi routes by `Host`: API and portal on `http://sign.localhost:8080`, verify pages on `http://verify.localhost:8080`. Chromium resolves `*.localhost` itself; an HTTP client needs the `/etc/hosts` line (or sends the `Host` header) |
| Ready | `GET http://localhost:8081/actuator/health/readiness` (the compose healthcheck uses it; `--wait` blocks until it is up) |
| Measured | Cold start: 8 s from `up` to ready, Tawqi itself 3 s, with the example pack (Docker Desktop, 8 GiB VM, images already pulled). Memory: Tawqi 413 MiB, mock OIDC 102 MiB, PostgreSQL 41 MiB, OpenBao 27 MiB, Mailpit 9 MiB |
| Data | The pack loads once, only into an empty database. A restart of the same stack keeps the data; a database with other data, an OpenBao that is empty while the database is not (or half set up) is refused with the reason in the log. Reset both with `down -v` |
| Differences from an installation | Root token instead of the AppRole policy; CA keys RSA 2048; no TLS (`http://` callbacks are accepted, `tawqi.webhook.allow-http-callbacks`); login through the mock provider with no domain claim (`tawqi.portal.sso.domain-claim: none`); webhook retry delay 2 s |

Settings that depend on your pack, set in the compose file: `TAWQI_SANDBOX_PACK` (path of the pack in the container) and `TAWQI_PORTAL_ALLOWED_EMAIL_DOMAINS` (the domains of the holders' emails, exact match). Everything else has a sandbox value in `application-sandbox.yml` and can be replaced from the environment.

### The pack

`docker/sandbox/pack.example.yml` is a complete example: one client, two document types, three positions, an admin and a token. Every top-level list must be present (an empty list is allowed). The tests of this repository load `src/test/resources/demo/stmik/seed.yml`, a larger pack that also seeds letters in every status.

| Section | Entries |
|---|---|
| `document-types` | `code`, `name` |
| `signers` | `username` = the position code your application sends; `type: PERSONAL`, `position` (title), `document-types` (what the position may sign) and `holders`. A holder: `display-name`, `nip`, `nidn` (optional), `email`, `appointment-sk-number`, `appointment-sk-date`, `term-start`, `term-end`, `activated`, and for an activated holder `totp-secret` (base32). An activated holder with `totp-secret` is enrolled and has a certificate; `activated: false` leaves the holding pending (a submission naming it returns `403`); a holder with `ended-reason` is ended after seeding. `type: INSTITUTIONAL` entries (unattended keys) take `display-name`, `unit-name`, `authorising-sk-number`, `authorising-sk-date`, `accountable-position` instead |
| `admins` | Emails granted the admin role |
| `admin-tokens` | `email` (an admin above), `label`, `token`: a fixed admin API token, `tqa_` and 43 base64url characters |
| `api-clients` | `name`, `document-types`, `signers` (position codes it may address), `api-key` (`tq_` and 43 base64url characters), `webhook-secret` (43 base64url characters): fixed, so your tests know them |
| `documents` | Optional letters submitted and driven to an outcome at seeding (see the STMIK pack); `[]` for none |

A person holding two positions appears under both with the same `email`; give both the same `totp-secret` (one authenticator per person), or activate only one.

### Signing and rejecting as an official

Through the portal, as in `docs/manual/02-penanda-tangan.md`:

1. Open `http://sign.localhost:8080/dokumen/{documentId}`. Signed out, it redirects to `/masuk`; click `[data-tawqi=login]`.
2. The mock provider shows a form: fill `input[name=username]` with any subject (keep it stable per person) and `textarea[name=claims]` with `{"email": "<the holder's email>", "email_verified": true}`; submit. It returns to the document.
3. Sign: check `[data-tawqi=sign-confirm]`, fill `[data-tawqi=sign-code]` with the TOTP code, click `[data-tawqi=sign-submit]`. Or reject: fill `[data-tawqi=reject-reason]`, click `[data-tawqi=reject-submit]`.
4. The page then shows `[data-status=signed]` or `[data-status=rejected]`: wait for that marker. A refused code shows `[data-error=TOTP_WRONG]`, `[data-error=TOTP_LOCKED]` or `[data-error=NOT_CONFIRMED]`.

TOTP is RFC 6238 (HMAC-SHA1, 6 digits, 30 s) from the holder's `totp-secret`. A code is accepted once and only for a later time step than the holder's last accepted code (one signature per holder per 30 s step; the window is one step each way). A test that signs several documents as the same holder uses the previous, the current and the next step in that order, or waits for the next step.

Activating an appointed holder (for example the successor appointed with `POST /admin/appointments`) goes through the portal too, as the official does:

1. Log in as in the first steps above, with the holder's email, then open `http://sign.localhost:8080/aktivasi`.
2. Read the authenticator key from `[data-tawqi=totp-secret]`. It is shown in groups of four characters separated by spaces; remove the spaces. It is the base32 secret for the TOTP code.
3. Fill `[data-tawqi=activate-code]` with the current code, check `[data-tawqi=activate-consent]`, click `[data-tawqi=activate-submit]`. The page shows `[data-status=activated]`, and the holder's status in `GET /admin/positions` becomes `ACTIVE`.
4. The activation uses up that code: the next signing as this holder needs a code of a later 30-second step (the code of the next step is accepted), as in the limit above.

Ending an appointment while a document waits (to get `HOLDER_ENDED`): `POST /api/v1/admin/holders/{id}/end` with the pack's admin token (Admin API above); find the holder id with `GET /api/v1/admin/positions`.

| Hook | Page |
|---|---|
| `[data-tawqi=login]` | `/masuk`, the login button |
| `[data-tawqi=sign-form]`, `sign-confirm`, `sign-code`, `sign-submit` | document page, signing form (only when it is the holder's turn) |
| `[data-tawqi=reject-form]`, `reject-reason`, `reject-submit` | document page, rejection form |
| `[data-status=signed]`, `[data-status=rejected]`, `[data-error=...]` | document page, result after the action |
| `[data-tawqi=activate-form]`, `totp-secret`, `activate-code`, `activate-consent`, `activate-submit` | `/aktivasi`, activation of an appointed holder (below) |
| `[data-status=activated]`, `[data-error=...]` (`WRONG_CODE`, `LOCKED`, `CONSENT_REQUIRED`) | `/aktivasi`, result after the action |

What the client API returns for the usual refusals is the same as on an installation: a position whose holder has not activated, or a document type not granted to the key (an unknown type looks the same), is `403`; `externalReference` repeated returns the existing document.

## Differences from the API table in CLAUDE.md

This contract supersedes the endpoint table in CLAUDE.md where they differ: verification fields, `externalReference`, `callbackUrl` and `signaturePlacement` on submission; `sign-now`, `revoke`, and `signed.pdf` endpoints; HMAC-signed webhooks. Tracked in `PROGRESS.md`.

## Implementation status

| Endpoint / feature | Status |
|---|---|
| `POST /documents`, `GET /documents/{id}`, `GET /documents/{id}/signed.pdf`, `POST /documents/{id}/revoke` | Built |
| `POST /documents/sign-now` | Built. Measured 16 ms median, 25 ms max for a 2-page PDF with HashiCorp Vault 2.2.2 on the same host, before the switch to OpenBao; not re-measured |
| `POST /batches`, `GET /batches/{id}` | Not built |
| Webhooks | Built. Failed deliveries are logged at ERROR and listed on the admin page, which can send them again |
| API key issuance | Admin page (`docs/manual/01-admin.md` §3.2): key and webhook secret shown once; replacing them invalidates the old key at once |
| Signer portal (OIDC login with Google or another provider, activation with TOTP and consent, sign, reject, email notices) | Built |
| Admin API (positions and appointments with a personal admin token) | Built |
| `ANY_ORDER` workflow | Built |
| Sandbox profile for client CI (seed pack, own OpenBao setup, compose file) | Built; image published on release tags and as `:main` |

Refinements made during implementation, already reflected above:

- `signaturePlacement` moved from the top level into each `signers[]` entry of `POST /documents` (and `POST /batches`), so each signer of a `SEQUENTIAL` document gets its own box. `sign-now` keeps it at the top level.
- `requestedBy` on `sign-now` is an object, `{ "user", "unit" }`.
- `SINGLE` takes exactly one signer, `SEQUENTIAL` and `ANY_ORDER` two or more.
- Unknown JSON fields are rejected with `400`.
- Resubmissions return `200`, first submissions `201`.
