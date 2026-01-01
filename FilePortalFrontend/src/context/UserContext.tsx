import React, { createContext, useContext, useEffect, useState } from 'react'
import api, { setAuthToken } from '../api/api'

export type UserProfile = {
  authenticated: boolean
  sub?: string  // User ID (UUID from JWT)
  name?: string
  roles?: string[]
}

type UserContextValue = {
  user: UserProfile | null
  setUser: (u: UserProfile | null) => void
  token?: string | null
  setToken?: (t: string | null) => void
  tokenExp?: number | null
}

const UserContext = createContext<UserContextValue | undefined>(undefined)

export const useUser = () => {
  const ctx = useContext(UserContext)
  if (!ctx) throw new Error('useUser must be used within UserProvider')
  return ctx
}

export const UserProvider: React.FC<{ children: React.ReactNode }> = ({ children }) => {

  const [user, setUser] = useState<UserProfile | null>(null)
  const [token, setToken] = useState<string | null>(null)
  const [tokenExp, setTokenExp] = useState<number | null>(null)

  // Helper to decode JWT
  function decodeJWT(token: string) {
    try {
      const payload = token.split('.')[1]
      return JSON.parse(atob(payload.replace(/-/g, '+').replace(/_/g, '/')))
    } catch {
      return null
    }
  }

  // Helper to get a cookie by name
  function getCookie(name: string) {
    const value = `; ${document.cookie}`;
    const parts = value.split(`; ${name}=`);
    if (parts.length === 2) return parts.pop()?.split(';').shift() || null;
    return null;
  }

  useEffect(() => {
    // Mostra velocemente il valore in localStorage se presente, ma
    // forza sempre un refresh dal backend per ottenere ruoli aggiornati.
    try {
      const raw = localStorage.getItem('fp_user')
      if (raw) {
        const parsed = JSON.parse(raw)
        const filterRoles = (roles: string[] = []) => {
          const blacklist = new Set([
            'offline_access',
            'uma_authorization',
            'manage-account',
            'manage-account-links',
            'view-profile',
            'default-roles-file-management'
          ])
          const normalized = roles
            .map(r => r.replace(/^SCOPE_/, '').replace(/^OIDC_/, '').replace(/^ROLE_/, ''))
            .map(r => r?.trim())
            .filter(r => !!r && !blacklist.has(r))
            .map(r => (r as string).toLowerCase())
          // Deduplicate while preserving order
          return Array.from(new Set(normalized))
        }
        let allRoles = [
          ...(parsed.roles ?? []),
          ...(parsed.realm_access?.roles ?? []),
        ]
        if (allRoles.length === 0) {
          const jwt = getCookie('API_GATEWAY_SESSION')
          if (jwt) {
            const decoded = decodeJWT(jwt)
            if (decoded) {
              allRoles = [
                ...(decoded.roles ?? []),
                ...(decoded.realm_access?.roles ?? []),
              ]
            }
          }
        }
        const u = {
          authenticated: parsed.authenticated ?? true,
          sub: parsed.sub,
          name: parsed.name ?? parsed.preferred_username ?? parsed.username ?? parsed.sub,
          roles: filterRoles(allRoles)
        }
        setUser(u)
        // don't return: always refresh from server below
      }
    } catch (e) {
      // ignore and still try server
    }

    // Fetch from backend to refresh/overwrite cached user data
    const fetchUserFromServer = async () => {
      try {
        const resp = await api.get('/auth/userinfo')
        const parsed = resp.data
        const filterRoles = (roles: string[] = []) => {
          const blacklist = new Set([
            'offline_access',
            'uma_authorization',
            'manage-account',
            'manage-account-links',
            'view-profile',
            'default-roles-file-management'
          ])
          const normalized = roles
            .map(r => r.replace(/^SCOPE_/, '').replace(/^OIDC_/, '').replace(/^ROLE_/, ''))
            .map(r => r?.trim())
            .filter(r => !!r && !blacklist.has(r))
            .map(r => (r as string).toLowerCase())
          // Deduplicate while preserving order
          return Array.from(new Set(normalized))
        }
        let allRoles = [
          ...(parsed.roles ?? []),
          ...(parsed.realm_access?.roles ?? []),
        ]
        if (allRoles.length === 0) {
          const jwt = getCookie('API_GATEWAY_SESSION')
          if (jwt) {
            const decoded = decodeJWT(jwt)
            if (decoded) {
              allRoles = [
                ...(decoded.roles ?? []),
                ...(decoded.realm_access?.roles ?? []),
              ]
            }
          }
        }
        const u = {
          authenticated: parsed.authenticated ?? true,
          sub: parsed.sub,
          name: parsed.name ?? parsed.preferred_username ?? parsed.username ?? parsed.sub,
          roles: filterRoles(allRoles)
        }
        setUser(u)
        const userToSaveToLocalStorage = { 
            authenticated: u.authenticated,
            sub: u.sub,
            name: u.name,
            roles: u.roles 
        };
        try { localStorage.setItem('fp_user', JSON.stringify(userToSaveToLocalStorage)) } catch {}
        // Fetch access token and store it in context (if available)
        try {
          const t = await api.get('/auth/token')
          if (t?.data?.access_token) {
            const at = t.data.access_token as string
            setToken(at)
            setAuthToken(at) // Set token for all API requests
            const decoded = decodeJWT(at)
            console.log('JWT decoded:', decoded) // Debug: inspect JWT contents
            if (decoded && decoded.exp) {
              setTokenExp(Number(decoded.exp) * 1000)
            }
          } else {
            setAuthToken(null) // Ensure token is cleared if not present
          }
        } catch (e) {
          setAuthToken(null) // Ensure token is cleared on error
          // ignore token fetch errors
        }
      } catch (e) {
        // not authenticated or server unreachable
        setAuthToken(null)
      }
    }
    fetchUserFromServer()
  }, [])

  return <UserContext.Provider value={{ user, setUser, token, setToken, tokenExp }}>{children}</UserContext.Provider>
}

export default UserContext