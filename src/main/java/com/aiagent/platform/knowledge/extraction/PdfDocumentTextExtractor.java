package com.aiagent.platform.knowledge.extraction;

import com.aiagent.platform.knowledge.SupportedContentTypes;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

/**
 * Uses Apache PDFBox (a mature, Apache-licensed, actively maintained Java PDF library) -- this
 * class never implements PDF parsing itself, only orchestrates it and maps failures to {@link
 * DocumentExtractionException}. Text is extracted page by page (never rendered, executed, or
 * otherwise interpreted beyond plain text extraction) so each resulting {@link ExtractedPage}
 * can carry a real page number through to chunking and, eventually, source citations.
 */
@Component
public class PdfDocumentTextExtractor implements DocumentTextExtractor {

    @Override
    public boolean supports(String contentType) {
        return SupportedContentTypes.PDF.equals(contentType);
    }

    @Override
    public ExtractedText extract(InputStream content) throws IOException {
        byte[] bytes = content.readAllBytes();
        try (PDDocument document = Loader.loadPDF(bytes)) {
            if (document.isEncrypted()) {
                throw new DocumentExtractionException("This PDF is password-protected and cannot be processed");
            }

            PDFTextStripper stripper = new PDFTextStripper();
            List<ExtractedPage> pages = new ArrayList<>();
            int pageCount = document.getNumberOfPages();
            for (int pageNumber = 1; pageNumber <= pageCount; pageNumber++) {
                stripper.setStartPage(pageNumber);
                stripper.setEndPage(pageNumber);
                pages.add(new ExtractedPage(pageNumber, stripper.getText(document)));
            }
            return new ExtractedText(pages);
        } catch (IOException ex) {
            throw new DocumentExtractionException("Unable to read this PDF -- it may be corrupted or malformed", ex);
        }
    }
}
