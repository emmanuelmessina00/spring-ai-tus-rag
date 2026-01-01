import React, { useEffect, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { useUser } from '../context/UserContext'
import api from '../api/api'
import {
  Box,
  Typography,
  Card,
  CardContent,
  Button,
  Stack,
  Chip,
  CircularProgress,
  Alert,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  Paper,
  IconButton,
  Menu,
  MenuItem,
  ListItemIcon,
  ListItemText,
  Divider,
  TextField,
  InputAdornment
} from '@mui/material'
import {
  Folder,
  Description,
  MoreVert,
  Visibility,
  Download,
  Share,
  Delete,
  Search,
  FilterList,
  ArrowBack
} from '@mui/icons-material'

type FileMetadata = {
  id: string
  filename: string
  ownerUserId: string
  visibility: 'PERSONAL' | 'DEPARTMENT'
  department?: string
  size?: number
  createdAt?: string
  updatedAt?: string
  contentType?: string
  versionNumber?: number
  currentVersion?: number
}

export default function DepartmentFiles() {
  const { user } = useUser()
  const navigate = useNavigate()

  const [files, setFiles] = useState<FileMetadata[]>([])
  const [filteredFiles, setFilteredFiles] = useState<FileMetadata[]>([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)

  // Search and filter
  const [searchQuery, setSearchQuery] = useState('')
  
  // Menu state
  const [anchorEl, setAnchorEl] = useState<null | HTMLElement>(null)
  const [selectedFile, setSelectedFile] = useState<FileMetadata | null>(null)

  useEffect(() => {
    fetchDepartmentFiles()
  }, [])

  useEffect(() => {
    // Filter files based on search query
    if (searchQuery.trim() === '') {
      setFilteredFiles(files)
    } else {
      const query = searchQuery.toLowerCase()
      setFilteredFiles(
        files.filter(file => 
          file.filename.toLowerCase().includes(query) ||
          file.department?.toLowerCase().includes(query) ||
          file.ownerUserId.toLowerCase().includes(query)
        )
      )
    }
  }, [searchQuery, files])

  const fetchDepartmentFiles = async () => {
    setLoading(true)
    setError(null)

    try {
      const resp = await api.get('/v1/files/department')
      setFiles(resp.data || [])
      setFilteredFiles(resp.data || [])
    } catch (err: any) {
      console.error('Failed to fetch department files:', err)
      const errorMsg = err.response?.data?.message || 'Failed to load department files. You may not have permission.'
      setError(errorMsg)
    } finally {
      setLoading(false)
    }
  }

  const handleDownload = async (file: FileMetadata) => {
    try {
      const resp = await api.get(`/v1/files/${file.id}/content`, {
        responseType: 'blob'
      })

      const blob = new Blob([resp.data])
      const url = window.URL.createObjectURL(blob)
      const link = document.createElement('a')
      link.href = url
      link.setAttribute('download', file.filename)
      document.body.appendChild(link)
      link.click()
      link.remove()
      window.URL.revokeObjectURL(url)
    } catch (err: any) {
      alert('Failed to download file: ' + (err.response?.data?.message || err.message))
    }
  }

  const handleDelete = async (file: FileMetadata) => {
    if (!window.confirm(`Are you sure you want to delete "${file.filename}"?`)) return

    try {
      await api.delete(`/v1/files/${file.id}`)
      alert('File deleted successfully')
      fetchDepartmentFiles() // Refresh list
    } catch (err: any) {
      alert('Failed to delete file: ' + (err.response?.data?.message || err.message))
    }
  }

  const handleMenuOpen = (event: React.MouseEvent<HTMLElement>, file: FileMetadata) => {
    setAnchorEl(event.currentTarget)
    setSelectedFile(file)
  }

  const handleMenuClose = () => {
    setAnchorEl(null)
    setSelectedFile(null)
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

  const canManageFile = (file: FileMetadata) => {
    if (user?.roles?.includes('admin')) return true
    if (file.ownerUserId === user?.sub) return true
    if (user?.roles?.includes('manager') && file.visibility === 'DEPARTMENT') return true
    return false
  }

  // Check if user has access to department files
  const hasAccess = user?.roles?.includes('manager') || user?.roles?.includes('admin')

  if (!hasAccess) {
    return (
      <Box sx={{ p: 4 }}>
        <Alert severity="warning" sx={{ mb: 2 }}>
          You don't have permission to view department files. Only managers and admins can access this page.
        </Alert>
        <Button startIcon={<ArrowBack />} onClick={() => navigate('/dashboard')}>
          Back to Dashboard
        </Button>
      </Box>
    )
  }

  return (
    <Box sx={{ p: 4 }}>
      {/* Header */}
      <Stack direction="row" alignItems="center" spacing={2} sx={{ mb: 3 }}>
        <IconButton onClick={() => navigate('/dashboard')}>
          <ArrowBack />
        </IconButton>
        <Folder sx={{ fontSize: 40, color: 'success.main' }} />
        <Box>
          <Typography variant="h4" fontWeight="bold">
            Department Files
          </Typography>
          <Typography variant="body2" color="text.secondary">
            View and manage files from your department
          </Typography>
        </Box>
      </Stack>

      {/* Search Bar */}
      <Card sx={{ mb: 3 }}>
        <CardContent>
          <TextField
            fullWidth
            placeholder="Search by filename, department, or owner..."
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
            InputProps={{
              startAdornment: (
                <InputAdornment position="start">
                  <Search />
                </InputAdornment>
              )
            }}
          />
        </CardContent>
      </Card>

      {/* Error Alert */}
      {error && (
        <Alert severity="error" sx={{ mb: 3 }} onClose={() => setError(null)}>
          {error}
        </Alert>
      )}

      {/* Loading State */}
      {loading ? (
        <Box sx={{ display: 'flex', justifyContent: 'center', py: 8 }}>
          <CircularProgress />
        </Box>
      ) : filteredFiles.length === 0 ? (
        <Card>
          <CardContent>
            <Stack spacing={2} alignItems="center" py={4}>
              <Folder sx={{ fontSize: 80, color: 'text.disabled' }} />
              <Typography variant="h6" color="text.secondary">
                {searchQuery ? 'No files match your search' : 'No department files yet'}
              </Typography>
              {searchQuery && (
                <Button onClick={() => setSearchQuery('')}>
                  Clear Search
                </Button>
              )}
            </Stack>
          </CardContent>
        </Card>
      ) : (
        <>
          {/* Stats */}
          <Stack direction="row" spacing={2} sx={{ mb: 2 }}>
            <Chip 
              icon={<Description />} 
              label={`${filteredFiles.length} file${filteredFiles.length !== 1 ? 's' : ''}`}
              color="primary"
            />
            {searchQuery && (
              <Chip 
                label={`Filtered from ${files.length} total`}
                variant="outlined"
                onDelete={() => setSearchQuery('')}
              />
            )}
          </Stack>

          {/* Files Table */}
          <TableContainer component={Paper}>
            <Table>
              <TableHead>
                <TableRow>
                  <TableCell>Name</TableCell>
                  <TableCell>Department</TableCell>
                  <TableCell>Owner</TableCell>
                  <TableCell>Size</TableCell>
                  <TableCell>Modified</TableCell>
                  <TableCell align="right">Actions</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {filteredFiles.map((file) => (
                  <TableRow 
                    key={file.id}
                    hover
                    sx={{ cursor: 'pointer' }}
                    onClick={() => navigate(`/files/${file.id}`)}
                  >
                    <TableCell>
                      <Stack direction="row" spacing={1} alignItems="center">
                        <Description color="action" />
                        <Box>
                          <Typography variant="body2" fontWeight="500">
                            {file.filename}
                          </Typography>
                          {file.currentVersion && (
                            <Typography variant="caption" color="text.secondary">
                              v{file.currentVersion}
                            </Typography>
                          )}
                        </Box>
                      </Stack>
                    </TableCell>
                    <TableCell>
                      <Chip 
                        label={file.department || 'N/A'} 
                        size="small" 
                        color="success"
                        variant="outlined"
                      />
                    </TableCell>
                    <TableCell>
                      <Typography variant="body2" color="text.secondary">
                        {file.ownerUserId}
                      </Typography>
                    </TableCell>
                    <TableCell>{formatFileSize(file.size)}</TableCell>
                    <TableCell>{formatDate(file.updatedAt || file.createdAt)}</TableCell>
                    <TableCell align="right" onClick={(e) => e.stopPropagation()}>
                      <IconButton
                        size="small"
                        onClick={(e) => {
                          e.stopPropagation()
                          handleMenuOpen(e, file)
                        }}
                      >
                        <MoreVert />
                      </IconButton>
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </TableContainer>
        </>
      )}

      {/* Action Menu */}
      <Menu
        anchorEl={anchorEl}
        open={Boolean(anchorEl)}
        onClose={handleMenuClose}
      >
        <MenuItem onClick={() => {
          if (selectedFile) navigate(`/files/${selectedFile.id}`)
          handleMenuClose()
        }}>
          <ListItemIcon><Visibility fontSize="small" /></ListItemIcon>
          <ListItemText>View Details</ListItemText>
        </MenuItem>
        <MenuItem onClick={() => {
          if (selectedFile) handleDownload(selectedFile)
          handleMenuClose()
        }}>
          <ListItemIcon><Download fontSize="small" /></ListItemIcon>
          <ListItemText>Download</ListItemText>
        </MenuItem>
        {selectedFile && canManageFile(selectedFile) && (
          <>
            <Divider />
            <MenuItem 
              onClick={() => {
                if (selectedFile) handleDelete(selectedFile)
                handleMenuClose()
              }}
              sx={{ color: 'error.main' }}
            >
              <ListItemIcon><Delete fontSize="small" color="error" /></ListItemIcon>
              <ListItemText>Delete</ListItemText>
            </MenuItem>
          </>
        )}
      </Menu>
    </Box>
  )
}