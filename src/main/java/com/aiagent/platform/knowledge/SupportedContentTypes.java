package com.aiagent.platform.knowledge;

import java.util.Set;

/**
 * The deliberately small set of content types this phase accepts for upload -- PDF, plain text,
 * and Markdown. Shared between upload validation ({@code KnowledgeDocumentService}) and text
 * extraction ({@code DocumentTextExtractor} implementations) so the two can never drift out of
 * sync (a content type accepted at upload time that no extractor actually supports, or vice
 * versa). Adding DOCX/PPTX/Excel support is deliberately out of scope for this phase.
 */
public final class SupportedContentTypes {

    public static final String PDF = "application/pdf";
    public static final String PLAIN_TEXT = "text/plain";
    public static final String MARKDOWN = "text/markdown";

    public static final Set<String> ALL = Set.of(PDF, PLAIN_TEXT, MARKDOWN);

    private SupportedContentTypes() {
    }
}
