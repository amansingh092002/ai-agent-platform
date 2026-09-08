package com.aiagent.platform.organization.dto;

/**
 * Resolves an email to the platform identity {@code AddMemberRequest.userId} actually needs.
 * Added because {@link AddMemberRequest} has always required the target's numeric user id, which
 * an inviting admin has no way to discover from an email address alone -- {@code
 * UserRepository#findByEmail} already existed for login, just was never reachable from this API.
 * Never carries a password hash or any other credential; {@code username}/{@code email} are
 * shown so the caller can confirm they found the right person before adding them.
 */
public record MemberCandidateResponse(Long userId, String username, String email) {
}
