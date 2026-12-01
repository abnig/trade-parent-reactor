import { useEffect, useRef, useState } from 'react'
import api from '../api/api'

export default function CoinUploadForm({ file, uploading, setUploading, onCancel, onImported, onSettled }) {
  const [error, setError] = useState('')
  const [fields, setFields] = useState({})
  const active = useRef(true)
  useEffect(() => {
    active.current = true
    return () => { active.current = false }
  }, [])
  const submit = async event => {
    event.preventDefault()
    if (uploading) return
    try {
      setUploading(true); setError(''); setFields({})
      await api.transactions.upload(file)
      if (active.current) onImported(file)
    } catch (e) {
      if (active.current) { setError(e.message); setFields(e.fieldErrors || {}) }
    } finally {
      if (active.current) { setUploading(false); onSettled() }
    }
  }
  return <form className="form-card" onSubmit={submit} aria-label="Import Coin CSV">
    <h3>Import {file.name}</h3>
    {error && <div className="error" role="alert">{error}</div>}
    {Object.keys(fields).length > 0 && <ul className="error" aria-label="CSV validation errors">{Object.entries(fields).map(([field, code]) => <li key={field}>{field}: {code}</li>)}</ul>}
    {uploading && <p role="status">Validating and importing records. This may take a while.</p>}
    <div className="form-actions"><button type="button" className="secondary" disabled={uploading} onClick={onCancel}>Cancel</button><button type="submit" className="primary" disabled={uploading}>{uploading ? 'Importing…' : 'Import Coin CSV'}</button></div>
  </form>
}
