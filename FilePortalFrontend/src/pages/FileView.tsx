import React, { useEffect, useState } from 'react'
import { useParams, useNavigate } from 'react-router-dom'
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
  Divider,
  Dialog,
  DialogTitle,
  DialogContent,
  DialogActions,
  TextField,
  MenuItem,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  Paper,
  IconButton,
  Tooltip
} from '@mui/material'
import {
  ArrowBack,
  Download,
  Share,
  Delete,
  History,
  Visibility,
  Edit,
  CloudDownload,
  PersonAdd,
  QuestionAnswer
} from '@mui/icons-material'

type FileMetadata = {
  id: string
  name: string
  ownerUserId: string
  visibility: 'PERSONAL' | 'DEPARTMENT'
  department?: string
  size?: number
  createdAt?: string
  updatedAt?: string
  mimeType?: string
  currentVersion?: {
    versionNumber: number
    filename?: string
    contentType?: string
    size: number
    checksum?: string
    uploadedAt: string
    summary?: string
    keywords?: string[]
    sensitivity?: string
    aiProcessingStatus?: string
  }
}

type FileVersion = {
  versionNumber: number
  size: number
  createdAt: string
  uploadedBy: string
}

type FileShare = {
  id: string
  userId: string
  permission: 'READ' | 'WRITE'
  createdAt: string
}

