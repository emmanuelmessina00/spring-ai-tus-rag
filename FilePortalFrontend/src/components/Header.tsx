import React from 'react'
import { Link as RouterLink } from 'react-router-dom'
import { useUser } from '../context/UserContext'
import AppBar from '@mui/material/AppBar'
import Toolbar from '@mui/material/Toolbar'
import Typography from '@mui/material/Typography'
import Button from '@mui/material/Button'
import Avatar from '@mui/material/Avatar'
import Stack from '@mui/material/Stack'
import Box from '@mui/material/Box'
import RoleChips from './common/RoleChips'

export default function Header() {
  const { user, setUser } = useUser()

  const onLogout = () => {
    // Clear local storage and user state
    localStorage.removeItem('fp_user')
    setUser(null)
    
    // Redirect to gateway logout endpoint
    // Gateway handles RP-initiated logout with Keycloak
    const isViteDev = window.location.port === '5173' || window.location.port === '5174'
    const gateway = isViteDev ? 'http://localhost:8080' : ''
    
    // Use gateway logout which properly handles Keycloak logout flow
    window.location.href = `${gateway}/logout`
  }

  return (
    <AppBar position="static" color="primary" elevation={2}>
      <Toolbar sx={{ display: 'flex', justifyContent: 'space-between' }}>
        <Box sx={{ display: 'flex', alignItems: 'center', gap: 2 }}>
          <Typography variant="h6" color="inherit" sx={{ textDecoration: 'none', fontWeight: 700 }}>
            File Portal
          </Typography>
          <Stack direction="row" spacing={1}>
            {user && user.authenticated && <Button color="inherit" component={RouterLink} to="/dashboard">Dashboard</Button>}
            {user && user.authenticated && <Button color="inherit" component={RouterLink} to="/upload">Upload</Button>}
            {user && user.authenticated && (user.roles?.includes('manager') || user.roles?.includes('admin')) && (
              <Button color="inherit" component={RouterLink} to="/files/department">Department files</Button>
            )}
          </Stack>
        </Box>
        <Box sx={{ display: 'flex', alignItems: 'center', gap: 2 }}>
          {user && user.authenticated ? (
            <Stack direction="row" spacing={1} alignItems="center">
              <Avatar sx={{ bgcolor: 'secondary.main', width: 32, height: 32 }}>
                {user.name?.[0]?.toUpperCase() || '?'}
              </Avatar>
              <Box>
                <Typography variant="subtitle1" sx={{ fontWeight: 500 }}>{user.name}</Typography>
                <RoleChips roles={user.roles} />
              </Box>
              <Button color="inherit" variant="outlined" onClick={onLogout} sx={{ ml: 1 }}>Logout</Button>
            </Stack>
          ) : null}
        </Box>
      </Toolbar>
    </AppBar>
  )
}