package com.aiagent.platform.voice;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** See the phase's own explicit "avoid markdown, long bullet lists, giant paragraphs" requirement. */
class SpeechFormatterTest {

    @Test
    void stripsBoldAndItalicMarkdown() {
        assertThat(SpeechFormatter.forSpeech("Your appointment is on **Monday** at *10am*.")).isEqualTo("Your appointment is on Monday at 10am.");
    }

    @Test
    void stripsHeadingsAndBulletMarkers() {
        String input = "# Summary\n- First item\n- Second item";
        assertThat(SpeechFormatter.forSpeech(input)).doesNotContain("#").doesNotContain("- ");
    }

    @Test
    void stripsInlineCodeBackticks() {
        assertThat(SpeechFormatter.forSpeech("Use the `book_appointment` action")).isEqualTo("Use the book_appointment action");
    }

    @Test
    void collapsesExcessWhitespaceAndNewlines() {
        assertThat(SpeechFormatter.forSpeech("Hello\n\n\nworld")).isEqualTo("Hello world");
    }

    @Test
    void nullOrBlankInputBecomesAnEmptyString() {
        assertThat(SpeechFormatter.forSpeech(null)).isEmpty();
        assertThat(SpeechFormatter.forSpeech("   ")).isEmpty();
    }

    @Test
    void doesNotAlterOrdinaryPlainSpokenText() {
        String plain = "Sure, I can help you book that appointment for Saturday at 4pm.";
        assertThat(SpeechFormatter.forSpeech(plain)).isEqualTo(plain);
    }
}
