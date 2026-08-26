package com.aiagent.platform.instagram;

/** The Instagram professional account identity a just-exchanged access token actually grants access to -- see {@code InstagramApiClient#fetchIdentity}. Fetching this also serves as verification that the token is real and usable, exactly like {@code WhatsAppPhoneNumberInfo}'s equivalent role. */
public record InstagramIdentityInfo(String instagramBusinessAccountId, String username, String displayName) {
}