export default function FileView() {
  const { id } = useParams<{ id: string }>()
  const navigate = useNavigate()
  const { user } = useUser()

  const [file, setFile] = useState<FileMetadata | null>(null)
  const [versions, setVersions] = useState<FileVersion[]>([])
  const [shares, setShares] = useState<FileShare[]>([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)

  // Share dialog state
  const [shareDialogOpen, setShareDialogOpen] = useState(false)
  const [shareUserId, setShareUserId] = useState('')
  const [sharePermission, setSharePermission] = useState<'READ' | 'WRITE'>('READ')
  const [shareLoading, setShareLoading] = useState(false)
  const [shareError, setShareError] = useState<string | null>(null)

  // Version history dialog
  const [versionDialogOpen, setVersionDialogOpen] = useState(false)

  // Shares dialog
  const [sharesDialogOpen, setSharesDialogOpen] = useState(false)

  // Chat state
  const [chatOpen, setChatOpen] = useState(false)
  const [question, setQuestion] = useState('')
  const [chatLoading, setChatLoading] = useState(false)
  const [answer, setAnswer] = useState<string | null>(null)
  const [chatError, setChatError] = useState<string | null>(null)

  useEffect(() => {
    if (id) {
      fetchFileData()
    }
  }, [id])

  const fetchFileData = async () => {
    if (!id) return

    setLoading(true)
    setError(null)

    try {
      // Fetch file metadata
      const fileResp = await api.get(`/v1/files/${id}`)
      setFile(fileResp.data)

      // Note: Version history endpoint not available - would need backend support
      // Backend only provides currentVersion in FileResponse
      setVersions([])

      // Fetch shares (only if owner, manager, or admin)
      try {
        const sharesResp = await api.get(`/v1/files/${id}/shares`)
        setShares(sharesResp.data || [])
      } catch (e) {
        console.warn('Could not fetch shares:', e)
        setShares([])
      }
    } catch (err: any) {
      console.error('Failed to fetch file data:', err)
      setError(err.response?.data?.message || 'Failed to load file. You may not have permission.')
    } finally {
      setLoading(false)
    }
  }

  const handleDownload = async (versionNumber?: number) => {
    if (!id) return

    try {
      const url = versionNumber !== undefined
        ? `/v1/files/${id}/versions/${versionNumber}/content`
        : `/v1/files/${id}/content`

      const resp = await api.get(url, {
        responseType: 'blob'
      })

      const blob = new Blob([resp.data])
      const downloadUrl = window.URL.createObjectURL(blob)
      const link = document.createElement('a')
      link.href = downloadUrl
      link.setAttribute('download', file?.name || 'download')
      document.body.appendChild(link)
      link.click()
      link.remove()
      window.URL.revokeObjectURL(downloadUrl)
    } catch (err: any) {
      alert('Failed to download file: ' + (err.response?.data?.message || err.message))
    }
  }

  const handleDelete = async () => {
    if (!id || !file) return
    const fileName = file.currentVersion?.filename || file.name || 'this file'
    if (!window.confirm(`Are you sure you want to delete "${fileName}"?`)) return

    try {
      console.log('Attempting to delete file:', id)
      await api.delete(`/v1/files/${id}`)
      alert('File deleted successfully')
      navigate('/dashboard')
    } catch (err: any) {
      console.error('Delete failed:', err)
      console.error('Response:', err.response)
      alert('Failed to delete file: ' + (err.response?.data?.message || err.message))
    }
  }

  const handleOpenShareDialog = () => {
    setShareUserId('')
    setSharePermission('READ')
    setShareError(null)
    setShareDialogOpen(true)
  }

  const handleShare = async () => {
    if (!id || !shareUserId.trim()) {
      setShareError('Please enter a valid user ID')
      return
    }

    setShareLoading(true)
    setShareError(null)

    try {
      await api.post(`/v1/files/${id}/shares?userId=${encodeURIComponent(shareUserId.trim())}&permission=${sharePermission}`)

      setShareDialogOpen(false)
      alert('File shared successfully!')
      fetchFileData() // Refresh to show new share
    } catch (err: any) {
      setShareError(err.response?.data?.message || err.message || 'Failed to share file')
    } finally {
      setShareLoading(false)
    }
  }

  const handleDeleteShare = async (shareId: string) => {
    if (!id) return
    if (!window.confirm('Remove this share?')) return

    try {
      await api.delete(`/v1/files/${id}/shares/${shareId}`)
      alert('Share removed')
      fetchFileData() // Refresh
    } catch (err: any) {
      alert('Failed to remove share: ' + (err.response?.data?.message || err.message))
    }
  }

  const handleAskQuestion = async () => {
    if (!question.trim() || !id || !user?.sub) return

    setChatLoading(true)
    setChatError(null)
    setAnswer(null)

    try {
      const response = await api.post('/v1/files/query', {
        question: question.trim(),
        userId: user.sub,
        fileIds: [id]
      })

      setAnswer(response.data.answer || 'No answer received.')
    } catch (err: any) {
      console.error('Chat error:', err)
      setChatError(err.response?.data?.message || err.message || 'Failed to get answer')
    } finally {
      setChatLoading(false)
    }
  }

  const formatFileSize = (bytes?: number) => {
    if (!bytes) return 'Unknown'
    if (bytes < 1024) return bytes + ' B'
    if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + ' KB'
    return (bytes / (1024 * 1024)).toFixed(1) + ' MB'
  }

  const formatDate = (dateStr?: string) => {
    if (!dateStr) return 'Unknown'
    return new Date(dateStr).toLocaleString('en-US', {
      year: 'numeric',
      month: 'short',
      day: 'numeric',
      hour: '2-digit',
      minute: '2-digit'
    })
  }

  if (loading) {
    return (
      <Box sx={{ display: 'flex', justifyContent: 'center', alignItems: 'center', minHeight: '60vh' }}>
        <CircularProgress />
      </Box>
    )
  }

  if (error || !file) {
    return (
      <Box sx={{ p: 4 }}>
        <Alert severity="error" sx={{ mb: 2 }}>
          {error || 'File not found'}
        </Alert>
        <Button startIcon={<ArrowBack />} onClick={() => navigate('/dashboard')}>
          Back to Dashboard
        </Button>
      </Box>
    )
  }

  const isOwner = file.ownerUserId?.toLowerCase() === user?.sub?.toLowerCase() // Compare UUIDs (case-insensitive)
  const canManage = user?.roles?.includes('admin') || isOwner ||
    (user?.roles?.includes('manager') && file.visibility === 'DEPARTMENT')

  // Debug logging
  console.log('Delete permissions check:', {
    fileOwner: file.ownerUserId,
    currentUser: user?.sub,
    fullUser: user,
    isOwner,
    userRoles: user?.roles,
    canManage
  })

  return (
    <Box sx={{ p: 4 }}>
      {/* Header */}
      <Stack direction="row" alignItems="center" spacing={2} sx={{ mb: 3 }}>
        <IconButton onClick={() => navigate('/dashboard')}>
          <ArrowBack />
        </IconButton>
        <Typography variant="h4" fontWeight="bold">
          File Details
        </Typography>
      </Stack>

      {/* Main File Card */}
      <Card sx={{ mb: 3 }}>
        <CardContent>
          <Stack spacing={3}>
            {/* File Name */}
            <Box>
              <Typography variant="h5" fontWeight="600" gutterBottom>
                {file.currentVersion?.filename || file.name || 'Unnamed File'}
              </Typography>
              <Stack direction="row" spacing={1} sx={{ mt: 1 }}>
                <Chip
                  label={file.visibility}
                  size="small"
                  color={file.visibility === 'PERSONAL' ? 'primary' : 'success'}
                />
                {file.department && (
                  <Chip label={`Department: ${file.department}`} size="small" variant="outlined" />
                )}
                {file.currentVersion && (
                  <Chip label={`Version ${file.currentVersion.versionNumber}`} size="small" variant="outlined" />
                )}
              </Stack>
            </Box>

            <Divider />

            {/* Metadata */}
            <Stack spacing={1.5}>
              <Box>
                <Typography variant="caption" color="text.secondary">Size</Typography>
                <Typography variant="body1">{formatFileSize(file.currentVersion?.size)}</Typography>
              </Box>
              <Box>
                <Typography variant="caption" color="text.secondary">MIME Type</Typography>
                <Typography variant="body1">{file.currentVersion?.contentType || 'Unknown'}</Typography>
              </Box>
              <Box>
                <Typography variant="caption" color="text.secondary">Owner</Typography>
                <Typography variant="body1">{file.ownerUserId}</Typography>
              </Box>
              <Box>
                <Typography variant="caption" color="text.secondary">Created</Typography>
                <Typography variant="body1">{formatDate(file.createdAt)}</Typography>
              </Box>
              {file.updatedAt && (
                <Box>
                  <Typography variant="caption" color="text.secondary">Last Updated</Typography>
                  <Typography variant="body1">{formatDate(file.updatedAt)}</Typography>
                </Box>
              )}
            </Stack>

            <Divider />

            {/* AI Metadata Section */}
            {file.currentVersion && (
              <>
                <Typography variant="h6" fontWeight="600" gutterBottom>
                  AI-Generated Metadata
                </Typography>
                <Stack spacing={1.5}>
                  {/* AI Processing Status */}
                  <Box>
                    <Typography variant="caption" color="text.secondary">AI Processing Status</Typography>
                    <Box sx={{ mt: 0.5 }}>
                      {file.currentVersion.aiProcessingStatus === 'COMPLETED' && (
                        <Chip label="Completed" size="small" color="success" />
                      )}
                      {file.currentVersion.aiProcessingStatus === 'PENDING' && (
                        <Chip label="Processing..." size="small" color="warning" />
                      )}
                      {file.currentVersion.aiProcessingStatus === 'FAILED' && (
                        <Chip label="Failed" size="small" color="error" />
                      )}
                      {!file.currentVersion.aiProcessingStatus && (
                        <Chip label="Not Processed" size="small" color="default" />
                      )}
                    </Box>
                  </Box>

                  {/* Summary */}
                  {file.currentVersion.summary && (
                    <Box>
                      <Typography variant="caption" color="text.secondary">Summary</Typography>
                      <Typography variant="body2" sx={{ mt: 0.5, fontStyle: 'italic' }}>
                        {file.currentVersion.summary}
                      </Typography>
                    </Box>
                  )}

                  {/* Keywords/Tags */}
                  {file.currentVersion.keywords && file.currentVersion.keywords.length > 0 && (
                    <Box>
                      <Typography variant="caption" color="text.secondary">Keywords</Typography>
                      <Stack direction="row" spacing={1} flexWrap="wrap" sx={{ mt: 0.5 }}>
                        {file.currentVersion.keywords.map((keyword, idx) => (
                          <Chip key={idx} label={keyword} size="small" variant="outlined" />
                        ))}
                      </Stack>
                    </Box>
                  )}

                  {/* Sensitivity */}
                  {file.currentVersion.sensitivity && (
                    <Box>
                      <Typography variant="caption" color="text.secondary">Sensitivity Level</Typography>
                      <Box sx={{ mt: 0.5 }}>
                        <Chip 
                          label={file.currentVersion.sensitivity}
                          size="small"
                          color={
                            file.currentVersion.sensitivity === 'PUBLIC' ? 'success' :
                            file.currentVersion.sensitivity === 'INTERNAL' ? 'info' :
                            file.currentVersion.sensitivity === 'CONFIDENTIAL' ? 'warning' :
                            'error'
                          }
                        />
                      </Box>
                    </Box>
                  )}
                </Stack>
              </>
            )}

            <Divider />

            {/* Actions */}
            <Stack direction="row" spacing={2} flexWrap="wrap">
              <Button
                variant="contained"
                startIcon={<Download />}
                onClick={() => handleDownload()}
              >
                Download
              </Button>

              {file.currentVersion?.aiProcessingStatus === 'COMPLETED' && (
                <Button
                  variant="outlined"
                  startIcon={<QuestionAnswer />}
                  onClick={() => setChatOpen(!chatOpen)}
                  color={chatOpen ? 'primary' : 'inherit'}
                >
                  {chatOpen ? 'Hide Chat' : 'Ask Questions'}
                </Button>
              )}

              {versions.length > 0 && (
                <Button
                  variant="outlined"
                  startIcon={<History />}
                  onClick={() => setVersionDialogOpen(true)}
                >
                  Version History ({versions.length})
                </Button>
              )}

              {canManage && (
                <>
                  <Button
                    variant="outlined"
                    startIcon={<Share />}
                    onClick={handleOpenShareDialog}
                  >
                    Share
                  </Button>

                  {shares.length > 0 && (
                    <Button
                      variant="outlined"
                      startIcon={<Visibility />}
                      onClick={() => setSharesDialogOpen(true)}
                    >
                      View Shares ({shares.length})
                    </Button>
                  )}

                  <Button
                    variant="outlined"
                    color="error"
                    startIcon={<Delete />}
                    onClick={handleDelete}
                  >
                    Delete
                  </Button>
                </>
              )}
            </Stack>
          </Stack>
        </CardContent>
      </Card>

      {/* Chat Card - Ask Questions about this Document */}
      {chatOpen && (
        <Card sx={{ mb: 3 }}>
          <CardContent>
            <Typography variant="h6" fontWeight="600" gutterBottom>
              Ask a Question about this Document
            </Typography>
            <Typography variant="body2" color="text.secondary" sx={{ mb: 2 }}>
              Use AI to ask questions about the content of this document
            </Typography>

            <Stack spacing={2}>
              <TextField
                fullWidth
                multiline
                rows={3}
                placeholder="What is this document about?"
                value={question}
                onChange={(e) => setQuestion(e.target.value)}
                disabled={chatLoading}
              />

              <Button
                variant="contained"
                onClick={handleAskQuestion}
                disabled={!question.trim() || chatLoading}
                startIcon={<QuestionAnswer />}
              >
                {chatLoading ? 'Thinking...' : 'Ask Question'}
              </Button>

              {chatError && (
                <Alert severity="error">{chatError}</Alert>
              )}

              {answer && (
                <Box sx={{ p: 2, backgroundColor: '#f5f5f5', borderRadius: 1 }}>
                  <Typography variant="caption" color="text.secondary" fontWeight="bold">
                    Answer:
                  </Typography>
                  <Typography variant="body2" sx={{ mt: 1, whiteSpace: 'pre-wrap' }}>
                    {answer}
                  </Typography>
                </Box>
              )}
            </Stack>
          </CardContent>
        </Card>
      )}

      {/* Share Dialog */}
      <Dialog open={shareDialogOpen} onClose={() => setShareDialogOpen(false)} maxWidth="sm" fullWidth>
        <DialogTitle>Share File: {file.name}</DialogTitle>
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
            onChange={(e) => setShareUserId(e.target.value)}
            sx={{ mb: 2, mt: 1 }}
            helperText="Enter the UUID of the user you want to share with"
          />
          <TextField
            select
            label="Permission"
            fullWidth
            value={sharePermission}
            onChange={(e) => setSharePermission(e.target.value as 'READ' | 'WRITE')}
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

      {/* Version History Dialog */}
      <Dialog open={versionDialogOpen} onClose={() => setVersionDialogOpen(false)} maxWidth="md" fullWidth>
        <DialogTitle>Version History</DialogTitle>
        <DialogContent>
          <TableContainer component={Paper} variant="outlined">
            <Table>
              <TableHead>
                <TableRow>
                  <TableCell>Version</TableCell>
                  <TableCell>Size</TableCell>
                  <TableCell>Uploaded By</TableCell>
                  <TableCell>Date</TableCell>
                  <TableCell align="right">Actions</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {versions.map((version) => (
                  <TableRow key={version.versionNumber}>
                    <TableCell>
                      <Chip label={`v${version.versionNumber}`} size="small" />
                    </TableCell>
                    <TableCell>{formatFileSize(version.size)}</TableCell>
                    <TableCell>{version.uploadedBy}</TableCell>
                    <TableCell>{formatDate(version.createdAt)}</TableCell>
                    <TableCell align="right">
                      <Tooltip title="Download this version">
                        <IconButton
                          size="small"
                          onClick={() => handleDownload(version.versionNumber)}
                        >
                          <CloudDownload />
                        </IconButton>
                      </Tooltip>
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </TableContainer>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setVersionDialogOpen(false)}>Close</Button>
        </DialogActions>
      </Dialog>

      {/* Shares Dialog */}
      <Dialog open={sharesDialogOpen} onClose={() => setSharesDialogOpen(false)} maxWidth="md" fullWidth>
        <DialogTitle>File Shares</DialogTitle>
        <DialogContent>
          {shares.length === 0 ? (
            <Alert severity="info">This file is not shared with anyone yet.</Alert>
          ) : (
            <TableContainer component={Paper} variant="outlined">
              <Table>
                <TableHead>
                  <TableRow>
                    <TableCell>User ID</TableCell>
                    <TableCell>Permission</TableCell>
                    <TableCell>Shared On</TableCell>
                    <TableCell align="right">Actions</TableCell>
                  </TableRow>
                </TableHead>
                <TableBody>
                  {shares.map((share) => (
                    <TableRow key={share.id}>
                      <TableCell>{share.userId}</TableCell>
                      <TableCell>
                        <Chip 
                          label={share.permission} 
                          size="small" 
                          color={share.permission === 'WRITE' ? 'warning' : 'default'}
                        />
                      </TableCell>
                      <TableCell>{formatDate(share.createdAt)}</TableCell>
                      <TableCell align="right">
                        {canManage && (
                          <IconButton
                            size="small"
                            color="error"
                            onClick={() => handleDeleteShare(share.id)}
                          >
                            <Delete />
                          </IconButton>
                        )}
                      </TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </TableContainer>
          )}
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setSharesDialogOpen(false)}>Close</Button>
        </DialogActions>
      </Dialog>
    </Box>
  )
}