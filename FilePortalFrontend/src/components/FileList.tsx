import React from 'react'
import { Link } from 'react-router-dom'

type FileItem = {
  id: string
  name?: string
  ownerId?: string
}

export default function FileList({ files }: { files: FileItem[] }) {
  if (!files || files.length === 0) return <p>No files.</p>

  return (
    <ul className="file-list">
      {files.map(f => (
        <li key={f.id} className="file-item">
          <div className="file-meta">
            <div className="file-name">{f.name || f.id}</div>
            <div className="file-owner">{f.ownerId ? `Owner: ${f.ownerId}` : ''}</div>
          </div>
          <div className="file-actions">
            <Link to={`/files/${f.id}`} className="btn-small">View</Link>
          </div>
        </li>
      ))}
    </ul>
  )
}
