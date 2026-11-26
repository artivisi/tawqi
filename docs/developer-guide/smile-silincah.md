# Integration: SMILE and SILINCAH (letters, announcements, memos)

The academic information systems issue letters for students and documents for staff. Pattern A.

| | Universitas Tazkia | STMIK Tazkia |
|---|---|---|
| System | SMILE | SILINCAH (`github.com/galihsidik86/educamp`, Node 20 + Express + Prisma) |
| Tawqi installation | `sign.tazkia.ac.id` | `sign.stmik.tazkia.ac.id` |

## Document types

| Document | `documentType` | Signer | `subject` |
|---|---|---|---|
| Student letters: active enrolment, cover letters for internship, research, scholarship (SILINCAH `JenisSurat`) | `SURAT_AKTIF_KULIAH`, `SURAT_PENGANTAR_MAGANG`, … one per letter type | Per institutional regulation, e.g. Kaprodi or Wakil Ketua | Student name, NIM |
| Announcements (pengumuman) | `PENGUMUMAN` | Issuing official | The issuing unit, e.g. "Bagian Akademik" (no personal subject) |
| Internal memos (memo akademik) | `MEMO` | Issuing official | Addressed unit or person |

## Flow: student letters (SILINCAH)

SILINCAH's `Surat` today moves `diajukan → disetujui → selesai`, with Bagian Akademik approving.

1. Student submits the request (`diajukan`).
2. Bagian Akademik approves (`disetujui`). SILINCAH generates the PDF and submits it to Tawqi, `externalReference: silincah:surat:<id>:<n>`, where `<n>` is the submission attempt (1, 2, ...). A corrected letter after `REJECTED` has different content, so it is a new attempt with a new reference; reusing the old one returns `409`. A retry of the same attempt sends byte-identical content (the PDF's CreationDate is the issue date) and returns the existing document.
3. The official signs in Tawqi. On the `SIGNED` webhook, SILINCAH stores the signed PDF and sets `selesai`. On `REJECTED`, it returns the request to Bagian Akademik with the reason.

The signing step is the official's decision; Bagian Akademik's approval stays as the check that the request is complete.

Letter types the institution's SK allows the kiosk to issue skip both steps and use the kiosk's institutional key instead (see [kiosk.md](kiosk.md)). The same letter type can then exist from two channels; both carry Tawqi's QR and verify the same way.

## Flow: announcements and memos

1. Staff drafts in SMILE/SILINCAH and generates the PDF.
2. Submit with the issuing official as signer; `SEQUENTIAL` when a memo needs a second signature.
3. Publish only after `SIGNED`. The published PDF is the signed one, so a forwarded copy can be checked by its QR code.

## Changes in SILINCAH

- Tawqi client with base URL, API key and webhook secret as required environment variables, validated in `src/env.ts` with no defaults.
- Webhook route outside the role routers (no user session), HMAC-verified.
- `Surat`: add the Tawqi document ID and the signed PDF location; `selesai` only after `SIGNED`.
- Remove any printed signature image from letter layouts and reserve the signature box.
- Verification: transcripts keep SILINCAH's own `/verifikasi/transkrip/:token` until they go through Tawqi. Documents signed by Tawqi do not get a SILINCAH QR code as well.

## Changes in SMILE

To be scoped against the SMILE repository: same client, webhook, and letter-status rules.

## Open

- Which letter types go through an official and which through the kiosk, per the SK of each institution.
- Whether transcripts move to Tawqi (one verification home) or stay on SILINCAH's verification.
