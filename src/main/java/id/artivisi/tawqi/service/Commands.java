package id.artivisi.tawqi.service;

import id.artivisi.tawqi.domain.SignaturePlacement;
import id.artivisi.tawqi.domain.WorkflowType;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/** Inputs to {@link SigningService}. Field rules: docs/developer-guide/README.md. */
public final class Commands {

    private Commands() {
    }

    /** Person or unit the document is about; identifier and label are both present or both null. */
    public record Subject(String name, String identifier, String identifierLabel) {
    }

    /**
     * {@code acting}: which holder of the position signs, a Plh (true) or the definitive holder
     * (false); null only when the position has exactly one holder in term.
     */
    public record SignerAssignment(String username, SignaturePlacement placement, Boolean acting) {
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

        /** Compares the pdf array by content; toString prints its length, not the bytes. */
        @Override
        public boolean equals(Object o) {
            return o instanceof Submit other
                    && Objects.equals(externalReference, other.externalReference)
                    && Objects.equals(documentType, other.documentType)
                    && Objects.equals(title, other.title)
                    && Objects.equals(subject, other.subject)
                    && Objects.equals(issueDate, other.issueDate)
                    && Objects.equals(signers, other.signers)
                    && Objects.equals(workflow, other.workflow)
                    && Objects.equals(callbackUrl, other.callbackUrl)
                    && Objects.equals(originalFilename, other.originalFilename)
                    && Arrays.equals(pdf, other.pdf);
        }

        @Override
        public int hashCode() {
            return 31 * Objects.hash(externalReference, documentType, title, subject, issueDate,
                    signers, workflow, callbackUrl, originalFilename) + Arrays.hashCode(pdf);
        }

        @Override
        public String toString() {
            return "Submit["
                    + "externalReference=" + externalReference
                    + ", documentType=" + documentType
                    + ", title=" + title
                    + ", subject=" + subject
                    + ", issueDate=" + issueDate
                    + ", signers=" + signers
                    + ", workflow=" + workflow
                    + ", callbackUrl=" + callbackUrl
                    + ", originalFilename=" + originalFilename
                    + ", pdf=" + (pdf == null ? "null" : pdf.length + " bytes")
                    + "]";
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

        /** Compares the pdf array by content; toString prints its length, not the bytes. */
        @Override
        public boolean equals(Object o) {
            return o instanceof SignNow other
                    && Objects.equals(externalReference, other.externalReference)
                    && Objects.equals(documentType, other.documentType)
                    && Objects.equals(title, other.title)
                    && Objects.equals(subject, other.subject)
                    && Objects.equals(issueDate, other.issueDate)
                    && Objects.equals(institutionalKey, other.institutionalKey)
                    && Objects.equals(requestedBy, other.requestedBy)
                    && Objects.equals(placement, other.placement)
                    && Objects.equals(originalFilename, other.originalFilename)
                    && Arrays.equals(pdf, other.pdf);
        }

        @Override
        public int hashCode() {
            return 31 * Objects.hash(externalReference, documentType, title, subject, issueDate,
                    institutionalKey, requestedBy, placement, originalFilename) + Arrays.hashCode(pdf);
        }

        @Override
        public String toString() {
            return "SignNow["
                    + "externalReference=" + externalReference
                    + ", documentType=" + documentType
                    + ", title=" + title
                    + ", subject=" + subject
                    + ", issueDate=" + issueDate
                    + ", institutionalKey=" + institutionalKey
                    + ", requestedBy=" + requestedBy
                    + ", placement=" + placement
                    + ", originalFilename=" + originalFilename
                    + ", pdf=" + (pdf == null ? "null" : pdf.length + " bytes")
                    + "]";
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
