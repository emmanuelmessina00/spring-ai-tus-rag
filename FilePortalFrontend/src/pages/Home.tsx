import React from 'react'
import { Box, Typography, Button, Paper } from '@mui/material'

export default function Home() {
  const isViteDev = window.location.port === '5173'
  const gateway = isViteDev ? 'http://localhost:8080' : ''
  const loginHref = `${gateway}/oauth2/authorization/gateway-client`

  return (
    <Box sx={{ minHeight: '70vh', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
      <Paper elevation={3} sx={{ p: 5, maxWidth: 420, width: '100%', textAlign: 'center' }}>
        <Typography variant="h3" sx={{ fontWeight: 700, mb: 2 }}>
          Welcome to File Portal
        </Typography>
        <Typography variant="body1" sx={{ mb: 4, color: 'text.secondary' }}>
          Access, upload and manage your files securely.<br />
          Please login to continue.
        </Typography>
        <Button
          id="login-link"
          href={loginHref}
          size="large"
          variant="contained"
          color="primary"
          sx={{ borderRadius: 2, fontWeight: 600, fontSize: 18, px: 4, py: 1.5 }}
        >
          Login with Keycloak
        </Button>
      </Paper>
    </Box>
  )
}
