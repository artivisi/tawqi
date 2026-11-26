# Integration: self-service document kiosk

STMIK Tazkia's kiosk (`github.com/idtazkia/kiosk-app`) prints academic documents for students on demand. Pattern B: unattended signing with an institutional key. Installation: `sign.stmik.tazkia.ac.id`.

## Flow

1. Student logs in at the kiosk with the SILINCAH e-KTM QR code (or NIM, password and OTP).
2. Kiosk API checks the document's requirements against SILINCAH and generates the PDF.
3. Kiosk API calls `POST /documents/sign-now` with:
   - `institutionalKey`: e.g. `stmik-layanan-akademik-mandiri`
   - `documentType`: one of the types in that key's allow-list
   - `subject`: student name and NIM
   - `requestedBy`: the student's NIM, plus the kiosk unit ID
   - `externalReference`: `kiosk:<unit>:<session>:<n>`
4. Tawqi returns the signed PDF. The Kiosk API sends it to the kiosk's printer.

## Rules

- **Allow-list.** The institutional key signs only the document types the SK Ketua lists for it (`docs/manual/01-admin.md`, section 3). Adding a document type to the kiosk needs the SK and the allow-list updated first.
- **No fallback.** If Tawqi returns an error or does not answer within the timeout, the kiosk shows the reason on screen, alerts staff, and prints nothing. The request is not queued for later.
- **Audit.** Each signature is recorded in Tawqi with the kiosk unit and the student's NIM, and in the Kiosk API's own log with the Tawqi document ID, so either side can trace a printed document.
- **Reprints.** A reprint is a new signed document with a new verification token. When a student reports a lost or wrong copy, staff revoke the old one (`POST /documents/{id}/revoke`).
- **Credentials.** One API key for the Kiosk API on the campus server, never on the kiosk units themselves.

## Open

- Timeout for `sign-now`, measured once the endpoint exists, to stay within the "about one minute" target from login to printed document.
