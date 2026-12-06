package com.bracits.easyJavaPdf.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * DTO for PDF generation requests containing all necessary parameters
 * for converting HTML content to PDF with optional styling and assets.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class PdfGenerationRequest {

    /**
     * The main HTML file to convert to PDF (optional if htmlContent is provided)
     */
    private MultipartFile html;

    /**
     * Optional CSS file for styling the HTML content
     */
    private MultipartFile style;

    /**
     * Optional CSS content as string (alternative to cssFile)
     */
    private String cssContent;

    /**
     * Optional HTML content as string (alternative to htmlFile)
     */
    private String htmlContent;

    /**
     * Optional header HTML file for PDF header
     */
    private MultipartFile headerFile;

    /**
     * Optional footer HTML file for PDF footer
     */
    private MultipartFile footerFile;

    /**
     * Optional Bengali footer HTML file for multilingual support
     */
    private MultipartFile banglaFooter;

    /**
     * Optional list of asset files (fonts, images, etc.)
     */
    private List<MultipartFile> asset;

    /**
     * Optional named report template stored in the classpath
     */
    private String report;

    /**
     * Optional JSON payload providing model variables for a report template
     */
    private String data;

    /**
     * Optional JSON array providing model variables for multiple report instances. Each element
     * is rendered as its own PDF (own page counter) and the results are merged in order.
     */
    @JsonAlias("data_set")
    private String dataSet;

    /**
     * Optional password for PDF encryption
     */
    private String password;

    /**
     * Flag to enable JavaScript execution during HTML conversion
     */
    private boolean jsEnable;

    /**
     * Forces browser-based rendering pipeline with no HTML/CSS sanitization
     */
    private boolean forceBrowserMode;

    /**
     * Flag indicating whether the provided HTML should be processed as a Thymeleaf template
     */
    private boolean thymeleafTemplate;

    /**
     * Optional JSON payload describing the data model for rendering Thymeleaf templates
     */
    private String dataModel;

    /**
     * Optional JSON file containing the data model for rendering Thymeleaf templates
     */
    private MultipartFile dataModelFile;

    /**
     * Optional page orientation hint (PORTRAIT, LANDSCAPE, INVERTED_PORTRAIT, SEASCAPE)
     */
    private String pageOrientation;

    /**
     * Optional chunk size in MB for Chromium chunked renderer. If null, defaults are used.
     */
    private Integer chunkSizeMb;

    /**
     * Optional parallelism (number of chunks processed concurrently) for Chromium chunked renderer.
     * If null, defaults are used; set to 1 for strict low-memory mode.
     */
    private Integer parallelism;

    /**
     * Optional renderer selection (itext, chromium, puppeteer)
     * Overrides the default renderer configured in application.properties
     * - "itext": Use iText library for PDF generation (default)
     * - "chromium" or "puppeteer": Use headless Chromium/Puppeteer for rendering
     */
    private String renderer;

    /**
     * Optional toggle for auto fit-to-width. Playwright renderer only. Ignored by
     * renderer=chromium (relies on Chromium's own print shrink-to-fit) and renderer=itext
     * (always applies its Chromium-parity column fitting).
     */
    private Boolean fitToWidth;

    /**
     * Optional explicit print scale override (0.1-2.0; itext clamps to at most 1.0). Honored by
     * the itext, chromium and playwright renderers; when set it replaces any automatic fitting.
     */
    private Double scale;

    /**
     * Optional named asset folder stored under classpath:/templates, copied flat
     * alongside the resolved report's HTML file (Python's `template` parameter)
     */
    private String template;

    /**
     * Optional response file name, written to the Content-Disposition header (Python's `file_name`)
     */
    private String fileName;

    /**
     * Optional Content-Disposition type: "inline" or "attachment" (Python's `disposition`).
     * When absent the response stays "attachment", as before this field existed.
     */
    private String disposition;

    /**
     * Binding alias: Spring matches multipart/form field names to JavaBean property names,
     * so a field literally named "file_name" needs a "file_name" write property to bind.
     */
    public void setFile_name(String fileName) {
        this.fileName = fileName;
    }

    /**
     * Binding alias for the multipart/form field "data_set" (Python's name for it). The
     * {@code @JsonAlias} on {@link #dataSet} only applies to JSON bodies, not form binding.
     */
    public void setData_set(String dataSet) {
        this.dataSet = dataSet;
    }
}