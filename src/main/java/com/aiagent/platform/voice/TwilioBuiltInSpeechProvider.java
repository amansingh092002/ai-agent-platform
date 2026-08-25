package com.aiagent.platform.voice;

import java.util.Map;
import org.springframework.stereotype.Component;

/** See {@link TextToSpeechProvider}/{@link SpeechToTextProvider}'s Javadoc for why a single class implements both -- Twilio's {@code <Say>}/{@code <Gather input="speech">} verbs are the one integration point for both directions in V1. */
@Component
public class TwilioBuiltInSpeechProvider implements TextToSpeechProvider, SpeechToTextProvider {

    @Override
    public String prepareForSpeech(String text) {
        return SpeechFormatter.forSpeech(text);
    }

    @Override
    public String extractTranscript(Map<String, String> webhookFormParams) {
        String result = webhookFormParams.get("SpeechResult");
        return result == null ? "" : result.trim();
    }
}
