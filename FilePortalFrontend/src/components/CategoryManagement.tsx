import React, { useEffect, useState } from 'react'
import api from '../api/api'
import {
  Box,
  Typography,
  Card,
  CardContent,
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
  Button,
  TextField,
  Dialog,
  DialogActions,
  DialogContent,
  DialogContentText,
  DialogTitle,
  Stack,
} from '@mui/material'
import { MoreVert, Edit, Delete, Add } from '@mui/icons-material'

type Category = {
  id: string
  name: string
}

export default function CategoryManagement() {
  const [categories, setCategories] = useState<Category[]>([])
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>('Category management is disabled.')
  const [anchorEl, setAnchorEl] = useState<null | HTMLElement>(null)
  const [selectedCategory, setSelectedCategory] = useState<Category | null>(null)
  const [open, setOpen] = useState(false)
  const [newCategoryName, setNewCategoryName] = useState('')

  useEffect(() => {
    // fetchCategories() // Feature not implemented
  }, [])

  const fetchCategories = async () => {
    setLoading(false)
    setCategories([])
    // setLoading(true)
    // setError(null)
    // try {
    //   const resp = await api.get('/v1/categories')
    //   setCategories(resp.data || [])
    // } catch (err: any) {
    //   console.error('Failed to fetch categories:', err)
    //   setError(err.response?.data?.message || 'Failed to load categories.')
    // } finally {
    //   setLoading(false)
    // }
  }

  const handleMenuOpen = (event: React.MouseEvent<HTMLElement>, category: Category) => {
    setAnchorEl(event.currentTarget)
    setSelectedCategory(category)
  }

  const handleMenuClose = () => {
    setAnchorEl(null)
    setSelectedCategory(null)
  }

  const handleEdit = (category: Category) => {
    // TODO: Implement edit functionality
    alert(`Editing category: ${category.name}`)
    handleMenuClose()
  }

  const handleDelete = async (category: Category) => {
    // if (!window.confirm(`Are you sure you want to delete category "${category.name}"?`)) return
    // try {
    //   await api.delete(`/v1/categories/${category.id}`)
    //   alert('Category deleted successfully')
    //   fetchCategories() // Refresh list
    // } catch (err: any) {
    //   alert('Failed to delete category: ' + (err.response?.data?.message || err.message))
    // }
    handleMenuClose()
  }

  const handleOpenDialog = () => {
    // setOpen(true)
  }

  const handleCloseDialog = () => {
    setOpen(false)
    setNewCategoryName('')
  }

  const handleAddCategory = async () => {
    // if (!newCategoryName.trim()) return
    // try {
    //   await api.post('/v1/categories', { name: newCategoryName })
    //   alert('Category added successfully')
    //   fetchCategories() // Refresh list
    //   handleCloseDialog()
    // } catch (err: any) {
    //   alert('Failed to add category: ' + (err.response?.data?.message || err.message))
    // }
  }

  return (
    <Box sx={{ mt: 4 }}>
      <Stack direction="row" justifyContent="space-between" alignItems="center" sx={{ mb: 2 }}>
        <Typography variant="h5" fontWeight="bold">
          Category Management
        </Typography>
        <Button
          variant="contained"
          startIcon={<Add />}
          onClick={handleOpenDialog}
          disabled
        >
          Add Category
        </Button>
      </Stack>

      {loading ? (
        <CircularProgress />
      ) : error ? (
        <Alert severity="error">{error}</Alert>
      ) : (
        <TableContainer component={Paper}>
          <Table>
            <TableHead>
              <TableRow>
                <TableCell>Name</TableCell>
                <TableCell align="right">Actions</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {categories.map((category) => (
                <TableRow key={category.id}>
                  <TableCell>{category.name}</TableCell>
                  <TableCell align="right">
                    <IconButton size="small" onClick={(e) => handleMenuOpen(e, category)}>
                      <MoreVert />
                    </IconButton>
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </TableContainer>
      )}

      <Menu
        anchorEl={anchorEl}
        open={Boolean(anchorEl)}
        onClose={handleMenuClose}
      >
        <MenuItem onClick={() => handleEdit(selectedCategory!)}>
          <ListItemIcon><Edit fontSize="small" /></ListItemIcon>
          <ListItemText>Edit</ListItemText>
        </MenuItem>
        <MenuItem onClick={() => handleDelete(selectedCategory!)} sx={{ color: 'error.main' }}>
          <ListItemIcon><Delete fontSize="small" color="error" /></ListItemIcon>
          <ListItemText>Delete</ListItemText>
        </MenuItem>
      </Menu>

      <Dialog open={open} onClose={handleCloseDialog}>
        <DialogTitle>Add New Category</DialogTitle>
        <DialogContent>
          <DialogContentText>
            Please enter the name for the new category.
          </DialogContentText>
          <TextField
            autoFocus
            margin="dense"
            label="Category Name"
            type="text"
            fullWidth
            variant="standard"
            value={newCategoryName}
            onChange={(e) => setNewCategoryName(e.target.value)}
          />
        </DialogContent>
        <DialogActions>
          <Button onClick={handleCloseDialog}>Cancel</Button>
          <Button onClick={handleAddCategory}>Add</Button>
        </DialogActions>
      </Dialog>
    </Box>
  )
}
