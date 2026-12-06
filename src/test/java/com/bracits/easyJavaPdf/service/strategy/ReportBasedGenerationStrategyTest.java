package com.bracits.easyJavaPdf.service.strategy;

import com.bracits.easyJavaPdf.dto.PdfGenerationRequest;
import com.bracits.easyJavaPdf.dto.PdfResponse;
import com.bracits.easyJavaPdf.model.PageOrientation;
import com.bracits.easyJavaPdf.exception.ValidationException;
import com.bracits.easyJavaPdf.service.PdfConcatenationService;
import com.bracits.easyJavaPdf.service.PdfGenerator;
import com.bracits.easyJavaPdf.service.ReportTemplateDescriptor;
import com.bracits.easyJavaPdf.service.ReportTemplateService;
import com.bracits.easyJavaPdf.service.TemplateRenderingService;
import com.bracits.easyJavaPdf.util.TempFileManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ReportBasedGenerationStrategyTest {

    @Mock
    private PdfGenerator pdfGenerator;

    @Mock
    private ReportTemplateService reportTemplateService;

    @Mock
    private TempFileManager tempFileManager;

    @Mock
    private TemplateRenderingService templateRenderingService;

    @TempDir
    Path tempDir;

    private PdfGenerationHelper helper;
    private ReportBasedGenerationStrategy strategy;

    @BeforeEach
    void setUp() {
        helper = new PdfGenerationHelper(tempFileManager, templateRenderingService);
        strategy = new ReportBasedGenerationStrategy(pdfGenerator, helper, reportTemplateService,
                new PdfConcatenationService(), 500);
        doNothing().when(tempFileManager).registerForCleanup(any(Path.class));
    }

    @Test
    void generateCreatesPdfUsingTemplateAndAssets() throws Exception {
        Path workingDir = tempDir.resolve("reportWork");
        Files.createDirectories(workingDir);

        Path htmlFile = workingDir.resolve("transcript/transcript.html");
        Files.createDirectories(htmlFile.getParent());
        String templateContent = "<html><body>[[${portfolioInfo.name}]]</body></html>";
        Files.writeString(htmlFile, templateContent, StandardCharsets.UTF_8);

        Path cssFile = workingDir.resolve("transcript/style.css");
        Files.createDirectories(cssFile.getParent());
        Files.writeString(cssFile, "body { font-family: Arial; }", StandardCharsets.UTF_8);

        ReportTemplateDescriptor descriptor = new ReportTemplateDescriptor(
                "transcript/transcript",
                htmlFile,
                List.of(htmlFile, cssFile),
                List.of()
        );

        when(tempFileManager.createTempDirectory(startsWith("pdf-report"))).thenReturn(workingDir);
        when(reportTemplateService.prepareTemplate(eq("transcript"), isNull(), eq(workingDir))).thenReturn(descriptor);

        List<Map<String, Object>> models = List.of(Map.of("portfolioInfo", Map.of("name", "Alice")));
        when(templateRenderingService.resolveModelCollection(any())).thenReturn(models);
        when(templateRenderingService.renderTemplate(eq(templateContent), eq(models.get(0)), eq(false)))
                .thenReturn("<html><body>Alice</body></html>");

        byte[] pdfBytes = new byte[]{1, 2, 3};
        when(pdfGenerator.generatePdf(eq(htmlFile), eq(cssFile), isNull(), isNull(), isNull(), anyList(), isNull(), anyString(), eq(PageOrientation.PORTRAIT), eq(false)))
                .thenReturn(pdfBytes);

        PdfGenerationRequest request = new PdfGenerationRequest();
        request.setReport("transcript");
        request.setData("{\"portfolioInfo\":{\"name\":\"Alice\"}}");

        PdfResponse response = strategy.generate(request, PageOrientation.PORTRAIT);

        assertArrayEquals(pdfBytes, response.getContent());
        assertEquals(3L, response.getContentLength());
        assertEquals("transcript.pdf", response.getFileName());
        assertEquals("attachment", response.getDisposition());

        String renderedContent = Files.readString(htmlFile, StandardCharsets.UTF_8);
        assertEquals("<html><body>Alice</body></html>", renderedContent);

        verify(templateRenderingService).renderTemplate(eq(templateContent), eq(models.get(0)), eq(false));
        verify(pdfGenerator).generatePdf(eq(htmlFile), eq(cssFile), isNull(), isNull(), isNull(), anyList(), isNull(), anyString(), eq(PageOrientation.PORTRAIT), eq(false));
    }

    @Test
    void supportsReturnsTrueWhenReportNamePresent() {
        PdfGenerationRequest request = new PdfGenerationRequest();
        request.setReport("certificate");

        assertTrue(strategy.supports(request));
        assertEquals(10, strategy.getPriority());
    }

    @Test
    void generateIncludesUploadedFontAssets() throws Exception {
        Path workingDir = tempDir.resolve("reportFonts");
        Files.createDirectories(workingDir);

        Path htmlFile = workingDir.resolve("letter/letter.html");
        Files.createDirectories(htmlFile.getParent());
        Files.writeString(htmlFile, "<html>Letter</html>", StandardCharsets.UTF_8);

        ReportTemplateDescriptor descriptor = new ReportTemplateDescriptor(
                "letter/letter",
                htmlFile,
                List.of(htmlFile),
                List.of()
        );

        when(tempFileManager.createTempDirectory(startsWith("pdf-report"))).thenReturn(workingDir);
        when(reportTemplateService.prepareTemplate(eq("letter"), isNull(), eq(workingDir))).thenReturn(descriptor);
        when(templateRenderingService.resolveModelCollection(any())).thenReturn(List.of(Map.of()));
        when(templateRenderingService.renderTemplate(anyString(), anyMap(), anyBoolean())).thenReturn("<html>Letter</html>");

        byte[] pdfBytes = new byte[]{4, 5};
        when(pdfGenerator.generatePdf(any(), any(), any(), any(), any(), anyList(), any(), anyString(), any(PageOrientation.class), anyBoolean()))
                .thenReturn(pdfBytes);

        MultipartFile fontAsset = mock(MultipartFile.class);
        when(fontAsset.isEmpty()).thenReturn(false);
        when(fontAsset.getOriginalFilename()).thenReturn("custom.ttf");
        when(fontAsset.getBytes()).thenReturn("font".getBytes(StandardCharsets.UTF_8));

        PdfGenerationRequest request = new PdfGenerationRequest();
        request.setReport("letter");
        request.setAsset(List.of(fontAsset));

        PdfResponse response = strategy.generate(request, PageOrientation.PORTRAIT);

        assertArrayEquals(pdfBytes, response.getContent());
        verify(pdfGenerator).generatePdf(any(Path.class), any(Path.class), any(), any(), any(), argThat(list -> list.stream().anyMatch(path -> path.getFileName().toString().equals("custom.ttf"))), any(), anyString(), any(PageOrientation.class), anyBoolean());
    }


    @Test
    void multiRecordDataSetRendersEachRecordAsItsOwnPdfAndMergesThem() throws Exception {
        Path workingDir = tempDir.resolve("multi");
        Path htmlFile = workingDir.resolve("gradesheet/sheet.html");
        Files.createDirectories(htmlFile.getParent());
        String templateContent = "<html>[[${name}]]</html>";
        Files.writeString(htmlFile, templateContent, StandardCharsets.UTF_8);

        ReportTemplateDescriptor descriptor = new ReportTemplateDescriptor(
                "gradesheet/sheet", htmlFile, List.of(htmlFile), List.of());
        when(tempFileManager.createTempDirectory(startsWith("pdf-report"))).thenReturn(workingDir);
        when(reportTemplateService.prepareTemplate(eq("gradesheet"), isNull(), eq(workingDir))).thenReturn(descriptor);

        List<Map<String, Object>> models = List.of(
                Map.of("name", "Alice"), Map.of("name", "Bob"), Map.of("name", "Chitra"));
        when(templateRenderingService.resolveModelCollection(any())).thenReturn(models);
        when(templateRenderingService.renderTemplate(eq(templateContent), anyMap(), eq(false)))
                .thenAnswer(inv -> "<html>" + ((Map<?, ?>) inv.getArgument(1)).get("name") + "</html>");

        // Each record's PDF has 2 pages; the generator must see one HTML file per record.
        List<String> renderedPerCall = new java.util.ArrayList<>();
        when(pdfGenerator.generatePdf(any(Path.class), any(), any(), any(), any(), anyList(), any(), anyString(), any(PageOrientation.class), anyBoolean()))
                .thenAnswer(inv -> {
                    renderedPerCall.add(Files.readString(inv.getArgument(0), StandardCharsets.UTF_8));
                    return pdfWithPages(2);
                });

        PdfGenerationRequest request = new PdfGenerationRequest();
        request.setReport("gradesheet");
        request.setData_set("[{},{},{}]");
        request.setPassword("s3cret");

        PdfResponse response = strategy.generate(request, PageOrientation.PORTRAIT);

        assertEquals(List.of("<html>Alice</html>", "<html>Bob</html>", "<html>Chitra</html>"), renderedPerCall);
        // Parts are rendered without the password; it is applied once to the merged output.
        verify(pdfGenerator, times(3)).generatePdf(any(Path.class), any(), any(), any(), any(), anyList(), isNull(), anyString(), any(PageOrientation.class), anyBoolean());
        try (org.apache.pdfbox.pdmodel.PDDocument merged =
                     org.apache.pdfbox.Loader.loadPDF(response.getContent(), "s3cret")) {
            assertEquals(6, merged.getNumberOfPages());
            assertTrue(merged.isEncrypted());
        }
        // The template file itself is left as the raw template (records use sibling files).
        assertEquals(templateContent, Files.readString(htmlFile, StandardCharsets.UTF_8));
    }

    @Test
    void dataSetLargerThanTheConfiguredMaximumIsRejected() {
        strategy = new ReportBasedGenerationStrategy(pdfGenerator, helper, reportTemplateService,
                new PdfConcatenationService(), 2);
        when(templateRenderingService.resolveModelCollection(any()))
                .thenReturn(List.of(Map.of(), Map.of(), Map.of()));

        PdfGenerationRequest request = new PdfGenerationRequest();
        request.setReport("gradesheet");

        ValidationException e = assertThrows(ValidationException.class,
                () -> strategy.generate(request, PageOrientation.PORTRAIT));
        assertTrue(e.getMessage().contains("maximum per request is 2"));
        verifyNoInteractions(pdfGenerator);
    }

    private static byte[] pdfWithPages(int pages) throws java.io.IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try (com.itextpdf.kernel.pdf.PdfDocument doc =
                     new com.itextpdf.kernel.pdf.PdfDocument(new com.itextpdf.kernel.pdf.PdfWriter(out))) {
            for (int i = 0; i < pages; i++) {
                doc.addNewPage();
            }
        }
        return out.toByteArray();
    }
}
