import React, { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import api from '../api/api';

export default function LoginRedirect() {
  const [msg, setMsg] = useState('Processing login...')
  const navigate = useNavigate();

  useEffect(() => {
    // After gateway redirects back to the SPA, call gateway userinfo to obtain user and roles
    const fetchUser = async () => {
      try {
        const resp = await api.get('/auth/userinfo')
        // store user info in localStorage for simple persistence
        localStorage.setItem('fp_user', JSON.stringify(resp.data))
        setMsg('Login successful. Redirecting to dashboard...')
        navigate('/dashboard', { replace: true })
      } catch (e) {
        setMsg('Failed to fetch user info. You may not be authenticated.')
      }
    }
    fetchUser()
  }, [navigate])

  return <div className="container"><p>{msg}</p></div>
}
