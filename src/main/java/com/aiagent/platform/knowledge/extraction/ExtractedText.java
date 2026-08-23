package com.aiagent.platform.knowledge.extraction;

import java.util.List;

/** The full result of extracting one document's text, broken down page by page (see {@link ExtractedPage}). */
public record ExtractedText(List<ExtractedPage> pages) {
}
