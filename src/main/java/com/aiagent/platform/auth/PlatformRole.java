package com.aiagent.platform.auth;

/**
 * The platform-level product experience a {@link User} receives -- ADMIN (the platform
 * owner/implementation team; full configuration access, manages client onboarding) or CLIENT
 * (a business customer; the simplified business-facing UI only). Phase R1.1 (see the README's
 * "Platform roles" section).
 *
 * <p>Deliberately distinct from, and never derived from, an organization role/permission such as
 * {@code ORGANIZATION_MANAGE} or the seeded {@code OWNER}/{@code ADMIN} organization roles: a
 * CLIENT may legitimately be the OWNER of their own organization (the common case -- a business
 * signs up and owns its own account) and must still receive the Client UI. Organization
 * role/permissions continue to control what a user may do WITHIN an organization; this field
 * alone controls WHICH product experience renders. See {@code OrganizationMembershipService} for
 * the (unrelated, still fully authoritative) organization-permission model.
 *
 * <p>Server-authoritative and never client-settable: never accepted from {@code RegisterRequest}
 * or any other public-facing request body. Every newly registered user defaults to CLIENT (both
 * at this enum's use in code and as the column default in {@code V35}); the only path to ADMIN is
 * the documented bootstrap mechanism (see {@code PlatformAdminBootstrapRunner}) or promotion by an
 * existing ADMIN through an explicitly separate, internal-only mechanism -- never part of the
 * client-onboarding flow ({@code ClientOnboardingService} only ever creates CLIENT users).
 */
public enum PlatformRole {
    ADMIN,
    CLIENT
}
