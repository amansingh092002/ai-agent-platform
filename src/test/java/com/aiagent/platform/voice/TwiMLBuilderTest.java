package com.aiagent.platform.voice;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TwiMLBuilderTest {

    @Test
    void sayAndGatherProducesASayFollowedByASpeechGather() {
        String xml = TwiMLBuilder.sayAndGather("Hello there", "/api/public/voice/gather?sessionId=abc", "Polly.Joanna", "en-US");

        assertThat(xml).contains("<Say voice=\"Polly.Joanna\" language=\"en-US\">Hello there</Say>");
        assertThat(xml).contains("<Gather input=\"speech\"");
        assertThat(xml).contains("action=\"/api/public/voice/gather?sessionId=abc\"");
    }

    @Test
    void sayAndHangupEndsTheCall() {
        String xml = TwiMLBuilder.sayAndHangup("Goodbye", null, "en-US");

        assertThat(xml).contains("<Say").contains("Goodbye").contains("<Hangup/>");
    }

    @Test
    void sayAndDialTransfersToTheGivenNumber() {
        String xml = TwiMLBuilder.sayAndDial("Connecting you now", "+15551234567", null, "en-US");

        assertThat(xml).contains("<Dial>+15551234567</Dial>");
    }

    @Test
    void pauseAndRedirectBuildsAWaitLoop() {
        String xml = TwiMLBuilder.pauseAndRedirect("/api/public/voice/approval-wait?sessionId=abc&approvalId=def&pollCount=1", 3);

        assertThat(xml).contains("<Pause length=\"3\"/>");
        assertThat(xml).contains("<Redirect method=\"POST\">/api/public/voice/approval-wait?sessionId=abc&amp;approvalId=def&amp;pollCount=1</Redirect>");
    }

    @Test
    void rejectProducesABareRejectVerb() {
        assertThat(TwiMLBuilder.reject()).contains("<Reject/>");
    }

    @Test
    void spokenTextIsXmlEscaped() {
        String xml = TwiMLBuilder.sayAndHangup("Tom & Jerry's <appointment>", null, "en-US");

        assertThat(xml).contains("Tom &amp; Jerry&apos;s &lt;appointment&gt;");
        assertThat(xml).doesNotContain("Tom & Jerry's <appointment>");
    }
}
