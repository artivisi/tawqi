# Signer Types

Tawqi has two kinds of signer. Every signer record has exactly one type, set at creation and never changed.

| | Personal signer | Institutional signer |
|---|---|---|
| Represents | One position, held over time by successive officials, e.g. "Ketua Program Studi SI" held by Dr. X | An institution or unit, e.g. "STMIK Tazkia — Layanan Akademik Mandiri", "Bagian Akademik" |
| Example use | Cover letters, memos, announcements, acceptance letters | Documents issued by a system with no official in the loop: the kiosk |
| Basis | Appointment SK of the official, and the institution's regulation on electronic signatures | SK that creates the institutional signer and lists the document types it may sign |
| Accountable person | The official | The head of the unit named in the SK. The SK, not the key, links the institutional signer to that person |
| Certificate subject | CN = official's name, title = position, O = institution | CN = unit or service name, OU = unit, O = institution. No personal name |
| Who triggers a signature | The official, in the portal, per document or per batch | A client application, through `POST /documents/sign-now` |
| Authentication at signing | Institution Google account (OIDC) + TOTP code per action | Application API key bound to this signer |
| Identity evidence (UU ITE Art. 11 e) | Appointment SK naming the official's institutional Google email; PDF stored with its SHA-256 at appointment | The SK; the certificate names the unit, not a person |
| Consent evidence (UU ITE Art. 11 f) | Consent statement at activation, plus an explicit sign action per document or batch | Given in advance by the SK, limited to the allow-listed document types |
| Scope | Document types the regulation allows for the position | Allow-list of document types (templates); anything else is refused |
| Lifetime | Position: until removed from the organisation. Holder: term of office from the appointment SK; no holder in term means submissions are refused, and the holder's certificate expires at the end of the last day (institution's date). Ending a holder early revokes the certificate | Until the SK is withdrawn or replaced; certificate valid one year |
| Audit entry per signature | Signer, source IP, document hash | Calling application, end-user reference (e.g. NIM), kiosk unit, document hash |
| Shown on verify page | Name and position of the official | Unit or service name, and the SK reference |
| Onboarding | `docs/manual/01-admin.md` §1 | `docs/manual/01-admin.md` §3 |

## Rules

- **No personal key for unattended use.** An application never signs with a personal signer's key, even with the official's permission. If documents must be signed without an official present, they need an institutional signer and an SK. Otherwise the certificate would claim a person approved a document they never saw.
- **No institutional key in the portal.** Nobody logs in as an institutional signer. It has no portal account, no TOTP, and no pending-document list.
- **Stable code, changing holder.** Applications address a personal signer by its position code (`signers[].username`). A holder is one person appointed to the position by one SK, for one term. Holders of a position do not overlap in term (database exclusion constraint). A signing request is bound at submission to the holder in term that day; when that holder ends (or the term is over, checked daily at 00:05 institution time) the waiting request is rejected and the application receives a `REJECTED` webhook, so it resubmits to the next holder under the same code.
- **One person, one portal account.** An official with two positions has one portal account (Google login, TOTP) and two holdings, each with its own key and certificate.
- **A unit can have both.** "Bagian Akademik" as an institutional signer (kiosk documents) and the head of Bagian Akademik as a personal signer (letters reviewed one by one) are separate records with separate keys.
- **Change of official does not touch the institutional signer.** When the head of the unit changes, the SK names the new accountable person; the institutional key and certificate stay. For a personal signer the outgoing holder's certificate expires or is revoked, and the incoming holder gets a new key and certificate under the same position code.
- **Revocation.** Ending a holder revokes that holder's certificate and stops new signatures by that official. Revoking an institutional signer stops every application bound to it; the applications fail with an error and show it to their users.

## Legal note

Indonesian regulation describes electronic signatures in terms of a signer (*penanda tangan*). An institutional signer is closer to what other jurisdictions call an electronic seal. Its validity rests on the SK: the institution states, in advance, that documents of the listed types signed by this key are issued by it, and names the official accountable for them. This is engineering guidance; the institution's legal office should confirm the SK wording. See `docs/legal-and-usage.md`.

## Data model

`signers`:

| Column | Personal (position) | Institutional |
|---|---|---|
| `type` | `PERSONAL` | `INSTITUTIONAL` |
| `username` | Position code, never reused | Key code |
| `position` | Required | Null |
| `display_name`, `unit_name`, `authorising_sk_number`, `authorising_sk_date`, `accountable_position` | Null | Required |
| Allowed document types (`signer_document_types`) | From the regulation, per position | Allow-list from the SK |

`position_holders` (personal only): `signer_id`, `portal_account_id`, `display_name`, `nip`, `nidn` (lecturers only), `appointment_sk_number`, `appointment_sk_date`, `appointment_sk_sha256`, `appointment_sk_path`, `term_start`, `term_end`, `consent_accepted_at`, `ended_at`/`end_reason`/`ended_by`.

`signer_certificates.holder_id` and `signing_requests.holder_id` point to the holder for a personal signer and are null for an institutional key.

A holder's `display_name`, `nip`, `nidn` and a position's `position` (title) may be changed while not ended, each audited with old and new value and a reason. `display_name` and `position` are in the certificate subject, so a change revokes the holder's active certificate (reason "Nama diubah" or "Nama jabatan diubah"); the holding continues and becomes pending activation, and its waiting requests stay pending. `signing_requests.signer_name` and `signer_title` record the name and title at signing, so verification of earlier documents shows what was signed.

Enforced with check and exclusion constraints, not application-side defaults.
