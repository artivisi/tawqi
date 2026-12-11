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
import id.artivisi.tawqi.domain.PositionHolder;
import id.artivisi.tawqi.domain.SignaturePlacement;
import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.repository.DocumentTypeRepository;
import id.artivisi.tawqi.service.PositionService;
import id.artivisi.tawqi.service.SignerService;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.util.Optional;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Test data created through the real services, against the real database and OpenBao. */
@Profile("test")
@Component
public class Fixtures {

    public static final SignaturePlacement BOX_RIGHT = new SignaturePlacement(-1, 380, 90, 180, 70);
    public static final SignaturePlacement BOX_LEFT = new SignaturePlacement(-1, 50, 90, 180, 70);
    public static final SignaturePlacement BOX_MIDDLE = new SignaturePlacement(-1, 215, 180, 180, 70);

    private final DocumentTypeRepository documentTypeRepository;
    private final SignerService signerService;
    private final PositionService positionService;

    public Fixtures(DocumentTypeRepository documentTypeRepository, SignerService signerService,
                    PositionService positionService) {
        this.documentTypeRepository = documentTypeRepository;
        this.signerService = signerService;
        this.positionService = positionService;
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

    /**
     * A position with one holder appointed from a test SK for the given term, activated
     * (certificate issued). Returns the position; its code is what applications send.
     */
    public Signer activePersonalSigner(String displayName, String position, Set<String> documentTypes,
                                       LocalDate termStart, LocalDate termEnd) {
        String code = "p-" + UUID.randomUUID().toString().substring(0, 8);
        Signer signer = positionService.createPosition(new PositionService.NewPosition(code, position, documentTypes,
                Set.of()), "test", null);
        PositionHolder holder = appoint(signer, code + "@test.local", displayName, termStart, termEnd);
        signerService.issueHolderCertificate(holder, "test");
        return signer;
    }

    /** Appoints {@code email} to {@code position} from a test SK; not activated. */
    public PositionHolder appoint(Signer position, String email, String displayName, LocalDate termStart,
                                  LocalDate termEnd) {
        return positionService.appoint(new PositionService.Appointment(position.getId(), email, displayName,
                "1990010120260101", Optional.of("0101019001"), "SK-001/2026", LocalDate.of(2026, 1, 2), termStart, termEnd, pdf(1), true, false), "test", null);
    }

    /** Appoints {@code email} as Plh (acting holder) of {@code position}; its term may overlap the definitive holder's. */
    public PositionHolder appointActing(Signer position, String email, String displayName, LocalDate termStart,
                                        LocalDate termEnd) {
        return positionService.appoint(new PositionService.Appointment(position.getId(), email, displayName,
                "1990010120260102", Optional.empty(), "SK-PLH-001/2026", LocalDate.of(2026, 1, 3), termStart, termEnd,
                pdf(2), true, true), "test", null);
    }

    public Signer activeInstitutionalSigner(String displayName, String unit, Set<String> documentTypes) {
        String username = "i-" + UUID.randomUUID().toString().substring(0, 8);
        Signer signer = signerService.create(Signer.institutional(username, displayName, unit,
                "SK-KETUA-07/2026", LocalDate.of(2026, 3, 1), "Kepala Bagian Akademik", "test"),
                documentTypes, "test");
        signerService.issueInstitutionalCertificate(signer, "test");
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
            return decodeQr(new PDFRenderer(doc).renderImageWithDPI(doc.getNumberOfPages() - 1, 300));
        } catch (IOException | NotFoundException | ChecksumException | FormatException e) {
            throw new IllegalStateException("No QR code found on the last page", e);
        }
    }

    /** The text of the QR code in a PNG image, e.g. the authenticator enrollment code. */
    public static String readQrCodePng(byte[] png) {
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
            if (image == null) {
                throw new IllegalStateException("Not a readable image");
            }
            return decodeQr(image);
        } catch (IOException | NotFoundException | ChecksumException | FormatException e) {
            throw new IllegalStateException("No QR code found in the image", e);
        }
    }

    private static String decodeQr(BufferedImage image) throws NotFoundException, ChecksumException, FormatException {
        BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(image)));
        return new QRCodeReader().decode(bitmap, Map.of(DecodeHintType.TRY_HARDER, Boolean.TRUE)).getText();
    }
}
