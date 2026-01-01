import React from 'react'
import { Routes, Route } from 'react-router-dom'
import Home from './pages/Home'
import LoginRedirect from './pages/LoginRedirect'
import Dashboard from './pages/Dashboard'
import AdminDashboard from './pages/AdminDashboard'
import ManagerDashboard from './pages/ManagerDashboard'
import StaffDashboard from './pages/StaffDashboard'
import UploadPage from './pages/Upload'
import DepartmentFiles from './pages/DepartmentFiles'
import MyFiles from './pages/MyFiles'
import SharedFiles from './pages/SharedFiles'
import FileView from './pages/FileView'
import PrivateRoute from './components/PrivateRoute'
import RoleRoute from './components/RoleRoute'
import { UserProvider, useUser } from './context/UserContext'
import { useNavigate } from 'react-router-dom'
import Header from './components/Header'

export default function App() {
  function PublicHomeRoute() {
    const { user } = useUser();
    const navigate = useNavigate();
    React.useEffect(() => {
      if (user && user.authenticated) {
        navigate('/dashboard', { replace: true });
      }
    }, [user, navigate]);
    if (!user || !user.authenticated) {
      return <Home />;
    }
    return null;
  }

  return (
    <UserProvider>
      <div>
        <Header />
        <main>
          <Routes>
            <Route path="/" element={<PublicHomeRoute />} />
            <Route path="/auth/callback" element={<LoginRedirect />} />
            {/* Gateway redirect URI for OAuth2 login callback */}
            <Route path="/login/oauth2/code/gateway-client" element={<LoginRedirect />} />
            <Route path="/dashboard" element={<PrivateRoute><Dashboard /></PrivateRoute>} />
            <Route path="/upload" element={<PrivateRoute><UploadPage /></PrivateRoute>} />
            <Route path="/files/department" element={<PrivateRoute><DepartmentFiles /></PrivateRoute>} />
            <Route path="/files/mine" element={<PrivateRoute><MyFiles /></PrivateRoute>} />
            <Route path="/files/shared" element={<PrivateRoute><SharedFiles /></PrivateRoute>} />
            <Route path="/files/:id" element={<PrivateRoute><FileView /></PrivateRoute>} />
            <Route path="/admin" element={<RoleRoute requiredRoles={["admin"]}><AdminDashboard /></RoleRoute>} />
            <Route path="/manager" element={<RoleRoute requiredRoles={["manager"]}><ManagerDashboard /></RoleRoute>} />
            <Route path="/staff" element={<RoleRoute requiredRoles={["staff"]}><StaffDashboard /></RoleRoute>} />
          </Routes>
        </main>
      </div>
    </UserProvider>
  )
}
