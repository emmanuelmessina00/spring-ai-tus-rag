import React, { useEffect, useState } from 'react'
import { useUser } from '../context/UserContext'
import { useNavigate } from 'react-router-dom'
import api from '../api/api'
import {
  Box,
  Typography,
  Card,
  CardContent,
  Button,
  Stack,
  Chip,
  IconButton,
  Dialog,
  DialogTitle,
  DialogContent,
  DialogActions,
  TextField,
  Alert,
  CircularProgress,
  Menu,
  MenuItem,
  ListItemIcon,
  ListItemText,
  Divider,
} from '@mui/material'
import {
  CloudUpload,
  Folder,
  People,
  Description,
  MoreVert,
  Download,
  Share,
  Delete,
  Visibility
} from '@mui/icons-material'
import UserInfoCard from '../components/common/UserInfoCard'
import UserManagement from '../components/UserManagement'
import CategoryManagement from '../components/CategoryManagement'
import ChatBot from '../components/ChatBot'

type FileMetadata = {
  id: string
  name: string
  ownerUserId: string
  visibility: 'PERSONAL' | 'DEPARTMENT'
  department?: string
  size?: number
  createdAt?: string
  mimeType?: string
}

type FileStats = {
  myFiles: number
  departmentFiles: number
  sharedFiles: number
}

