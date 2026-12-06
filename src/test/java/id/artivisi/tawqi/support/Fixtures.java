package id.artivisi.tawqi.support;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.ChecksumException;
import com.google.zxing.DecodeHintType;
import com.google.zxing.FormatException;
import com.google.zxing.qrcode.QRCodeReader;
import com.google.zxing.NotFoundException;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import id.artivisi.tawqi.domain.DocumentType;
import id.artivisi.tawqi.domain.PortalAccount;
import id.artivisi.tawqi.domain.SignaturePlacement;
import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.repository.DocumentTypeRepository;
import id.artivisi.tawqi.repository.PortalAccountRepository;
import id.artivisi.tawqi.service.SignerService;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.stereotype.Component;

/** Test data created through the real services, against the real database and OpenBao. */
@Component
public class Fixtures {

    public static final SignaturePlacement BOX_RIGHT = new SignaturePlacement(-1, 380, 90, 180, 70);
    public static final SignaturePlacement BOX_LEFT = new SignaturePlacement(-1, 50, 90, 180, 70);

    private final DocumentTypeRepository documentTypeRepository;
    private final SignerService signerService;
    private final PortalAccountRepository portalAccountRepository;

    public Fixtures(DocumentTypeRepository documentTypeRepository, SignerService signerService,
                    PortalAccountRepository portalAccountRepository) {
        this.documentTypeRepository = documentTypeRepository;
        this.signerService = signerService;
        this.portalAccountRepository = portalAccountRepository;
    }

    public String documentType(String code, String name) {
        documentTypeRepository.findById(code)
                .orElseGet(() -> documentTypeRepository.save(new DocumentType(code, name, "test")));
        return code;
    }

    public Signer activePersonalSigner(String displayName, String position, Set<String> documentTypes) {
        return activePersonalSigner(displayName, position, documentTypes, LocalDate.now().minusYears(1),
                LocalDate.now().plusYears(3));
    }

    /** A personal signer with the given term of office, activated (certificate issued). */
    public Signer activePersonalSigner(String displayName, String position, Set<String> documentTypes,
                                       LocalDate termStart, LocalDate termEnd) {
        String username = "p-" + UUID.randomUUID().toString().substring(0, 8);
        PortalAccount account = portalAccountRepository.save(PortalAccount.create(username + "@test.local", "test"));
        Signer signer = signerService.create(Signer.personal(username, displayName, account,
                position, "SK-001/2026", LocalDate.of(2026, 1, 2),
                termStart, termEnd, "test"), documentTypes, "test");
        signerService.issueCertificate(signer, "test");
        return signer;
    }

    public Signer activeInstitutionalSigner(String displayName, String unit, Set<String> documentTypes) {
        String username = "i-" + UUID.randomUUID().toString().substring(0, 8);
        Signer signer = signerService.create(Signer.institutional(username, displayName, unit,
                "SK-KETUA-07/2026", LocalDate.of(2026, 3, 1), "Kepala Bagian Akademik", "test"),
                documentTypes, "test");
        signerService.issueCertificate(signer, "test");
        return signer;
    }

    public static byte[] pdf(int pages) {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (int i = 1; i <= pages; i++) {
                PDPage page = new PDPage(PDRectangle.A4);
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.beginText();
                    cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    cs.newLineAtOffset(50, 700);
                    cs.showText("Test document page " + i + " " + UUID.randomUUID());
                    cs.endText();
                }
            }
            doc.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Renders the last page and decodes the QR code on it. */
    public static String readQrCode(byte[] pdf) {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            BufferedImage image = new PDFRenderer(doc).renderImageWithDPI(doc.getNumberOfPages() - 1, 300);
            BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(image)));
            return new QRCodeReader().decode(bitmap, Map.of(DecodeHintType.TRY_HARDER, Boolean.TRUE)).getText();
        } catch (IOException | NotFoundException | ChecksumException | FormatException e) {
            throw new IllegalStateException("No QR code found on the last page", e);
        }
    }
}
