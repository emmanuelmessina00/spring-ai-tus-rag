import React, { useState } from 'react'
import * as tus from 'tus-js-client'
import api from '../api/api'
import { useUser } from '../context/UserContext'

export default function UploadPage() {
  const [file, setFile] = useState<File | null>(null)
  const [msg, setMsg] = useState<string | null>(null)
  const [progress, setProgress] = useState<number>(0)
  const [busy, setBusy] = useState(false)
  const [uploadInstance, setUploadInstance] = useState<tus.Upload | null>(null)
  const userContext = useUser()

  const onFile = (e: React.ChangeEvent<HTMLInputElement>) => {
    const f = e.target.files && e.target.files[0]
    setFile(f || null)
    setMsg(null)
    setProgress(0)
  }

  const onSubmit = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!file) return setMsg('Select a file first')
    
    setBusy(true)
    setMsg('Preparing upload...')
    setProgress(0)

    // Obtain fresh access token from gateway before upload to avoid expired tokens
    let currentToken: string | null = null
    try {
      const tk = await api.get('/auth/token')
      currentToken = tk?.data?.access_token ?? null
      if (!currentToken) {
        setMsg('Not authenticated or no token available - redirecting to login...')
        window.location.href = '/api/auth/login'
        return
      }
    } catch (e) {
      setMsg('Could not obtain access token - redirecting to login...')
      window.location.href = '/api/auth/login'
      return
    }

    // TUS upload configuration
    const upload = new tus.Upload(file, {
      // Endpoint per il TUS server - use relative path
      endpoint: '/api/v1/uploads',

      // Headers - include Authorization token
      headers: {
        'Authorization': `Bearer ${currentToken || userContext.token}`
      },
      
      // Metadata del file (opzionale)
      metadata: {
        filename: file.name,
        filetype: file.type
      },
      
      // Chunk size: 5MB per chunk
      chunkSize: 5 * 1024 * 1024,
      
      // Retry configuration in caso di errori di rete
      retryDelays: [0, 1000, 3000, 5000, 10000],
      
      // Callback: errore
      onError: (error) => {
        console.error('Upload failed:', error)
        setMsg(`Upload failed: ${error.message}`)
        setBusy(false)
        setUploadInstance(null)
      },
      
      // Callback: progresso
      onProgress: (bytesUploaded, bytesTotal) => {
        const percentage = ((bytesUploaded / bytesTotal) * 100).toFixed(2)
        setProgress(parseFloat(percentage))
        setMsg(`Uploading: ${percentage}%`)
      },
      
      // Callback: successo
      onSuccess: () => {
        const uploadId = upload.url?.split('/').pop() || 'unknown'
        console.log('Upload completed!', upload.url)
        setMsg(`Upload completed successfully! ID: ${uploadId}`)
        setProgress(100)
        setBusy(false)
        setUploadInstance(null)
      }
    })

    // Salva l'istanza per poterla cancellare
    setUploadInstance(upload)

    // Avvia l'upload
    try {
      upload.start()
      setMsg('Upload started...')
    } catch (error: any) {
      console.error('Failed to start upload:', error)
      setMsg(`Failed to start upload: ${error.message}`)
      setBusy(false)
      setUploadInstance(null)
    }
  }

  const onCancel = () => {
    if (uploadInstance) {
      uploadInstance.abort()
      setMsg('Upload cancelled')
      setBusy(false)
      setProgress(0)
      setUploadInstance(null)
    }
  }

  return (
    <div className="container">
      <h2>Upload personal file</h2>
      <form onSubmit={onSubmit}>
        <input 
          type="file" 
          onChange={onFile} 
          disabled={busy}
        />
        <div style={{ marginTop: 12 }}>
          <button type="submit" disabled={busy || !file}>
            {busy ? 'Uploading...' : 'Upload'}
          </button>
          {busy && (
            <button 
              type="button" 
              onClick={onCancel} 
              style={{ marginLeft: 8 }}
            >
              Cancel
            </button>
          )}
        </div>
      </form>
      
      {file && !busy && (
        <p>Selected: <strong>{file.name}</strong> ({(file.size / 1024 / 1024).toFixed(2)} MB)</p>
      )}
      
      {busy && progress > 0 && (
        <div style={{ marginTop: 12 }}>
          <progress 
            value={progress} 
            max="100" 
            style={{ width: '100%', height: 24 }}
          />
          <p style={{ margin: '8px 0' }}>
            <strong>{progress.toFixed(2)}%</strong>
          </p>
        </div>
      )}
      
      {msg && <p style={{ marginTop: 12 }}>{msg}</p>}
    </div>
  )
}