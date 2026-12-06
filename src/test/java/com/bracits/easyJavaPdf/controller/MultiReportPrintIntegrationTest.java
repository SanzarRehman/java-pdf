package com.bracits.easyJavaPdf.controller;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end check of multi-record reports through POST /api/v1.0/print: three 2-page
 * gradesheets must come back as 6 pages numbered 1/2, 2/2 per student — never "/ 6".
 */
@SpringBootTest
@AutoConfigureMockMvc
class MultiReportPrintIntegrationTest {

    private static final String REPORT = "test-multi/two-page";
    private static final String DATA_SET = """
            [{"name":"Alice","cgpa":"3.85","courses":[{"code":"CSE110","grade":"A"}]},
             {"name":"Bob","cgpa":"3.40","courses":[{"code":"PHY111","grade":"B+"}]},
             {"name":"Chitra","cgpa":"3.92","courses":[{"code":"ENG101","grade":"A"}]}]""";
    private static final Pattern PAGE_LABEL = Pattern.compile("(\\w+) - Page (\\d+) / (\\d+)");

    @Autowired
    private MockMvc mockMvc;

    @Test
    void dataSetFieldRestartsPageNumbersForEveryRecord() throws Exception {
        MvcResult result = mockMvc.perform(multipart("/api/v1.0/print")
                        .param("report", REPORT)
                        .param("renderer", "itext")
                        .param("data_set", DATA_SET)
                        .param("file_name", "gradesheets.pdf")
                        .param("disposition", "inline"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "inline; filename=gradesheets.pdf"))
                .andReturn();

        try (PDDocument pdf = Loader.loadPDF(result.getResponse().getContentAsByteArray())) {
            assertEquals(6, pdf.getNumberOfPages());
            assertThat(pageLabels(pdf)).containsExactly(
                    "Alice 1/2", "Alice 2/2",
                    "Bob 1/2", "Bob 2/2",
                    "Chitra 1/2", "Chitra 2/2");
        }
    }

    @Test
    void passwordIsAppliedOnceToTheMergedDocument() throws Exception {
        MvcResult result = mockMvc.perform(multipart("/api/v1.0/print")
                        .param("report", REPORT)
                        .param("renderer", "itext")
                        .param("data_set", DATA_SET)
                        .param("password", "s3cret"))
                .andExpect(status().isOk())
                .andReturn();

        byte[] body = result.getResponse().getContentAsByteArray();
        assertThrows(Exception.class, () -> Loader.loadPDF(body).close());
        try (PDDocument pdf = Loader.loadPDF(body, "s3cret")) {
            assertEquals(6, pdf.getNumberOfPages());
        }
    }

    @Test
    void malformedDataSetIsABadRequest() throws Exception {
        mockMvc.perform(multipart("/api/v1.0/print")
                        .param("report", REPORT)
                        .param("data_set", "[{\"name\":\"Alice\"}, ... ]"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid data_set JSON"));
    }

    @Test
    void emptyDataSetIsABadRequest() throws Exception {
        mockMvc.perform(multipart("/api/v1.0/print")
                        .param("report", REPORT)
                        .param("data_set", "[]"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unknownDispositionIsABadRequest() throws Exception {
        mockMvc.perform(multipart("/api/v1.0/print")
                        .param("report", REPORT)
                        .param("data_set", DATA_SET)
                        .param("disposition", "download"))
                .andExpect(status().isBadRequest());
    }

    /** One "name n/total" entry per page, in page order. */
    private static List<String> pageLabels(PDDocument pdf) throws Exception {
        PDFTextStripper stripper = new PDFTextStripper();
        List<String> labels = new ArrayList<>();
        for (int page = 1; page <= pdf.getNumberOfPages(); page++) {
            stripper.setStartPage(page);
            stripper.setEndPage(page);
            Matcher m = PAGE_LABEL.matcher(stripper.getText(pdf));
            labels.add(m.find() ? m.group(1) + " " + m.group(2) + "/" + m.group(3) : "<no label on page " + page + ">");
        }
        return labels;
    }
}
