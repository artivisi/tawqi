package id.artivisi.tawqi.service;

import java.time.Instant;
import java.util.List;

/**
 * Cryptographic check of every signature in a PDF. {@code valid} when there is at least one
 * signature, all verify, all certificates were issued by this installation's issuing CA,
 * and the last signature covers the whole file (nothing appended after it).
 */
public record VerificationResult(boolean valid, List<SignatureCheck> signatures, Problem problem) {

    /** Why a PDF is not valid; null when valid. */
    public enum Problem {
        NOT_A_PDF,
        NO_SIGNATURE,
        /** Bytes were appended after the last signature. */
        MODIFIED_AFTER_SIGNING,
        /** A signature does not verify against its certificate. */
        INVALID_SIGNATURE,
        /** A signature verifies but its certificate was not issued by this installation's CA. */
        FOREIGN_SIGNER
    }

    public record SignatureCheck(
            String signerSubject,
            String certificateSerial,
            Instant signedAt,
            boolean signatureValid,
            boolean issuedByInstallationCa,
            boolean coversWholeFile) {
    }

    public static VerificationResult invalid(Problem problem) {
        return new VerificationResult(false, List.of(), problem);
    }
}
