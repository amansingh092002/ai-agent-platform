-- Dual RBAC cleanup: user_roles (a global User<->Role link, introduced in V4) was fully wired
-- into authentication -- populated at registration, eagerly fetched, and converted into Spring
-- Security GrantedAuthority objects on every request -- but was never consulted by any
-- authorization check (no @PreAuthorize/hasRole/hasAuthority ever existed in this codebase).
-- Every row in this table carries the same seeded system role ("MEMBER"), assigned
-- unconditionally to every user at registration with no way to change it: it holds no
-- information beyond "this user completed registration", which is already implied by the
-- user's mere existence in the `users` table. Dropping it loses no meaningful data.
--
-- Real authorization remains entirely organization-scoped: User -> OrganizationMembership ->
-- Role (organization_members.role_id) -> Permission, via OrganizationMembershipService. The
-- shared `roles`/`permissions`/`role_permissions` tables (V1, V2) are untouched by this
-- migration -- only the disconnected global User<->Role join table is removed.

DROP TABLE user_roles;
