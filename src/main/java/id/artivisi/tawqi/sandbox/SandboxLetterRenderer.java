package id.artivisi.tawqi.sandbox;

import id.artivisi.tawqi.domain.SignaturePlacement;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

/**
 * Renders a one-page A4 letter as a client application would, with empty boxes reserved for
 * the signatures. Box 1 (right) takes the first signer and the QR code; box 2 (left) the second.
 */
final class SandboxLetterRenderer {

    static final SignaturePlacement BOX_1 = new SignaturePlacement(1, 345, 80, 200, 72);
    static final SignaturePlacement BOX_2 = new SignaturePlacement(1, 50, 80, 200, 72);

    private static final float MARGIN = 60;
    private static final float WIDTH = PDRectangle.A4.getWidth() - 2 * MARGIN;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.of("id", "ID"));

    private SandboxLetterRenderer() {
    }

    static byte[] render(String institution, SandboxPack.DocumentSeed d) {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            PDType1Font regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                float y = PDRectangle.A4.getHeight() - MARGIN;
                y = line(cs, bold, 15, institution, MARGIN, y);
                cs.moveTo(MARGIN, y + 4);
                cs.lineTo(MARGIN + WIDTH, y + 4);
                cs.stroke();
                y -= 18;
                y = line(cs, bold, 12, d.title().toUpperCase(Locale.ROOT), MARGIN, y);
                y = line(cs, regular, 10, "Nomor: " + d.letterNumber(), MARGIN, y);
                if (d.subject().identifier() == null) {
                    y = line(cs, regular, 10, "Kepada: " + d.subject().name(), MARGIN, y);
                }
                y -= 12;
                for (String paragraph : d.body()) {
                    for (String l : wrap(paragraph, regular, 11)) {
                        y = line(cs, regular, 11, l, MARGIN, y);
                    }
                    y -= 8;
                }
                if (d.subject().identifier() != null) {
                    y = line(cs, regular, 11, "Nama: " + d.subject().name(), MARGIN + 20, y);
                    y = line(cs, regular, 11, d.subject().identifierLabel() + ": " + d.subject().identifier(), MARGIN + 20, y);
                    y -= 8;
                }
                // The issue date sits right above the first signature box, as on a paper letter.
                line(cs, regular, 11, "Diterbitkan " + DATE.format(d.issueDate()),
                        BOX_1.x(), BOX_1.y() + BOX_1.height() + 14);
            }
            doc.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to render demo letter " + d.externalReference(), e);
        }
    }

    /** Stand-in appointment SK for a demo official: marked as demo data, naming the email. */
    static byte[] renderAppointmentSk(String institution, String position, SandboxPack.HolderSeed s) {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            PDType1Font regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                float y = PDRectangle.A4.getHeight() - MARGIN;
                y = line(cs, bold, 15, institution, MARGIN, y);
                y = line(cs, bold, 12, "SURAT KEPUTUSAN " + s.appointmentSkNumber() + " (DATA DEMO)", MARGIN, y - 18);
                y = line(cs, regular, 11, "Mengangkat " + s.displayName() + " (" + s.email() + ")", MARGIN, y - 12);
                y = line(cs, regular, 11, "sebagai " + position + ", " + DATE.format(s.termStart()) + " sampai "
                        + DATE.format(s.termEnd()) + ".", MARGIN, y);
                line(cs, regular, 11, "Ditetapkan " + DATE.format(s.appointmentSkDate()), MARGIN, y - 12);
            }
            doc.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to render demo SK " + s.appointmentSkNumber(), e);
        }
    }

    private static float line(PDPageContentStream cs, PDType1Font font, float size, String text, float x, float y)
            throws IOException {
        cs.beginText();
        cs.setFont(font, size);
        cs.newLineAtOffset(x, y);
        cs.showText(text);
        cs.endText();
        return y - size * 1.45f;
    }

    private static List<String> wrap(String text, PDType1Font font, float size) throws IOException {
        List<String> lines = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String word : text.split(" ")) {
            String candidate = current.isEmpty() ? word : current + " " + word;
            if (font.getStringWidth(candidate) / 1000 * size > WIDTH && !current.isEmpty()) {
                lines.add(current.toString());
                current = new StringBuilder(word);
            } else {
                current = new StringBuilder(candidate);
            }
        }
        if (!current.isEmpty()) {
            lines.add(current.toString());
        }
        return lines;
    }
}
