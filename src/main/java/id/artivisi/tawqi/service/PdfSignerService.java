package id.artivisi.tawqi.service;

import id.artivisi.tawqi.domain.SignaturePlacement;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.Security;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDFormContentStream;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAppearanceDictionary;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.ExternalSigningSupport;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.PDSignature;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.SignatureOptions;
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm;
import org.apache.pdfbox.pdmodel.interactive.form.PDSignatureField;
import org.bouncycastle.cert.jcajce.JcaCertStore;
import org.bouncycastle.cms.CMSException;
import org.bouncycastle.cms.CMSProcessableByteArray;
import org.bouncycastle.cms.CMSSignedData;
import org.bouncycastle.cms.CMSSignedDataGenerator;
import org.bouncycastle.cms.jcajce.JcaSignerInfoGeneratorBuilder;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.DigestCalculatorProvider;
import org.bouncycastle.operator.OperatorCreationException;
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder;
import org.springframework.stereotype.Service;

@Service
public class PdfSignerService {

    static {
        if (Security.getProvider("BC") == null) {
            Security.addProvider(new org.bouncycastle.jce.provider.BouncyCastleProvider());
        }
    }

    private static final float TEXT_SIZE = 6.5f;
    private static final float LINE_HEIGHT = 8.5f;
    private static final float PADDING = 3f;

    private final OpenBaoPkiService openBaoPkiService;
    private final QrCodeService qrCodeService;

    public PdfSignerService(OpenBaoPkiService openBaoPkiService, QrCodeService qrCodeService) {
        this.openBaoPkiService = openBaoPkiService;
        this.qrCodeService = qrCodeService;
    }

    /**
     * Adds one PAdES-B-B signature as an incremental update, so earlier signatures stay valid.
     * The CMS carries the signer certificate and {@code chain} (issuing CA).
     */
    public byte[] signPdf(byte[] inputPdf, X509Certificate cert, List<X509Certificate> chain,
                          String transitKeyName, VisibleSignature visible, Calendar signingTime) {
        try {
            return doSignPdf(inputPdf, cert, chain, transitKeyName, visible, signingTime);
        } catch (IOException | GeneralSecurityException | OperatorCreationException | CMSException e) {
            throw new IllegalStateException("Failed to sign PDF document " + visible.documentCode(), e);
        }
    }

    private byte[] doSignPdf(byte[] inputPdf, X509Certificate cert, List<X509Certificate> chain,
                             String transitKeyName, VisibleSignature visible, Calendar signingTime)
            throws IOException, GeneralSecurityException, OperatorCreationException, CMSException {
        ByteArrayOutputStream signedOutput = new ByteArrayOutputStream();

        try (PDDocument document = Loader.loadPDF(inputPdf)) {
            PDSignature signature = new PDSignature();
            signature.setFilter(PDSignature.FILTER_ADOBE_PPKLITE);
            signature.setSubFilter(PDSignature.SUBFILTER_ADBE_PKCS7_DETACHED);
            signature.setName(visible.signerName());
            signature.setReason(visible.documentCode());
            signature.setLocation(visible.institutionName());
            signature.setSignDate(signingTime);

            SignatureOptions options = new SignatureOptions();
            options.setPreferredSignatureSize(SignatureOptions.DEFAULT_SIGNATURE_SIZE * 2);
            int pageIndex = visible.placement().pageIndex(document.getNumberOfPages());
            options.setPage(pageIndex);
            options.setVisualSignature(buildAppearance(document, pageIndex, visible));

            document.addSignature(signature, options);

            ExternalSigningSupport externalSigning = document.saveIncrementalForExternalSigning(signedOutput);
            byte[] cmsSignature = buildCmsSignature(externalSigning.getContent(), cert, chain, transitKeyName);
            externalSigning.setSignature(cmsSignature);
            options.close();
        }

        return signedOutput.toByteArray();
    }

