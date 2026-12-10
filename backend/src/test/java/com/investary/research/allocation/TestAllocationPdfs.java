package com.investary.research.allocation;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;

/**
 * Builds synthetic allocation-report PDFs laid out like the TCBS weekly report (real reports are never committed). Text
 * uses Liberation Sans from PDFBox, which covers Vietnamese.
 */
public final class TestAllocationPdfs {

    private TestAllocationPdfs() {
    }

    /** A positioned text run; {@code y} is measured from the top of the page. */
    public record Text(String text, float x, float y) {
    }

    /**
     * @param date  "dd/MM/yyyy"
     * @param stock e.g. "70–80%"
     * @param cash  e.g. "20–30%"
     * @param chart week label ("dd/MM") and range per chart column, oldest first; empty for a report without a chart
     */
    public static byte[] report(String date, String stance, String stock, String cash, List<String[]> chart) {
        List<Text> texts = new ArrayList<>(List.of(
                new Text("BÁO CÁO KHUYẾN NGHỊ PHÂN BỔ TIỀN MẶT — CỔ PHIẾU", 40, 40),
                new Text("Ngày " + date, 420, 40),
                new Text("KHUYẾN NGHỊ TỶ TRỌNG", 40, 70),
                new Text(stance, 40, 90),
                new Text("Thị trường biến động, giữ kỷ luật phân bổ.", 40, 106),
                new Text(stock, 60, 140),
                new Text("CỔ PHIẾU", 58, 151),
                new Text(cash, 170, 140),
                new Text("TIỀN MẶT", 168, 151),
                new Text("VN-Index", 40, 175),
                new Text("1.250,40 (-1,25% tuần) · RSI(14) 38,5", 100, 175)));
        if (!chart.isEmpty()) {
            texts.add(new Text("LỊCH SỬ KHUYẾN NGHỊ", 40, 200));
            for (int i = 0; i < chart.size(); i++) {
                float x = 60 + 64 * i;
                texts.add(new Text(chart.get(i)[1], x, 265));
                texts.add(new Text(chart.get(i)[0], x + 3, 305));
            }
        }
        texts.add(new Text("YẾU TỐ ỦNG HỘ", 40, 330));
        return pdf(texts);
    }

    /** A one-page PDF with these runs. */
    public static byte[] pdf(List<Text> texts) {
        try (PDDocument document = new PDDocument()) {
            PDType0Font font;
            try (InputStream in = PDDocument.class.getResourceAsStream("/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf")) {
                font = PDType0Font.load(document, in);
            }
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            float height = page.getMediaBox().getHeight();
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                for (Text text : texts) {
                    content.beginText();
                    content.setFont(font, 9);
                    content.newLineAtOffset(text.x(), height - text.y());
                    content.showText(text.text());
                    content.endText();
                }
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
