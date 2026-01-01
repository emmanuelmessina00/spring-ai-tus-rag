import React from 'react'
import { Navigate, useLocation } from 'react-router-dom'
import { useUser } from '../context/UserContext'

type Props = {
  children: JSX.Element
}

export default function PrivateRoute({ children }: Props) {
  const { user } = useUser()
  const location = useLocation()

  if (!user || !user.authenticated) {
    // Redirect to home/login
    return <Navigate to="/" state={{ from: location }} replace />
  }

  return children
}
