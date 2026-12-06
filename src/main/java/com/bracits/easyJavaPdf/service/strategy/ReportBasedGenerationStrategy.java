package com.bracits.easyJavaPdf.service.strategy;

import com.bracits.easyJavaPdf.dto.PdfGenerationRequest;
import com.bracits.easyJavaPdf.dto.PdfResponse;
import com.bracits.easyJavaPdf.exception.ValidationException;
import com.bracits.easyJavaPdf.model.PageOrientation;
import com.bracits.easyJavaPdf.service.PdfConcatenationService;
import com.bracits.easyJavaPdf.service.PdfGenerator;
import com.bracits.easyJavaPdf.service.ReportTemplateDescriptor;
import com.bracits.easyJavaPdf.service.ReportTemplateService;
import com.bracits.easyJavaPdf.service.TemplateRenderingService;
import com.bracits.easyJavaPdf.service.renderer.RendererTuning;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;

/**
 * Strategy for generating PDFs from named report templates.
 * Handles scenarios where users specify a template name with data payload.
 *
 * <p>With a multi-record {@code data_set}, every record is rendered and converted to its own PDF,
 * and the PDFs are then concatenated (Python's {@code get_multi_report_pdf}). Each record is
 * therefore a separate document as far as the renderer is concerned, so CSS
 * {@code counter(page)} / {@code counter(pages)} (and iText footer handlers) restart per record:
 * three 2-page gradesheets read 1/2, 2/2, 1/2, 2/2, 1/2, 2/2 — never "of 6".
 */
@Component
public class ReportBasedGenerationStrategy implements PdfGenerationStrategy {

    private static final Logger logger = LoggerFactory.getLogger(ReportBasedGenerationStrategy.class);

    private final PdfGenerator pdfGenerator;
    private final PdfGenerationHelper helper;
    private final ReportTemplateService reportTemplateService;
    private final PdfConcatenationService pdfConcatenationService;
    private final int maxDataSetSize;

    public ReportBasedGenerationStrategy(PdfGenerator pdfGenerator,
                                        PdfGenerationHelper helper,
                                        ReportTemplateService reportTemplateService,
                                        PdfConcatenationService pdfConcatenationService,
                                        @Value("${pdf.report.max-data-set-size:500}") int maxDataSetSize) {
        this.pdfGenerator = pdfGenerator;
        this.helper = helper;
        this.reportTemplateService = reportTemplateService;
        this.pdfConcatenationService = pdfConcatenationService;
        this.maxDataSetSize = maxDataSetSize;
    }

    private RendererTuning buildTuning(PdfGenerationRequest request) {
        if (request.getChunkSizeMb() == null && request.getParallelism() == null
                && request.getFitToWidth() == null && request.getScale() == null) {
            return null;
        }
        return RendererTuning.builder()
                .chunkSizeMb(request.getChunkSizeMb())
                .parallelism(request.getParallelism())
                .fitToWidth(request.getFitToWidth())
                .scale(request.getScale())
                .build();
    }

    @Override
    public boolean supports(PdfGenerationRequest request) {
        // Supports requests with a report template name
        return StringUtils.hasText(request.getReport());
    }

    @Override
    public int getPriority() {
        return 10; // Highest priority
    }

