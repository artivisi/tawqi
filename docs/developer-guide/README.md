# Developer Guide (draft)

For developers of applications that send documents to Tawqi for signing. The REST API is not built yet; this guide is the integration contract the API is built to. Officials' and admins' procedures are in the user manual, `docs/manual/`.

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
2. The official signs or rejects in the portal (`docs/manual/02-penanda-tangan.md`).
3. Tawqi calls the application's webhook with the outcome.
4. Application downloads the signed PDF (`GET /documents/{id}/signed.pdf`) and makes it available to its user.

Until step 4 succeeds, the application shows the document as "waiting for signature" and does not hand out the unsigned PDF as the final document.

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
  "signers": [ { "username": "kaprodi.si" } ],
  "workflow": "SINGLE",
  "signaturePlacement": { "page": -1, "x": 380, "y": 90, "width": 160, "height": 70 },
  "callbackUrl": "https://silincah.stmik.tazkia.ac.id/api/tawqi/callback"
}
```

| Field | Required | Notes |
|---|---|---|
| `externalReference` | Yes | The application's own ID, prefixed with the application name. Unique per installation: a resubmission with the same value returns the existing document instead of creating a duplicate, so retries are safe |
| `documentType` | Yes | Must be a type the API key is allowed for |
| `subject` | Yes | Shown on the public verify page so a verifier can match the paper. Use the person the document is about |
| `issueDate` | Yes | Shown on the verify page |
| `signers` | Yes | One or more Tawqi usernames; order matters for `SEQUENTIAL` |
| `workflow` | Yes | `SINGLE` or `SEQUENTIAL` |
| `signaturePlacement` | Yes | Box for the visible signature and QR code, in PDF points from the bottom-left; `page: -1` is the last page. The application reserves this space in its layout |
| `callbackUrl` | Yes | Webhook target, must be HTTPS |

No field has a default. A missing or invalid field returns `400` naming the field.

### Batch submit — `POST /batches`

Same metadata per document, many documents in one call, signed by the official in one action with one TOTP code. Use for letters issued in bulk (e.g. all accepted applicants of one admission wave). Progress: `GET /batches/{id}`.

### Sign now (institutional) — `POST /documents/sign-now`

Same metadata minus `signers`, `workflow`, `callbackUrl`, plus `institutionalKey` and `requestedBy` (the end user, e.g. the student's NIM, recorded in the audit log). Response: `201` with the signed PDF and the document ID. Any failure returns an error; Tawqi never returns an unsigned PDF.

### Other calls

| Call | Purpose |
|---|---|
| `GET /documents/{id}` | Status, signers, verification token. Use to poll if a webhook was missed |
| `GET /documents/{id}/signed.pdf` | Signed PDF, after status `SIGNED` |
| `POST /documents/{id}/revoke` | Revoke with a reason when the application cancels or reissues the document. The verify page then shows it as revoked |

## Webhooks

- Sent on `SIGNED`, `REJECTED`, `REVOKED`. Body: document ID, `externalReference`, status, timestamp, and the rejection reason when rejected.
- Signed with HMAC-SHA256 over the raw body in `X-Tawqi-Signature`, using a per-application secret issued with the API key. Reject unsigned or mismatched calls.
- Tawqi retries 3 times with a 10-second timeout, then marks the delivery failed and shows it on the admin page. The application must also reconcile by polling `GET /documents/{id}` for documents left `PENDING` longer than expected.
- Handlers must be idempotent: the same event can arrive more than once.

Tawqi does not publish to Kafka or any other message broker, including for applications that use Kafka elsewhere (SMILE, `aplikasi-spmb`). Webhooks plus polling cover status delivery; see `docs/deployment.md`.

## Errors

Errors use RFC 7807 Problem Details. The application shows the error to its user or operator and logs it. It does not retry silently in the background, queue a document for later signing without telling the user, or issue the document unsigned.

| Status | Meaning |
|---|---|
| `400` | Invalid or missing field; `detail` names it |
| `401` / `403` | Missing key, or action outside the key's scope |
| `409` | `externalReference` exists with different content |
| `503` | Vault or storage unavailable; nothing was signed |

## Verification

Documents signed by Tawqi carry Tawqi's QR code, which points to the installation's verify host. An application must not add a second verification QR code of its own to a Tawqi-signed document: two codes on one document, pointing to two pages that can disagree, defeat the purpose. Existing in-app verification pages (e.g. SILINCAH's transcript verification) stay for documents that do not go through Tawqi.

## Testing

Each installation has a staging instance with its own Vault and test certificates. Integrate against staging; staging signatures are not valid documents of the institution.

## Differences from the API table in CLAUDE.md

This contract supersedes the endpoint table in CLAUDE.md where they differ: verification fields, `externalReference`, `callbackUrl` and `signaturePlacement` on submission; `sign-now`, `revoke`, and `signed.pdf` endpoints; HMAC-signed webhooks. Tracked in `PROGRESS.md`.
