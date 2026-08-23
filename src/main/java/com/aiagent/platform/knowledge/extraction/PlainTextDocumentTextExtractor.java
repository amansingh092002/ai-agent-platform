package com.aiagent.platform.knowledge.extraction;

import com.aiagent.platform.knowledge.SupportedContentTypes;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Handles both {@code text/plain} and {@code text/markdown} identically: neither has a page
 * concept, and Markdown's own syntax (headings, lists, emphasis) is left as-is in the extracted
 * text rather than parsed/stripped -- it reads perfectly well as plain text for chunking and
 * retrieval purposes, and stripping it would be speculative complexity this phase doesn't need.
 */
@Component
public class PlainTextDocumentTextExtractor implements DocumentTextExtractor {

    @Override
    public boolean supports(String contentType) {
        return SupportedContentTypes.PLAIN_TEXT.equals(contentType) || SupportedContentTypes.MARKDOWN.equals(contentType);
    }

    @Override
    public ExtractedText extract(InputStream content) throws IOException {
        String text = new String(content.readAllBytes(), StandardCharsets.UTF_8);
        return new ExtractedText(List.of(new ExtractedPage(null, text)));
    }
}
