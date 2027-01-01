// Reference security rule assertions matching security_spec.md ("Dirty Dozen").
// Run against the Firebase Emulator Suite when testing rules locally.
export const DIRTY_DOZEN_CASES = [
  { id: 1, name: 'Unauthenticated read /users/u1', expected: 'PERMISSION_DENIED' },
  { id: 2, name: 'Unauthenticated write /users/u1', expected: 'PERMISSION_DENIED' },
  { id: 3, name: 'User A get /users/userB', expected: 'PERMISSION_DENIED' },
  { id: 4, name: 'Non-admin list /users', expected: 'PERMISSION_DENIED' },
  { id: 5, name: 'Unverified admin email list /users', expected: 'PERMISSION_DENIED' },
  { id: 6, name: 'Create /users/u1 with status banned or ghost field', expected: 'PERMISSION_DENIED' },
  { id: 7, name: 'Create /users/userB with ownerUid spoofing', expected: 'PERMISSION_DENIED' },
  { id: 8, name: 'Create /users/u1 with mismatched email', expected: 'PERMISSION_DENIED' },
  { id: 9, name: 'Banned user updating own status back to active', expected: 'PERMISSION_DENIED' },
  { id: 10, name: 'User mutating immutable createdAt or ownerUid', expected: 'PERMISSION_DENIED' },
  { id: 11, name: 'Oversized 2000-char displayName injection', expected: 'PERMISSION_DENIED' },
  { id: 12, name: 'Client write to /admins/u1', expected: 'PERMISSION_DENIED' },
] as const;
