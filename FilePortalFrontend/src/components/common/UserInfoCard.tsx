// src/components/common/UserInfoCard.tsx
import React from 'react'
import { Card, CardContent, Stack, Avatar, Box, Typography, Chip } from '@mui/material'

type UserInfoCardProps = {
  name: string
  roles: string[] | undefined
}

// Lista dei ruoli amministrativi da mostrare come badge
const adminRoles = new Set(['admin', 'staff', 'manager'])

function normalizeRole(role: string): string {
  return role
    .replace(/^SCOPE_/g, '')
    .replace(/^OIDC_/g, '')
    .replace(/^ROLE_/g, '')
    .trim()
}

function RoleBadges({ roles }: { roles: string[] | undefined }) {
  // VALIDAZIONE CRITICA: assicurati che roles sia un array
  if (!Array.isArray(roles) || roles.length === 0) {
    return null
  }

  const normalizedRoles = roles
    .map(normalizeRole)
    .map(r => r?.toLowerCase())
    .filter(r => !!r && adminRoles.has(r))

  if (normalizedRoles.length === 0) {
    return null
  }

  return (
    <Stack direction="row" spacing={0.5}>
      {normalizedRoles.map(role => (
        <Chip
          key={role}
          label={role}
          size="small"
          color="secondary"
          sx={{ textTransform: 'capitalize' }}
        />
      ))}
    </Stack>
  )
}

export default function UserInfoCard({ name, roles }: UserInfoCardProps) {
  return (
    <Card elevation={3} sx={{ mb: 2 }}>
      <CardContent>
        <Stack direction="row" spacing={2} alignItems="center">
          <Avatar sx={{ bgcolor: 'secondary.main', width: 40, height: 40 }}>
            {name?.[0]?.toUpperCase() || '?'}
          </Avatar>
          <Box>
            <Typography variant="h6" sx={{ mb: 0.5 }}>
              {name}
            </Typography>
            <RoleBadges roles={roles} />
          </Box>
        </Stack>
      </CardContent>
    </Card>
  )
}