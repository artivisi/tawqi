package id.artivisi.tawqi.service;

import id.artivisi.tawqi.domain.SignaturePlacement;
import id.artivisi.tawqi.domain.WorkflowType;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Collectors;

/** Inputs to {@link SigningService}. Field rules: docs/developer-guide/README.md. */
public final class Commands {

    private Commands() {
    }

    /** Person or unit the document is about; identifier and label are both present or both null. */
    public record Subject(String name, String identifier, String identifierLabel) {
    }

    public record SignerAssignment(String username, SignaturePlacement placement) {
    }

    /** End user behind an unattended request, e.g. the student's NIM, and the kiosk unit. */
    public record RequestedBy(String user, String unit) {
    }

    public record Submit(
            String externalReference,
            String documentType,
            String title,
            Subject subject,
            LocalDate issueDate,
            List<SignerAssignment> signers,
            WorkflowType workflow,
            String callbackUrl,
            String originalFilename,
            byte[] pdf) {

        String submissionHash() {
            String signerPart = signers.stream()
                    .map(s -> s.username() + "@" + s.placement())
                    .collect(Collectors.joining(","));
            return hash(pdf, "submit", externalReference, documentType, title, subject.toString(),
                    issueDate.toString(), signerPart, workflow.name(), callbackUrl);
        }
    }

    public record SignNow(
            String externalReference,
            String documentType,
            String title,
            Subject subject,
            LocalDate issueDate,
            String institutionalKey,
            RequestedBy requestedBy,
            SignaturePlacement placement,
            String originalFilename,
            byte[] pdf) {

        String submissionHash() {
            return hash(pdf, "sign-now", externalReference, documentType, title, subject.toString(),
                    issueDate.toString(), institutionalKey, requestedBy.toString(), placement.toString());
        }
    }

    static String hash(byte[] pdf, String... fields) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(MessageDigest.getInstance("SHA-256").digest(pdf));
            for (String f : fields) {
                md.update((byte) 0);
                md.update(String.valueOf(f).getBytes(StandardCharsets.UTF_8));
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public static String sha256Hex(byte[] data) {
        return HexFormat.of().formatHex(sha256(data));
    }

    static byte[] sha256(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
