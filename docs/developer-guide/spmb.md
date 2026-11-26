# Integration: SPMB (acceptance letters)

Admission systems issue acceptance letters to applicants who passed selection. Pattern A, usually as a batch.

| | Universitas Tazkia | STMIK Tazkia |
|---|---|---|
| Repository | `gitlab.com/tazkia.ac.id/aplikasi-spmb` | `stmik/spmb` (not yet under version control) |
| Tawqi installation | `sign.tazkia.ac.id` | `sign.stmik.tazkia.ac.id` |
| Letter today | `SuratKeteranganController`: `keterangan-lulus.odt` and `keterangan-lulus-pasca.odt` filled with xdocreport and converted to PDF on each download (`GET /suratKeterangan`, `/suratKeteranganPasca`) | Not generated yet; `HasilSeleksi` holds selection results |
| Signer | `DIISI`: e.g. Rektor or Wakil Rektor | `DIISI`: e.g. Ketua |

## Flow

1. Selection results for an admission wave are finalised.
2. SPMB generates one PDF per accepted applicant and submits them as one batch (`POST /batches`), `documentType: SURAT_PENERIMAAN`, `subject` = applicant name with registration number (`identifierLabel: "No. Pendaftaran"`), `externalReference: spmb:<pendaftar id>`.
3. The signer reviews a sample and the recipient list, then signs the batch (`docs/manual/02-penanda-tangan.md`, section 2).
4. On each `SIGNED` webhook, SPMB downloads and stores the signed PDF. The applicant downloads the stored file from then on.

## Changes in SPMB

- **Universitas Tazkia:** the letter is regenerated on every download, so each download would be a different, unsigned PDF. Generate once per applicant, sign through Tawqi, store the signed PDF, and serve the stored file. Show "waiting for signature" until the webhook arrives.
- **STMIK Tazkia:** add letter generation, following the same rule: generate once, sign, store, serve.
- Reserve the signature box in the letter layout (`signaturePlacement`), replacing the space for a printed signature image.
- If an acceptance is cancelled (e.g. the applicant resigns or the result is corrected), call `POST /documents/{id}/revoke` with the reason.

## Open

- Signer and letter wording per institution, and whether undergraduate and postgraduate letters (Universitas Tazkia) have different signers.
- Retention: how long SPMB keeps signed letters of applicants who did not enrol.
