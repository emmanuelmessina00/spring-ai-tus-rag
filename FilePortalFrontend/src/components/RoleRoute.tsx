import React from 'react'
import { Navigate, useLocation } from 'react-router-dom'
import { useUser } from '../context/UserContext'

type Props = {
  children: JSX.Element
  requiredRoles: string[]
}

export default function RoleRoute({ children, requiredRoles }: Props) {
  const { user } = useUser()
  const location = useLocation()

  if (!user || !user.authenticated) {
    return <Navigate to="/" state={{ from: location }} replace />
  }

  const roles = user.roles || []
  const allowed = requiredRoles.some(r => roles.includes(r))
  if (!allowed) {
    return <div className="container"><h3>Access denied</h3><p>You do not have the required role to view this page.</p></div>
  }

  return children
}
