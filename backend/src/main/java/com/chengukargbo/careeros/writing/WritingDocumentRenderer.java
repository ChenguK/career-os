package com.chengukargbo.careeros.writing;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.materials.CoverLetterArtifactRenderer;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.*;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.*;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.*;
import org.springframework.stereotype.Component;

import java.io.*;
import java.util.*;
import java.util.zip.*;

@Component
public class WritingDocumentRenderer {
    public static final String PDF_VERSION = "writing-pdfbox-1", DOCX_VERSION = "writing-poi-1";

    public record Result(
            byte[] bytes,
            String mime,
            String extension,
            String version,
            int pages,
            String extractedText) {}

    public Result render(String text, WritingArtifact.Format format, long max) {
        return format == WritingArtifact.Format.PDF ? pdf(text, max) : docx(text, max);
    }

    private Result pdf(String text, long max) {
        try (PDDocument doc = new PDDocument();
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDFont font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            PDPage page = new PDPage(PDRectangle.LETTER);
            doc.addPage(page);
            PDPageContentStream cs = new PDPageContentStream(doc, page);
            float x = 72, y = 720, size = 11, width = 468;
            for (String raw : text.replace("\r\n", "\n").split("\n", -1)) {
                List<String> lines = raw.isEmpty() ? List.of("") : wrap(raw, font, size, width);
                for (String line : lines) {
                    if (y < 72) {
                        cs.close();
                        page = new PDPage(PDRectangle.LETTER);
                        doc.addPage(page);
                        cs = new PDPageContentStream(doc, page);
                        y = 720;
                    }
                    if (!line.isEmpty()) {
                        cs.beginText();
                        cs.setFont(font, size);
                        cs.newLineAtOffset(x, y);
                        cs.showText(line);
                        cs.endText();
                    }
                    y -= 15;
                }
            }
            cs.close();
            doc.setDocumentId((long) text.hashCode());
            doc.save(out);
            byte[] bytes = out.toByteArray();
            validateSize(bytes, max);
            try (PDDocument check = Loader.loadPDF(bytes)) {
                String extracted = new PDFTextStripper().getText(check);
                if (check.getNumberOfPages() < 1 || extracted.isBlank()) {
                    throw invalid("Generated PDF validation failed");
                }
                return new Result(
                        bytes,
                        CoverLetterArtifactRenderer.PDF,
                        "pdf",
                        PDF_VERSION,
                        check.getNumberOfPages(),
                        extracted);
            }
        } catch (BusinessValidationException e) {
            throw e;
        } catch (Exception e) {
            throw invalid("Generated PDF validation failed");
        }
    }

    private Result docx(String text, long max) {
        try (XWPFDocument doc = new XWPFDocument();
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CTSectPr section = doc.getDocument().getBody().addNewSectPr();
            CTPageMar margin = section.addNewPgMar();
            margin.setTop(1440);
            margin.setBottom(1440);
            margin.setLeft(1440);
            margin.setRight(1440);
            for (String line : text.replace("\r\n", "\n").split("\n", -1)) {
                XWPFParagraph p = doc.createParagraph();
                p.setSpacingAfter(0);
                XWPFRun run = p.createRun();
                run.setFontFamily("Arial");
                run.setFontSize(11);
                run.setText(line);
            }
            doc.getProperties().getCoreProperties().setTitle("Application Writing");
            doc.write(out);
            byte[] bytes = deterministicZip(out.toByteArray());
            validateSize(bytes, max);
            try (XWPFDocument check = new XWPFDocument(new ByteArrayInputStream(bytes))) {
                String extracted =
                        check.getParagraphs().stream()
                                .map(XWPFParagraph::getText)
                                .reduce("", (a, b) -> a + "\n" + b);
                if (extracted.isBlank()) {
                    throw invalid("Generated DOCX validation failed");
                }
                return new Result(
                        bytes,
                        CoverLetterArtifactRenderer.DOCX,
                        "docx",
                        DOCX_VERSION,
                        1,
                        extracted);
            }
        } catch (BusinessValidationException e) {
            throw e;
        } catch (Exception e) {
            throw invalid("Generated DOCX validation failed");
        }
    }

    private byte[] deterministicZip(byte[] source) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(source));
                ZipOutputStream zip = new ZipOutputStream(out)) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                ZipEntry stable = new ZipEntry(entry.getName());
                stable.setTime(0);
                zip.putNextEntry(stable);
                byte[] value = in.readAllBytes();
                if ("docProps/core.xml".equals(entry.getName())) {
                    String xml =
                            new String(value, java.nio.charset.StandardCharsets.UTF_8)
                                    .replaceAll(
                                            "(<dcterms:(?:created|modified)[^>]*>)[^<]*(</dcterms:(?:created|modified)>)",
                                            "$1" + "2000-01-01T00:00:00Z" + "$2");
                    value = xml.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                }
                zip.write(value);
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private List<String> wrap(String raw, PDFont font, float size, float width) throws IOException {
        List<String> out = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : raw.split("\\s+")) {
            String next = line.isEmpty() ? word : line + " " + word;
            if (font.getStringWidth(next) / 1000 * size > width && !line.isEmpty()) {
                out.add(line.toString());
                line.setLength(0);
                line.append(word);
            } else {
                if (!line.isEmpty()) {
                    line.append(' ');
                }
                line.append(word);
            }
        }
        out.add(line.toString());
        return out;
    }

    private void validateSize(byte[] bytes, long max) {
        if (bytes.length > max) {
            throw invalid("Generated document exceeds the provider file-size limit");
        }
    }

    private BusinessValidationException invalid(String m) {
        return new BusinessValidationException(m);
    }
}