    /** Appearance as a one-page template document, the form PDFBox expects for visual signatures. */
    private InputStream buildAppearance(PDDocument source, int pageIndex, VisibleSignature visible) throws IOException {
        SignaturePlacement p = visible.placement();
        PDPage sourcePage = source.getPage(pageIndex);
        PDRectangle rect = new PDRectangle(p.x(), p.y(), p.width(), p.height());

        try (PDDocument template = new PDDocument()) {
            PDPage page = new PDPage(sourcePage.getMediaBox());
            page.setRotation(sourcePage.getRotation());
            template.addPage(page);

            PDAcroForm acroForm = new PDAcroForm(template);
            template.getDocumentCatalog().setAcroForm(acroForm);
            PDSignatureField field = new PDSignatureField(acroForm);
            PDAnnotationWidget widget = field.getWidgets().get(0);
            acroForm.setSignaturesExist(true);
            acroForm.setAppendOnly(true);
            acroForm.getCOSObject().setDirect(true);
            acroForm.getFields().add(field);
            widget.setRectangle(rect);
            widget.setPage(page);
            page.getAnnotations().add(widget);

            PDAppearanceStream stream = new PDAppearanceStream(template);
            stream.setResources(new PDResources());
            stream.setBBox(new PDRectangle(p.width(), p.height()));

            float textX = PADDING;
            try (PDFormContentStream cs = new PDFormContentStream(stream)) {
                if (visible.qrUrl() != null) {
                    float qrSize = Math.min(p.height(), p.width() / 2);
                    BufferedImage qr = qrCodeService.generateQrCodeImage(visible.qrUrl(), 300, 300);
                    PDImageXObject qrImage = LosslessFactory.createFromImage(template, qr);
                    cs.drawImage(qrImage, 0, (p.height() - qrSize) / 2, qrSize, qrSize);
                    textX = qrSize + PADDING;
                }
                PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
                PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
                float maxWidth = p.width() - textX - PADDING;
                String[][] lines = {
                        {"Ditandatangani secara elektronik oleh", "r"},
                        {visible.signerName(), "b"},
                        {visible.roleLabel(), "r"},
                        {visible.institutionName(), "r"},
                        {visible.documentCode(), "r"}};
                cs.beginText();
                cs.newLineAtOffset(textX, p.height() - PADDING - TEXT_SIZE);
                for (String[] line : lines) {
                    PDType1Font f = "b".equals(line[1]) ? bold : font;
                    cs.setFont(f, TEXT_SIZE);
                    cs.showText(fit(line[0], f, maxWidth));
                    cs.newLineAtOffset(0, -LINE_HEIGHT);
                }
                cs.endText();
            }

            PDAppearanceDictionary appearance = new PDAppearanceDictionary();
            appearance.getCOSObject().setDirect(true);
            appearance.setNormalAppearance(stream);
            widget.setAppearance(appearance);

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            template.save(out);
            return new ByteArrayInputStream(out.toByteArray());
        }
    }

    private byte[] buildCmsSignature(InputStream content, X509Certificate cert, List<X509Certificate> chain,
                                     String transitKeyName)
            throws IOException, GeneralSecurityException, OperatorCreationException, CMSException {
        byte[] contentBytes = content.readAllBytes();

        ContentSigner contentSigner = new OpenBaoTransitContentSigner(openBaoPkiService, transitKeyName);

        DigestCalculatorProvider digestProvider = new JcaDigestCalculatorProviderBuilder()
                .setProvider("BC")
                .build();

        CMSSignedDataGenerator generator = new CMSSignedDataGenerator();
        generator.addSignerInfoGenerator(
                new JcaSignerInfoGeneratorBuilder(digestProvider)
                        .build(contentSigner, cert));
        List<X509Certificate> certs = new ArrayList<>();
        certs.add(cert);
        certs.addAll(chain);
        generator.addCertificates(new JcaCertStore(certs));

        CMSProcessableByteArray cmsData = new CMSProcessableByteArray(contentBytes);
        CMSSignedData signedData = generator.generate(cmsData, false);

        return signedData.getEncoded();
    }

    public static X509Certificate parseCertificatePem(String pem) {
        try {
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            return (X509Certificate) cf.generateCertificate(
                    new ByteArrayInputStream(pem.getBytes(StandardCharsets.US_ASCII)));
        } catch (CertificateException e) {
            throw new IllegalArgumentException("Failed to parse X.509 certificate PEM", e);
        }
    }

    /** Shortens text to fit {@code maxWidth} at TEXT_SIZE; the full value is in the certificate. */
    private static String fit(String text, PDType1Font font, float maxWidth) throws IOException {
        if (width(text, font) <= maxWidth) {
            return text;
        }
        String t = text;
        while (!t.isEmpty() && width(t + "...", font) > maxWidth) {
            t = t.substring(0, t.length() - 1);
        }
        return t + "...";
    }

    private static float width(String text, PDType1Font font) throws IOException {
        return font.getStringWidth(text) / 1000 * TEXT_SIZE;
    }

    /** Parses one or more concatenated PEM certificates. */
    public static List<X509Certificate> parseCertificateChainPem(String pem) {
        try {
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            List<X509Certificate> out = new ArrayList<>();
            for (var c : cf.generateCertificates(new ByteArrayInputStream(pem.getBytes(StandardCharsets.US_ASCII)))) {
                out.add((X509Certificate) c);
            }
            return out;
        } catch (CertificateException e) {
            throw new IllegalArgumentException("Failed to parse X.509 certificate chain PEM", e);
        }
    }
}
