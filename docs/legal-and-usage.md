# Legal Standing and Usage Guidance (Indonesia)

How Tawqi signatures are classified under Indonesian law, which documents they suit, and the product requirements that follow. This is engineering guidance, not legal advice; deploying institutions should have their legal office confirm the document list before adopting it.

## Classification

Indonesian law (UU ITE: UU 11/2008 as amended, and PP 71/2019) recognises two kinds of electronic signature:

| Type | Issued by | Evidentiary weight |
|---|---|---|
| Certified (*tersertifikasi*) | A PSrE recognised by the ministry (e.g. BSrE, commercial PSrE) | Stronger: identity vouched for by a recognised CA |
| Uncertified (*tidak tersertifikasi*) | Any other system, including a self-hosted CA | Legally valid, weaker as evidence: the institution must show how the signature was made |

A Tawqi deployment runs its own CA (OpenBao PKI), so its signatures are **uncertified**. They are valid, provided the six requirements of UU ITE Article 11 are met (next section).

## UU ITE Article 11 requirements mapped to Tawqi

| # | Requirement | How Tawqi meets it | Status |
|---|---|---|---|
| 1 | Signature-creation data is linked only to the signer | One Transit key and one certificate per signer (`transit-key-prefix` + signer); no shared personal keys | Designed |
| 2 | Signature-creation data is under the signer's sole control at signing time | Private key never leaves OpenBao; signing requires the signer's institutional Google login plus a TOTP code per sign action, each code accepted once, five wrong codes lock signing for 15 minutes | Implemented |
| 3 | Changes to the signature after signing are detectable | CMS/PKCS#7 signature over the PDF byte range (PAdES-B-B) | Implemented |
| 4 | Changes to the signed document after signing are detectable | Same byte-range signature; verification page serves the original signed PDF | Signature implemented; original-PDF view not designed |
| 5 | A method exists to identify the signer | Signer certificate (subject = signer identity, O = institution) issued by the institution CA to the holder named in the appointment SK, which states the official's institutional Google email; CRL published by Tawqi Verify | Implemented: SK PDF stored with its SHA-256 at appointment, the admin confirming the SK names the email; activation only through that Google account; every activation and authenticator enrollment emailed to the official and `tawqi.mail.security-notice-recipients` (IT, SDM); every personal signature emailed to the official; ending a holder revokes its certificate onto the CRL |
| 6 | A method exists to show the signer consented to the document | Consent statement accepted at onboarding, plus an explicit sign action in the Portal, recorded in the append-only audit log (who, when, source IP, document hash). Institutional key: consent given in advance by the SK that sets its template allow-list | Audit log designed; field list to confirm |

## Document suitability

| Document | Tawqi signature suitable | Notes |
|---|---|---|
| Internal memos (e.g. memo akademik) | Yes | Both parties are inside the institution |
| Announcements (pengumuman) | Yes | Main value is authenticity: a QR scan confirms a circulated announcement is genuine and unaltered |
| Internship cover letters (surat pengantar magang) | Yes, in most cases | Recipient only needs to confirm origin. Some government agencies or BUMN programs may require a wet or certified signature; handle per case |
| Letters of assignment, statements, invitations (surat tugas, surat keterangan, undangan) | Yes | Same reasoning |
| Self-service academic documents (enrollment letter, transcript copy, activity record) | Yes | Signed unattended by an institutional key; see "Unattended signing" |
| Documents to government bodies that require certified signatures | No | Use a PSrE (e.g. BSrE) or wet signature |
| Contracts, MoUs, legal agreements | No | Use a PSrE or wet signature |
| Documents that will go through legalisation | No | Use a wet signature or as the legalising body requires |

## Institutional regulation

Each deploying institution should issue an internal regulation (e.g. *Peraturan/SK Ketua*) before production use. Without it the signature is technically valid but has no stated policy behind it. The regulation should state:

1. Which document types may be signed electronically, and by which office or role
2. Which document types may be signed unattended by an institutional key (if any)
3. How signer keys are issued, and revoked when an official leaves office
4. That the Tawqi Verify page on the institution's domain is the official proof of authenticity
5. Which documents still require a certified or wet signature

## Product requirements arising from this guidance

### 1. Non-enumerable verification URL

The QR code currently encodes `qr-base-url + documentCode` (`QrCodeService.generateQrCodeImage`), and `documentCode` is sequential (`TQ-2026-00001`). Anyone can step through codes on the public verify page and harvest document contents and personal data.

Requirement: the QR and the public verify endpoint use a random verification token (128-bit, URL-safe Base64), stored on the document and unique. `documentCode` stays as the human-readable reference printed on the document, but the public page must not resolve by it.

### 2. Verification page shows document content

A genuine QR can be copied onto an altered printout. "Signature valid" alone does not protect paper copies. The verify page must show the fields a verifier compares against the paper: document type, document code, subject name and identifier, issue date, signer name and role, and a link to view the original signed PDF.

### 3. Document revocation

Reissued or withdrawn documents must show as revoked on the verify page, with revocation date and reason. Requires a `REVOKED` document status (currently `DRAFT, PENDING, SIGNED, REJECTED`), revocation reason and timestamp columns, an API endpoint, and an audit entry. This is separate from certificate revocation (CRL): revoking one document must not invalidate the signer's other documents.

### 4. Unattended signing with an institutional key

Personal and institutional signers are compared in `docs/signer-types.md`.

Self-service systems (e.g. a document kiosk) need documents signed at request time with no human clicking "sign". Requirement:

- An institutional signer (e.g. "Bagian Akademik") with its own Transit key and certificate, distinct from personal signer keys
- An API, authenticated by API key, that submits and signs in one call for template types the institutional signer is authorised for
- An allow-list of template types per institutional signer, matching the institutional regulation; requests for other types are refused with an error
- Every unattended signature is audit-logged with the calling application and the end-user reference (e.g. student ID)
- If OpenBao or the signer key is unavailable, the call fails with an error; no unsigned document is returned

### 5. Second factor for personal signers

Implemented: TOTP (RFC 6238) on every sign action, after the Google login. The TOTP secret is stored encrypted by OpenBao Transit.

### 6. Signer onboarding record

Requirements 5 and 6 of Article 11 rest on how an official was enrolled, since no external CA vouches for the identity. Onboarding records, per signer:

- The appointment SK as PDF, with its SHA-256, number and date. The SK names the official's institutional Google email; the Workspace account is created by IT on the basis of the SK. The Workspace super admin can take over any account: this is accepted as the root of trust, and is countered by separation of duties and by the activation and signature notices (requirement 5)
- The position and term of office, taken from the appointment SK
- The admin who recorded the appointment, with source IP, in the audit log (`APPOINTED`)
- The signer's acceptance of a statement that signing in Tawqi carries the same intent as a handwritten signature, with timestamp, in the audit log

At the end of the term the certificate expires; an early end revokes it. Documents signed during the term stay valid. Procedure: `docs/manual/01-admin.md`.

## Deployment naming

Public verification runs on `verify.<institution-domain>`, staff and API use on `sign.<institution-domain>`, one installation per institution. See `docs/deployment.md`. Avoid `verisign`: it is a registered trademark of an unrelated certificate and DNS company.
