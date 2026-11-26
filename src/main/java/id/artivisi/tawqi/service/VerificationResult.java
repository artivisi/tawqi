package id.artivisi.tawqi.service;

import java.time.Instant;
import java.util.List;

/**
 * Cryptographic check of every signature in a PDF. {@code valid} when there is at least one
 * signature, all verify, all certificates were issued by this installation's issuing CA,
 * and the last signature covers the whole file (nothing appended after it).
 */
public record VerificationResult(boolean valid, List<SignatureCheck> signatures, String problem) {

    public record SignatureCheck(
            String signerSubject,
            String certificateSerial,
            Instant signedAt,
            boolean signatureValid,
            boolean issuedByInstallationCa,
            boolean coversWholeFile) {
    }

    public static VerificationResult invalid(String problem) {
        return new VerificationResult(false, List.of(), problem);
    }
}