    @Override
    public PdfResponse generate(PdfGenerationRequest request, PageOrientation orientation)
            throws IOException, InterruptedException, ExecutionException {

        logger.debug("Using report-based PDF generation with template: {}", request.getReport());

        // Parse (and size-check) the data before any template work, so bad input fails fast.
        TemplateRenderingService renderingService = helper.getTemplateRenderingService();
        List<Map<String, Object>> models = renderingService.resolveModelCollection(request);
        if (models.size() > maxDataSetSize) {
            throw new ValidationException("data_set has " + models.size()
                    + " records; the maximum per request is " + maxDataSetSize);
        }

        Path requestTempDir = helper.getTempFileManager().createTempDirectory("pdf-report");
        logger.debug("Created report temp directory: {}", requestTempDir);

        try {
            // Prepare template and copy assets
            ReportTemplateDescriptor descriptor = reportTemplateService.prepareTemplate(
                    request.getReport(), request.getTemplate(), requestTempDir);
            registerCopiedResources(descriptor);

            // Collect font files
            List<Path> fontFiles = new ArrayList<>(descriptor.fontFiles());

            // Add additional uploaded assets next to the HTML file (not the temp root): the report
            // lives in a subfolder (e.g. admission/id-card.html) and its relative <img src> values
            // resolve against that folder, same as the template's own assets.
            Path assetDir = descriptor.htmlFile().getParent();
            if (request.getAsset() != null) {
                for (MultipartFile assetFile : request.getAsset()) {
                    String originalName = assetFile.getOriginalFilename();
                    String assetFileName = (originalName != null && !originalName.isEmpty())
                            ? originalName : "asset_" + System.currentTimeMillis();
                    Path assetPath = helper.saveMultipartFileToDirectory(assetFile, assetDir, assetFileName);
                    if (assetPath != null && helper.isFontFile(assetFileName)) {
                        fontFiles.add(assetPath);
                    }
                }
            }

            // dbTemplateName is set only when ReportTemplateService found this report's key in
            // the database (see planning-db-templates.md) — in that case descriptor.htmlFile()
            // has no content on disk yet (it is written below), so it must be rendered by name
            // through ReportTemplateResolver rather than read back as inline HTML. The raw
            // classpath template is read once, before any rendered output overwrites it.
            String rawTemplate = descriptor.dbTemplateName() != null
                    ? null
                    : Files.readString(descriptor.htmlFile(), StandardCharsets.UTF_8);

            // Everything below is shared by every record of a multi-record request.
            RenderSettings settings = new RenderSettings(
                    resolveCssFile(descriptor, requestTempDir),
                    extractFileContent(request.getHeaderFile()),
                    extractFileContent(request.getFooterFile()),
                    extractFileContent(request.getBanglaFooter()),
                    fontFiles,
                    (request.isJsEnable() || request.isForceBrowserMode()) ? "true" : "false",
                    orientation,
                    request.isForceBrowserMode(),
                    request.getRenderer(),
                    buildTuning(request));

            byte[] pdfBytes = models.size() == 1
                    ? generateSingleRecord(descriptor, rawTemplate, models.get(0), settings, request.getPassword())
                    : generateMultiRecord(descriptor, rawTemplate, models, settings, request.getPassword(),
                            requestTempDir);

            return PdfResponse.builder()
                    .content(pdfBytes)
                    .contentLength((long) pdfBytes.length)
                    .fileName(helper.buildResponseFileName(request.getFileName(), request.getReport()))
                    .disposition(helper.resolveDisposition(request.getDisposition()))
                    .build();

        } finally {
            logger.debug("Report request processing completed, temp directory will be cleaned up: {}",
                    requestTempDir);
        }
    }

    /**
     * One record: render into the template's own HTML file and convert it, password applied by
     * the generator — unchanged from before multi-record support.
     */
    private byte[] generateSingleRecord(ReportTemplateDescriptor descriptor, String rawTemplate,
                                        Map<String, Object> model, RenderSettings settings,
                                        String password) throws IOException {
        String renderedHtml = renderRecord(descriptor, rawTemplate, model);
        helper.logRenderedHtml("report", descriptor.templateName(), renderedHtml);
        Files.writeString(descriptor.htmlFile(), renderedHtml, StandardCharsets.UTF_8);
        return generatePdf(descriptor.htmlFile(), settings, password);
    }

    /**
     * Several records: each is rendered to its own HTML file beside the template (so relative
     * asset paths still resolve), converted to its own unencrypted PDF, and written to disk to
     * keep memory flat. The parts are then concatenated in data_set order and the password is
     * applied once to the merged document. Runs sequentially on the calling worker thread: no
     * nested async (see PdfService on the starvation deadlock that caused).
     */
    private byte[] generateMultiRecord(ReportTemplateDescriptor descriptor, String rawTemplate,
                                       List<Map<String, Object>> models, RenderSettings settings,
                                       String password, Path requestTempDir) throws IOException {
        int total = models.size();
        logger.info("Multi-record report '{}': rendering {} record(s) as separate documents",
                descriptor.templateName(), total);
        long startTime = System.currentTimeMillis();

        Path htmlFile = descriptor.htmlFile();
        String baseName = stripExtension(htmlFile.getFileName().toString());
        List<Path> parts = new ArrayList<>(total);

        for (int i = 0; i < total; i++) {
            int recordNo = i + 1;
            String renderedHtml = renderRecord(descriptor, rawTemplate, models.get(i));
            helper.logRenderedHtml("report", descriptor.templateName() + " record " + recordNo, renderedHtml);

            Path recordHtml = htmlFile.resolveSibling(baseName + "-record-" + recordNo + ".html");
            Files.writeString(recordHtml, renderedHtml, StandardCharsets.UTF_8);
            helper.getTempFileManager().registerForCleanup(recordHtml);

            // No password per part: encrypted parts could not be merged.
            byte[] partBytes = generatePdf(recordHtml, settings, null);

            Path partPdf = requestTempDir.resolve(baseName + "-record-" + recordNo + ".pdf");
            Files.write(partPdf, partBytes);
            helper.getTempFileManager().registerForCleanup(partPdf);
            parts.add(partPdf);
            logger.debug("Rendered record {}/{} ({} bytes)", recordNo, total, partBytes.length);
        }

        byte[] merged = pdfConcatenationService.concatenate(parts, password);
        logger.info("Multi-record report '{}' completed: {} record(s) in {} ms, {} bytes",
                descriptor.templateName(), total, System.currentTimeMillis() - startTime, merged.length);
        return merged;
    }

