package com.bracits.easyJavaPdf.service;

import com.bracits.easyJavaPdf.exception.PdfGenerationException;
import com.bracits.easyJavaPdf.util.PdfWriterFactory;
import com.itextpdf.kernel.pdf.PdfDocument;
import com.itextpdf.kernel.pdf.PdfReader;
import com.itextpdf.kernel.utils.PdfMerger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * Appends complete PDF documents one after another into a single PDF, then applies the optional
 * password once to the result (Python's {@code PdfMerger} + {@code encrypt_pdf}).
 *
 * <p>Used for multi-record reports: each record is rendered as its own document, so CSS
 * {@code counter(page)}/{@code counter(pages)} restart for every record, and only afterwards are
 * the documents joined. The parts must be unencrypted.
 */
@Service
public class PdfConcatenationService {

    private static final Logger logger = LoggerFactory.getLogger(PdfConcatenationService.class);

    public byte[] concatenate(List<Path> parts, String password) {
        if (parts == null || parts.isEmpty()) {
            throw new IllegalArgumentException("At least one PDF is required to concatenate");
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int totalPages = 0;
        try (PdfDocument target = new PdfDocument(PdfWriterFactory.create(out, password))) {
            PdfMerger merger = new PdfMerger(target);
            for (Path part : parts) {
                try (PdfDocument source = new PdfDocument(new PdfReader(part.toFile()))) {
                    int pages = source.getNumberOfPages();
                    merger.merge(source, 1, pages);
                    totalPages += pages;
                }
            }
        } catch (IOException e) {
            throw new PdfGenerationException("Failed to concatenate PDF documents", e);
        }

        logger.info("Concatenated {} PDF document(s) into {} page(s), {} bytes{}",
                parts.size(), totalPages, out.size(),
                PdfWriterFactory.hasPassword(password) ? " (encrypted)" : "");
        return out.toByteArray();
    }
}
