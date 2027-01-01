# PC Connector — Security Specification & TDD Matrix

## Data Invariants
1. Default-deny catch-all at `/databases/{database}/documents/{document=**}`.
2. **PII Isolation:** `users/{userId}` holds email and full name. Only the owning user (`userId == request.auth.uid`) or a verified admin (`saiedahammad14@gmail.com` with `email_verified == true` OR listed in `/admins/{uid}`) may read a user document.
3. **No Self-Ban / No Self-Unban:** A standard user may ONLY create their own profile with `status == "active"`, and may ONLY update `displayName`, `deviceModel`, `platform`, and `lastSeenAt`. They can NEVER modify `status`, `ownerUid`, `email`, or `createdAt`.
4. **Revocation (Ban) Authority:** Only `isAdmin()` can change `status` between `"active"` and `"banned"` or delete a user record.
5. **Strict Timestamps:** `createdAt == request.time` on create; `lastSeenAt == request.time` on create/update; `createdAt` is immutable on update.
6. **Verified Email Gate:** Every user write requires `request.auth.token.email_verified == true` and `incoming().email == request.auth.token.email`.
7. **Admin Allowlist Lock:** `/admins/{adminUid}` denies all client writes.

## Dirty Dozen Adversarial Payloads (must all be PERMISSION_DENIED)
1. Unauthenticated read of `/users/{anyUid}`.
2. Unauthenticated write to `/users/{anyUid}`.
3. User A attempting to `get` User B's `/users/{userB}`.
4. User A attempting to `list` `/users` without being admin.
5. Spoofed admin email with `email_verified == false` attempting to list `/users`.
6. User A creating `/users/{userA}` with `status: "banned"` or ghost field `isAdmin: true`.
7. User A creating `/users/{userB}` (identity spoofing `ownerUid != request.auth.uid`).
8. User A creating `/users/{userA}` with spoofed `email` != `request.auth.token.email`.
9. User A updating `/users/{userA}` to unban themselves (`status: "active"`).
10. User A updating `/users/{userA}` to mutate immutable `createdAt` or `ownerUid`.
11. User A injecting a 2,000-character string into `displayName` or `deviceModel`.
12. User A writing to `/admins/{userA}` to escalate privileges.