export default function Dashboard() {
  const { user } = useUser()
  const navigate = useNavigate()
  
  const [stats, setStats] = useState<FileStats>({ myFiles: 0, departmentFiles: 0, sharedFiles: 0 })
  const [recentFiles, setRecentFiles] = useState<FileMetadata[]>([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  
  // Share dialog state
  const [shareDialogOpen, setShareDialogOpen] = useState(false)
  const [selectedFile, setSelectedFile] = useState<FileMetadata | null>(null)
  const [shareUserId, setShareUserId] = useState('')
  const [sharePermission, setSharePermission] = useState<'READ' | 'WRITE'>('READ')
  const [shareLoading, setShareLoading] = useState(false)
  const [shareError, setShareError] = useState<string | null>(null)
  
  // Menu state
  const [anchorEl, setAnchorEl] = useState<null | HTMLElement>(null)
  const [menuFile, setMenuFile] = useState<FileMetadata | null>(null)

  useEffect(() => {
    if (user?.authenticated) {
      fetchDashboardData()
    }
  }, [user])

  const fetchDashboardData = async () => {
    setLoading(true)
    setError(null)
    
    try {
      // Fetch my files with array validation
      const myFilesResp = await api.get('/v1/files/mine')
      const myFiles: FileMetadata[] = Array.isArray(myFilesResp.data) ? myFilesResp.data : []
      
      // Fetch department files (if not staff-only) with array validation
      let deptFiles: FileMetadata[] = []
      if (user?.roles?.includes('manager') || user?.roles?.includes('admin')) {
        try {
          const deptResp = await api.get('/v1/files/department')
          deptFiles = Array.isArray(deptResp.data) ? deptResp.data : []
        } catch (e) {
          console.warn('Could not fetch department files:', e)
          // Ignore if user doesn't have department access
        }
      }
      
      // Fetch shared files with array validation
      let sharedFiles: FileMetadata[] = []
      try {
        const sharedResp = await api.get('/v1/files/shared-to-me')
        sharedFiles = Array.isArray(sharedResp.data) ? sharedResp.data : []
      } catch (e) {
        console.warn('Could not fetch shared files:', e)
        // Ignore if no shared files
      }
      
      // Helper to map backend file object to our frontend FileMetadata shape
      const mapFile = (file: any): FileMetadata => ({
        id: file.id,
        name: file.currentVersion?.filename || file.filename || 'Unnamed File',
        ownerUserId: file.ownerUserId,
        visibility: file.visibility,
        department: file.department,
        size: file.currentVersion?.size ?? file.size,
        createdAt: file.createdAt,
        mimeType: file.currentVersion?.contentType ?? file.mimeType
      })

      // Set stats
      setStats({
        myFiles: myFiles.length,
        departmentFiles: deptFiles.length,
        sharedFiles: sharedFiles.length
      })
      
      // Combine and show recent files (max 6)
      // Map backend objects to our frontend shape, filter out invalid entries
      const mappedFiles = [
        ...myFiles.map(mapFile),
        ...deptFiles.map(mapFile),
        ...sharedFiles.map(mapFile)
      ].filter(f => f && f.id)

      // Create unique files map (keep first occurrence for each id)
      const uniqueFiles = Array.from(new Map(mappedFiles.map(f => [f.id, f])).values())
      
      // Sort by date and take top 6
      const sorted = uniqueFiles
        .sort((a, b) => {
          const dateA = new Date(a.createdAt || 0).getTime()
          const dateB = new Date(b.createdAt || 0).getTime()
          return dateB - dateA
        })
        .slice(0, 6)
      
      setRecentFiles(sorted)
    } catch (err: any) {
      console.error('Failed to fetch dashboard data:', err)
      setError('Failed to load dashboard data. Please try again.')
      // Set empty arrays to prevent map errors
      setRecentFiles([])
    } finally {
      setLoading(false)
    }
  }

  const handleDownload = async (file: FileMetadata) => {
    try {
      const resp = await api.get(`/v1/files/${file.id}/content`, {
        responseType: 'blob'
      })
      
      const url = window.URL.createObjectURL(new Blob([resp.data]))
      const link = document.createElement('a')
      link.href = url
      link.setAttribute('download', file.name)
      document.body.appendChild(link)
      link.click()
      link.remove()
      window.URL.revokeObjectURL(url)
    } catch (err: any) {
      alert('Failed to download file: ' + (err.response?.data?.message || err.message))
    }
  }

  const handleDelete = async (file: FileMetadata) => {
    if (!window.confirm(`Are you sure you want to delete "${file.name}"?`)) return
    
    try {
      await api.delete(`/v1/files/${file.id}`)
      fetchDashboardData() // Refresh
    } catch (err: any) {
      alert('Failed to delete file: ' + (err.response?.data?.message || err.message))
    }
  }

  const handleOpenShareDialog = (file: FileMetadata) => {
    setSelectedFile(file)
    setShareUserId('')
    setSharePermission('READ')
    setShareError(null)
    setShareDialogOpen(true)
  }

  const handleShare = async () => {
    if (!selectedFile || !shareUserId.trim()) {
      setShareError('Please enter a valid user ID')
      return
    }
    
    setShareLoading(true)
    setShareError(null)
    
    try {
      await api.post(`/v1/files/${selectedFile.id}/shares?userId=${encodeURIComponent(shareUserId.trim())}&permission=${sharePermission}`)

      setShareDialogOpen(false)
      alert('File shared successfully!')
    } catch (err: any) {
      setShareError(err.response?.data?.message || err.message || 'Failed to share file')
    } finally {
      setShareLoading(false)
    }
  }

  const handleMenuOpen = (event: React.MouseEvent<HTMLElement>, file: FileMetadata) => {
    setAnchorEl(event.currentTarget)
    setMenuFile(file)
  }

  const handleMenuClose = () => {
    setAnchorEl(null)
    setMenuFile(null)
  }

  const formatFileSize = (bytes?: number) => {
    if (!bytes) return 'Unknown'
    if (bytes < 1024) return bytes + ' B'
    if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + ' KB'
    return (bytes / (1024 * 1024)).toFixed(1) + ' MB'
  }

  const formatDate = (dateStr?: string) => {
    if (!dateStr) return 'Unknown'
    return new Date(dateStr).toLocaleDateString('en-US', {
      year: 'numeric',
      month: 'short',
      day: 'numeric'
    })
  }

  if (!user || !user.authenticated) {
    return (
      <Box sx={{ p: 4 }}>
        <Alert severity="warning">Please login to view your dashboard.</Alert>
      </Box>
    )
  }

  return (
    <Box sx={{ p: 4 }}>
      {/* Header */}
      <Box sx={{ mb: 4 }}>
        <Typography variant="h4" sx={{ mb: 1, fontWeight: 700 }}>
          Dashboard
        </Typography>
        <Typography variant="body2" color="text.secondary">
          Welcome back, {user.name}!
        </Typography>
      </Box>

      {/* User Info Card */}
      <Box sx={{ mb: 4 }}>
        <UserInfoCard name={user.name ?? ''} roles={user.roles} />
      </Box>

      {/* Error Alert */}
      {error && (
        <Alert severity="error" sx={{ mb: 3 }} onClose={() => setError(null)}>
          {error}
        </Alert>
      )}

      {/* Stats Cards (responsive - replaced Grid with flex boxes to avoid typing issues) */}
      <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 3, mb: 4 }}>
        <Box sx={{ width: { xs: '100%', sm: '50%', md: '33.333%' } }}>
          <Card 
            sx={{ 
              cursor: 'pointer',
              transition: 'transform 0.2s',
              '&:hover': { transform: 'translateY(-4px)' }
            }}
            onClick={() => navigate('/files/mine')}
          >
            <CardContent>
              <Stack direction="row" alignItems="center" spacing={2}>
                <Box
                  sx={{
                    width: 56,
                    height: 56,
                    borderRadius: 2,
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                    bgcolor: 'primary.light',
                    color: 'primary.main'
                  }}
                >
                  <Description fontSize="large" />
                </Box>
                <Box>
                  <Typography variant="h4" fontWeight="bold">
                    {loading ? '...' : stats.myFiles}
                  </Typography>
                  <Typography variant="body2" color="text.secondary">
                    My Files
                  </Typography>
                </Box>
              </Stack>
            </CardContent>
          </Card>
        </Box>

        {(user.roles?.includes('manager') || user.roles?.includes('admin')) && (
          <Box sx={{ width: { xs: '100%', sm: '50%', md: '33.333%' } }}>
            <Card 
              sx={{ 
                cursor: 'pointer',
                transition: 'transform 0.2s',
                '&:hover': { transform: 'translateY(-4px)' }
              }}
              onClick={() => navigate('/files/department')}
            >
              <CardContent>
                <Stack direction="row" alignItems="center" spacing={2}>
                  <Box
                    sx={{
                      width: 56,
                      height: 56,
                      borderRadius: 2,
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'center',
                      bgcolor: 'success.light',
                      color: 'success.main'
                    }}
                  >
                    <Folder fontSize="large" />
                  </Box>
                  <Box>
                    <Typography variant="h4" fontWeight="bold">
                      {loading ? '...' : stats.departmentFiles}
                    </Typography>
                    <Typography variant="body2" color="text.secondary">
                      Department Files
                    </Typography>
                  </Box>
                </Stack>
              </CardContent>
            </Card>
          </Box>
        )}

        <Box sx={{ width: { xs: '100%', sm: '50%', md: '33.333%' } }}>
          <Card 
            sx={{ 
              cursor: 'pointer',
              transition: 'transform 0.2s',
              '&:hover': { transform: 'translateY(-4px)' }
            }}
            onClick={() => navigate('/files/shared')}
          >
            <CardContent>
              <Stack direction="row" alignItems="center" spacing={2}>
                <Box
                  sx={{
                    width: 56,
                    height: 56,
                    borderRadius: 2,
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                    bgcolor: 'warning.light',
                    color: 'warning.main'
                  }}
                >
                  <People fontSize="large" />
                </Box>
                <Box>
                  <Typography variant="h4" fontWeight="bold">
                    {loading ? '...' : stats.sharedFiles}
                  </Typography>
                  <Typography variant="body2" color="text.secondary">
                    Shared with Me
                  </Typography>
                </Box>
              </Stack>
            </CardContent>
          </Card>
        </Box>
      </Box>

      {/* Quick Actions */}
      <Box sx={{ mb: 4 }}>
        <Typography variant="h6" sx={{ mb: 2, fontWeight: 600 }}>
          Quick Actions
        </Typography>
        <Stack direction="row" spacing={2} flexWrap="wrap">
          <Button
            variant="contained"
            startIcon={<CloudUpload />}
            onClick={() => navigate('/upload')}
          >
            Upload File
          </Button>
          <Button
            variant="outlined"
            startIcon={<Description />}
            onClick={() => navigate('/files/mine')}
          >
            My Files
          </Button>
          {(user.roles?.includes('manager') || user.roles?.includes('admin')) && (
            <Button
              variant="outlined"
              startIcon={<Folder />}
              onClick={() => navigate('/files/department')}
            >
              Department Files
            </Button>
          )}
        </Stack>
      </Box>

      {/* Admin Controls */}
      {user.roles?.includes('admin') && (
        <Box sx={{ mb: 4 }}>
          <Typography variant="h6" sx={{ mb: 2, fontWeight: 600 }}>
            Admin Controls
          </Typography>
          <UserManagement />
          <CategoryManagement />
        </Box>
      )}

      {/* Recent Files */}
      <Box>
        <Typography variant="h6" sx={{ mb: 2, fontWeight: 600 }}>
          Recent Files
        </Typography>
        
        {loading ? (
          <Box sx={{ display: 'flex', justifyContent: 'center', py: 4 }}>
            <CircularProgress />
          </Box>
        ) : !Array.isArray(recentFiles) || recentFiles.length === 0 ? (
          <Card>
            <CardContent>
              <Typography color="text.secondary" align="center">
                No files yet. Upload your first file to get started!
              </Typography>
            </CardContent>
          </Card>
        ) : (
          <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 2 }}>
            {recentFiles.map((file: FileMetadata) => (
              <Box sx={{ width: { xs: '100%', sm: '50%', md: '33.333%' } }} key={file.id}>
                <Card>
                  <CardContent>
                    <Stack direction="row" justifyContent="space-between" alignItems="flex-start">
                      <Box sx={{ flex: 1, minWidth: 0 }}>
                        <Typography 
                          variant="subtitle1" 
                          fontWeight="600"
                          sx={{ 
                            overflow: 'hidden',
                            textOverflow: 'ellipsis',
                            whiteSpace: 'nowrap'
                          }}
                        >
                          {file.name}
                        </Typography>
                        <Stack direction="row" spacing={1} sx={{ mt: 1, mb: 2 }}>
                          <Chip 
                            label={file.visibility} 
                            size="small" 
                            color={file.visibility === 'PERSONAL' ? 'primary' : 'success'}
                          />
                          {file.department && (
                            <Chip label={file.department} size="small" variant="outlined" />
                          )}
                        </Stack>
                        <Typography variant="caption" color="text.secondary" display="block">
                          {formatFileSize(file.size)} • {formatDate(file.createdAt)}
                        </Typography>
                      </Box>
                      <IconButton
                        size="small"
                        onClick={(e: React.MouseEvent<HTMLElement>) => handleMenuOpen(e, file)}
                      >
                        <MoreVert />
                      </IconButton>
                    </Stack>
                  </CardContent>
                </Card>
              </Box>
            ))}
          </Box>
        )}
      </Box>

      {/* File Actions Menu */}
      <Menu
        anchorEl={anchorEl}
        open={Boolean(anchorEl)}
        onClose={handleMenuClose}
      >
        <MenuItem onClick={() => {
          if (menuFile) navigate(`/files/${menuFile.id}`)
          handleMenuClose()
        }}>
          <ListItemIcon><Visibility fontSize="small" /></ListItemIcon>
          <ListItemText>View Details</ListItemText>
        </MenuItem>
        <MenuItem onClick={() => {
          if (menuFile) handleDownload(menuFile)
          handleMenuClose()
        }}>
          <ListItemIcon><Download fontSize="small" /></ListItemIcon>
          <ListItemText>Download</ListItemText>
        </MenuItem>
        <MenuItem onClick={() => {
          if (menuFile) handleOpenShareDialog(menuFile)
          handleMenuClose()
        }}>
          <ListItemIcon><Share fontSize="small" /></ListItemIcon>
          <ListItemText>Share</ListItemText>
        </MenuItem>
        <Divider />
        <MenuItem 
          onClick={() => {
            if (menuFile) handleDelete(menuFile)
            handleMenuClose()
          }}
          sx={{ color: 'error.main' }}
        >
          <ListItemIcon><Delete fontSize="small" color="error" /></ListItemIcon>
          <ListItemText>Delete</ListItemText>
        </MenuItem>
      </Menu>

      {/* Share Dialog */}
      <Dialog open={shareDialogOpen} onClose={() => setShareDialogOpen(false)} maxWidth="sm" fullWidth>
        <DialogTitle>Share File: {selectedFile?.name}</DialogTitle>
        <DialogContent>
          {shareError && (
            <Alert severity="error" sx={{ mb: 2 }}>
              {shareError}
            </Alert>
          )}
          <TextField
            label="User ID"
            fullWidth
            value={shareUserId}
            onChange={(e: React.ChangeEvent<HTMLInputElement>) => setShareUserId(e.target.value)}
            sx={{ mb: 2, mt: 1 }} // Changed from `mt: 1` to `mt: 1`
            helperText="Enter the UUID of the user you want to share with"
          />
          <TextField
            select
            label="Permission"
            fullWidth
            value={sharePermission}
            onChange={(e: React.ChangeEvent<HTMLInputElement>) => setSharePermission(e.target.value as 'READ' | 'WRITE')} // Changed from `e.target.value as 'READ' | 'WRITE'` to `e.target.value as 'READ' | 'WRITE'`
          >
            <MenuItem value="READ">Read Only</MenuItem>
            <MenuItem value="WRITE">Read & Write</MenuItem>
          </TextField>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setShareDialogOpen(false)}>Cancel</Button>
          <Button 
            onClick={handleShare} 
            variant="contained"
            disabled={shareLoading}
          >
            {shareLoading ? 'Sharing...' : 'Share'}
          </Button>
        </DialogActions>
      </Dialog>

      {/* RAG ChatBot Section */}
      <Box sx={{ mt: 4 }}>
        <Typography variant="h5" gutterBottom sx={{ fontWeight: 600, mb: 2 }}>
          💬 Ask Questions About Your Last Document Uploaded
        </Typography>
        <ChatBot />
      </Box>
    </Box>
  )
}