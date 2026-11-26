# Integration: self-service document kiosk

STMIK Tazkia's kiosk (`github.com/idtazkia/kiosk-app`) prints academic documents for students on demand. Pattern B: unattended signing with an institutional key. Installation: `sign.stmik.tazkia.ac.id`.

## Flow

1. Student logs in at the kiosk with the SILINCAH e-KTM QR code (or NIM, password and OTP).
2. Kiosk API checks the document's requirements against SILINCAH and generates the PDF.
3. Kiosk API calls `POST /documents/sign-now` with:
   - `institutionalKey`: e.g. `stmik-layanan-akademik-mandiri`
   - `documentType`: one of the types in that key's allow-list
   - `subject`: student name and NIM
   - `requestedBy`: `{ "user": "<NIM>", "unit": "<kiosk unit ID>" }`
   - `signaturePlacement`: the box reserved in the PDF layout for the signature and QR code
   - `externalReference`: `kiosk:<unit>:<session>:<n>`
4. Tawqi returns `201` with the signed PDF as the body and the document ID, code and verification URL in `X-Tawqi-Document-Id`, `X-Tawqi-Document-Code`, `X-Tawqi-Verification-Url`. The Kiosk API records the document ID and sends the PDF to the kiosk's printer. A retry with the same `externalReference` returns `200` with the same PDF.

## Rules

- **Allow-list.** The institutional key signs only the document types the SK Ketua lists for it (`docs/manual/01-admin.md`, section 3). Adding a document type to the kiosk needs the SK and the allow-list updated first.
- **No fallback.** If Tawqi returns an error or does not answer within the timeout, the kiosk shows the reason on screen, alerts staff, and prints nothing. The request is not queued for later.
- **Audit.** Each signature is recorded in Tawqi with the kiosk unit and the student's NIM, and in the Kiosk API's own log with the Tawqi document ID, so either side can trace a printed document.
- **Reprints.** A reprint is a new signed document with a new verification token. When a student reports a lost or wrong copy, staff revoke the old one (`POST /documents/{id}/revoke`).
- **Credentials.** One API key for the Kiosk API on the campus server, never on the kiosk units themselves.

## Open

- Timeout for `sign-now`. Measured: 16 ms median, 25 ms max for a 2-page PDF with HashiCorp OpenBao 2.2.2 on the same host, before the switch to OpenBao (same Transit operations; not re-measured); production adds the network round-trips to OpenBao. Set by the Kiosk API within the "about one minute" target from login to printed document.
