package com.bracits.easyJavaPdf.util;

import com.bracits.easyJavaPdf.exception.PdfGenerationException;
import com.itextpdf.kernel.pdf.EncryptionConstants;
import com.itextpdf.kernel.pdf.PdfWriter;
import com.itextpdf.kernel.pdf.WriterProperties;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Creates iText {@link PdfWriter}s, encrypted when a password is given. Shared by every code path
 * that writes a final PDF so they all apply the same protection settings.
 */
public final class PdfWriterFactory {

    private PdfWriterFactory() {
    }

    public static boolean hasPassword(String password) {
        return password != null && !password.trim().isEmpty();
    }

    public static PdfWriter create(OutputStream outputStream, String password) {
        try {
            if (hasPassword(password)) {
                return new PdfWriter(outputStream, new WriterProperties().setStandardEncryption(
                        password.getBytes(StandardCharsets.UTF_8), null,
                        EncryptionConstants.ALLOW_PRINTING, EncryptionConstants.ENCRYPTION_AES_256));
            }
            return new PdfWriter(outputStream);
        } catch (Exception e) {
            throw new PdfGenerationException("Failed to create PDF writer", e);
        }
    }
}
