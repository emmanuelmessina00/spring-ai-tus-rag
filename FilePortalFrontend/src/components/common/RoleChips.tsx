import React from 'react';
import Chip from '@mui/material/Chip';
import Stack from '@mui/material/Stack';

// Show only human-facing roles: admin, staff, manager
// This hides OpenID scopes/claims like `email`, `openid`, `profile` and other technical entries.
const ROLE_WHITELIST = new Set(['admin', 'staff', 'manager'])

function normalizeRole(r: string) {
  return r
    .replace(/^SCOPE_/, '')
    .replace(/^OIDC_/, '')
    .replace(/^ROLE_/, '')
    .trim()
}

export default function RoleChips({ roles }: { roles?: any }) {
  // Coerce different possible shapes into an array of strings.
  let input: any[] = []
  if (Array.isArray(roles)) {
    input = roles
  } else if (typeof roles === 'string') {
    // comma separated or single role
    input = roles.split(',').map(s => s.trim()).filter(Boolean)
  } else if (roles && typeof roles === 'object') {
    // If object, prefer `roles` property, otherwise take string values
    if (Array.isArray((roles as any).roles)) {
      input = (roles as any).roles
    } else {
      input = Object.values(roles).filter(v => typeof v === 'string')
    }
  }

  if (!input || input.length === 0) return null

  const filtered = input
    .map(String)
    .map(normalizeRole)
    .map(r => r?.toLowerCase())
    .filter(r => !!r && ROLE_WHITELIST.has(r as string)) as string[]

  if (filtered.length === 0) return null

  return (
    <Stack direction="row" spacing={0.5}>
      {filtered.map(r => (
        <Chip key={r} label={r} size="small" color="secondary" sx={{ textTransform: 'capitalize' }} />
      ))}
    </Stack>
  )
}