    private String renderRecord(ReportTemplateDescriptor descriptor, String rawTemplate,
                                Map<String, Object> model) {
        TemplateRenderingService renderingService = helper.getTemplateRenderingService();
        return descriptor.dbTemplateName() != null
                ? renderingService.renderNamedTemplate(descriptor.dbTemplateName(), model)
                : renderingService.renderTemplate(rawTemplate, model, false);
    }

    private static String stripExtension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }

    private void registerCopiedResources(ReportTemplateDescriptor descriptor) {
        if (descriptor == null || descriptor.copiedResources() == null) {
            return;
        }

        for (Path path : descriptor.copiedResources()) {
            if (path != null) {
                helper.getTempFileManager().registerForCleanup(path);
            }
        }
    }

    private Path resolveCssFile(ReportTemplateDescriptor descriptor, Path workingDir) throws IOException {
        if (descriptor != null && descriptor.copiedResources() != null) {
            for (Path path : descriptor.copiedResources()) {
                if (helper.isCssFile(path)) {
                    return path;
                }
            }
        }

        return helper.createPlaceholderCss(workingDir);
    }

    private String extractFileContent(MultipartFile file) throws IOException {
        if (file != null && !file.isEmpty()) {
            return new String(file.getBytes(), StandardCharsets.UTF_8);
        }
        return null;
    }

    /** Renderer inputs that are identical for every record of a request. */
    private record RenderSettings(Path cssFile, String headerHtml, String footerHtml,
                                  String banglaFooterHtml, List<Path> fontFiles, String jsEnable,
                                  PageOrientation orientation, boolean forceBrowserMode,
                                  String requestRenderer, RendererTuning tuning) {
    }

    private byte[] generatePdf(Path htmlFile, RenderSettings s, String password) {
        logger.info("Starting PDF generation for report: {} with renderer: {}",
                htmlFile, s.requestRenderer() != null ? s.requestRenderer() : "default");
        long startTime = System.currentTimeMillis();

        // Run synchronously on the calling worker thread (see FileBasedGenerationStrategy):
        // the previous nested supplyAsync(...).get() caused thread-pool starvation deadlock.
        byte[] pdfBytes;
        try {
            // Check if pdfGenerator is ITextPdfGenerator to use renderer-aware method
            if (pdfGenerator instanceof com.bracits.easyJavaPdf.service.ITextPdfGenerator itextGen) {
                pdfBytes = itextGen.generatePdf(htmlFile, s.cssFile(), s.headerHtml(), s.footerHtml(),
                        s.banglaFooterHtml(), s.fontFiles(), password, s.jsEnable(), s.orientation(),
                        s.forceBrowserMode(), s.requestRenderer(), s.tuning());
            } else {
                // Fallback to standard interface method
                pdfBytes = pdfGenerator.generatePdf(htmlFile, s.cssFile(), s.headerHtml(), s.footerHtml(),
                        s.banglaFooterHtml(), s.fontFiles(), password, s.jsEnable(), s.orientation(),
                        s.forceBrowserMode());
            }
        } catch (Exception e) {
            logger.error("PDF generation failed for report: {}", htmlFile, e);
            throw new RuntimeException("Failed to generate PDF from report: " + htmlFile, e);
        }

        long duration = System.currentTimeMillis() - startTime;
        logger.info("Report PDF generation completed successfully in {} ms, size: {} bytes",
                duration, pdfBytes.length);

        return pdfBytes;
    }
}
