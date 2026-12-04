package com.chengukargbo.careeros.materials;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.profile.ApplicantProfile;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.*;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

import java.io.*;
import java.util.*;

@Component
public class CoverLetterArtifactRenderer {
    public static final String PDF = "application/pdf",
            DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            PDF_VERSION = "pdfbox-1";

    public record Artifact(
            byte[] bytes,
            String mimeType,
            String extension,
            String rendererVersion,
            int pageCount,
            String extractedText) {}

    public Artifact pdf(String text, ApplicantProfile profile, long maximumBytes) {
        try (PDDocument doc = new PDDocument();
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.setDocumentId(
                    (long)
                            Objects.hash(
                                    text,
                                    profile.getFirstName(),
                                    profile.getLastName(),
                                    profile.getEmail(),
                                    profile.getPhone()));
            PDPage page = new PDPage(PDRectangle.LETTER);
            doc.addPage(page);
            PDFont regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA),
                    bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            float margin = 72,
                    width = page.getMediaBox().getWidth() - 144,
                    y = page.getMediaBox().getHeight() - 72;
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                y =
                        line(
                                cs,
                                bold,
                                12,
                                margin,
                                y,
                                (profile.getFirstName() + " " + profile.getLastName()).trim());
                String contact =
                        java.util.stream.Stream.of(profile.getEmail(), profile.getPhone())
                                .filter(Objects::nonNull)
                                .filter(v -> !v.isBlank())
                                .reduce((a, b) -> a + " | " + b)
                                .orElse("");
                if (!contact.isBlank()) {
                    y = line(cs, regular, 10, margin, y - 3, contact);
                }
                y -= 18;
                for (String paragraph : text.split("\\n\\n")) {
                    for (String explicitLine : paragraph.split("\\n")) {
                        for (String wrapped : wrap(explicitLine, regular, 10.5f, width)) {
                            if (y < 72) {
                                throw new BusinessValidationException(
                                        "Cover Letter does not fit the one-page PDF policy");
                            }
                            y = line(cs, regular, 10.5f, margin, y, wrapped);
                        }
                    }
                    y -= 9;
                }
            }
            doc.getDocumentInformation().setTitle("Cover Letter");
            doc.getDocumentInformation().setAuthor("");
            doc.save(out);
            byte[] bytes = out.toByteArray();
            if (bytes.length > maximumBytes) {
                throw new BusinessValidationException(
                        "Generated Cover Letter exceeds the provider file-size limit");
            }
            try (PDDocument reopened = Loader.loadPDF(bytes)) {
                String extracted = new PDFTextStripper().getText(reopened);
                if (reopened.getNumberOfPages() != 1
                        || extracted.isBlank()
                        || !extracted.contains("Dear Hiring Team")) {
                    throw new BusinessValidationException(
                            "Generated Cover Letter PDF validation failed");
                }
                return new Artifact(
                        bytes, PDF, "pdf", PDF_VERSION, reopened.getNumberOfPages(), extracted);
            }
        } catch (BusinessValidationException e) {
            throw e;
        } catch (IOException | IllegalArgumentException e) {
            throw new BusinessValidationException("Generated Cover Letter PDF validation failed");
        }
    }

    private float line(
            PDPageContentStream cs, PDFont font, float size, float x, float y, String value)
            throws IOException {
        if (font.getStringWidth(value) / 1000 * size > 468) {
            throw new BusinessValidationException("Cover Letter text exceeds the PDF line width");
        }
        cs.beginText();
        cs.setFont(font, size);
        cs.newLineAtOffset(x, y);
        cs.showText(value);
        cs.endText();
        return y - size - 3;
    }

    private List<String> wrap(String text, PDFont font, float size, float width)
            throws IOException {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.trim().split("\\s+")) {
            String next = line.isEmpty() ? word : line + " " + word;
            if (font.getStringWidth(next) / 1000 * size > width && !line.isEmpty()) {
                lines.add(line.toString());
                line.setLength(0);
                line.append(word);
            } else {
                if (!line.isEmpty()) {
                    line.append(' ');
                }
                line.append(word);
            }
        }
        if (!line.isEmpty()) {
            lines.add(line.toString());
        }
        return lines;
    }
}
