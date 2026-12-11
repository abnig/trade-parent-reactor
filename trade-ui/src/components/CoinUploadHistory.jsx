import { useEffect, useState, useId } from 'react'
import api from '../api/api'
import Pagination from './Pagination'

const emptyPage = { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0, first: true, last: true }
const labels = { POSTED: 'Posted', IGNORED_PROCESSING: 'Ignored PROCESSING', DUPLICATE_SKIPPED: 'Duplicate skipped' }
const sourceLabels = { clientId: 'Client ID', isin: 'ISIN', schemeName: 'Scheme', plan: 'Plan', transactionMode: 'Type', settlementId: 'Settlement ID', tradeDate: 'Trade date', orderedAt: 'Order time', folioNumber: 'Folio', amount: 'Amount', units: 'Units', nav: 'NAV', status: 'Source status', exchangeOrderId: 'Exchange order ID', remarks: 'Remarks', tag: 'Tag' }
const hasDetails = file => ['COMPLETED', 'CANCELLED_BY_USER'].includes(file.status)

function Pager({ value, setValue, loading }) {
  const pageSizeId = useId()
  return <Pagination pageSizeId={pageSizeId} {...value} loading={loading}
    onPrevious={() => setValue(current => ({ ...current, page: current.page - 1 }))}
    onNext={() => setValue(current => ({ ...current, page: current.page + 1 }))}
    onSizeChange={size => setValue(current => ({ ...current, size, page: 0 }))} />
}

export default function CoinUploadHistory({ refreshKey, onChanged, onReload, uploading }) {
  const [files, setFiles] = useState(emptyPage)
  const [selected, setSelected] = useState(null)
  const [rows, setRows] = useState(emptyPage)
  const [view, setView] = useState('')
  const [loading, setLoading] = useState(true)
  const [detailsLoading, setDetailsLoading] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [revision, setRevision] = useState(0)

  useEffect(() => {
    let active = true
    setLoading(true)
    api.coinUploads.all(files).then(result => { if (active) { setFiles(result); setError('') } })
      .catch(e => { if (active) setError(e.message) })
      .finally(() => { if (active) setLoading(false) })
    return () => { active = false }
  }, [files.page, files.size, refreshKey, revision])

  useEffect(() => {
    if (!selected || !hasDetails(selected)) return
    let active = true
    setDetailsLoading(true)
    const load = async () => {
      const file = await api.coinUploads.get(selected.uploadId)
      const result = view === 'transactions'
        ? await api.coinUploads.transactions(file.uploadId, rows)
        : await api.coinUploads.rows(file.uploadId, { ...rows, outcome: view })
      if (active) { setSelected(file); setRows(result); setError('') }
    }
    load().catch(e => { if (active) setError(e.message) })
      .finally(() => { if (active) setDetailsLoading(false) })
    return () => { active = false }
  }, [selected?.uploadId, rows.page, rows.size, view, refreshKey, revision])

  const select = file => { setSelected(file); setRows(emptyPage); setView(''); setError('') }
  const undo = async () => {
    if (!window.confirm(`Undo upload #${selected.uploadId} (${selected.originalFilename})? All transactions created by this file will be marked CANCELLED_BY_USER. Transactions skipped as duplicates remain with their original file.`)) return
    setBusy(true); setError('')
    try {
      const file = await api.coinUploads.undo(selected.uploadId)
      setSelected(file)
      setRevision(value => value + 1)
      onChanged()
    } catch (e) { setError(e.message) }
    finally { setBusy(false) }
  }

  return <section aria-label="Coin upload history" className="form-card">
    <div className="section-header"><h3>Uploaded Coin files</h3>
      <button type="button" className="secondary" disabled={loading || busy} onClick={() => setRevision(value => value + 1)}>Refresh history</button></div>
    {error && <p className="error" role="alert">{error}</p>}
    {loading ? <p role="status">Loading uploaded files…</p> : <CoinFileTable files={files.content} onSelect={select} disabled={busy} />}
    <Pager value={files} setValue={setFiles} loading={loading || busy} />
    {selected && <section aria-label="Selected upload">
      <h4>{selected.originalFilename} · Upload #{selected.uploadId}</h4>
      <p>Status: <strong>{selected.status}</strong>{selected.previousUploadId != null && ` · Reload of upload #${selected.previousUploadId}`}</p>
      {selected.cancelledAt && <p>Cancelled: {selected.cancelledAt}. Source details and original counts are retained.</p>}
      {!hasDetails(selected) ? <p>Row details and undo are unavailable. Legacy uploads have no reliable transaction links; failed attempts have no committed rows. Uploads requiring recovery must be reviewed before retrying.</p> : <>
        <p>Undo affects only transactions created by this file. Duplicate references belong to the file that originally posted them. Saved valuations remain unchanged.</p>
        {selected.status === 'COMPLETED' && <button type="button" className="secondary" disabled={busy || uploading} onClick={undo}>{busy ? 'Undoing…' : 'Undo whole file'}</button>}
        {selected.status === 'CANCELLED_BY_USER' && <button type="button" className="primary" disabled={busy || uploading} onClick={onReload}>Select CSV to load again</button>}
        <label>Show records<select value={view} disabled={busy} onChange={event => { setView(event.target.value); setRows(emptyPage) }}>
          <option value="">All source rows</option>
          {Object.entries(labels).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
          <option value="transactions">Transactions created by this file</option>
        </select></label>
        {detailsLoading ? <p role="status">Loading file details…</p> : view === 'transactions'
          ? <CoinFileTransactions transactions={rows.content} /> : <CoinSourceRows rows={rows.content} />}
        <Pager value={rows} setValue={setRows} loading={detailsLoading || busy} />
      </>}
    </section>}
  </section>
}

export function CoinFileTable({ files, onSelect, disabled }) {
  return <div className="table-wrap"><table><thead><tr><th>File</th><th>Uploaded</th><th>Status</th><th>Total</th><th>Posted</th><th>Ignored PROCESSING</th><th>Duplicates</th><th>Details</th></tr></thead>
    <tbody>{files.length === 0 ? <tr><td colSpan="8">No uploaded files yet.</td></tr> : files.map(file => <tr key={file.uploadId}>
      <td>{file.originalFilename} · #{file.uploadId}</td><td>{file.createdAt}</td><td>{file.status}</td>
      <td>{file.totalRows ?? '—'}</td><td>{file.postedRows ?? '—'}</td><td>{file.processingRows ?? '—'}</td><td>{file.duplicateRows ?? '—'}</td>
      <td><button type="button" disabled={disabled} onClick={() => onSelect(file)}>View upload #{file.uploadId}</button></td>
    </tr>)}</tbody></table></div>
}

export function CoinSourceRows({ rows }) {
  return <div className="table-wrap"><table><thead><tr><th>Data row</th><th>Outcome</th><th>Order ID</th><th>Source status</th><th>Transaction</th><th>Source details</th></tr></thead>
    <tbody>{rows.length === 0 ? <tr><td colSpan="6">No matching source rows.</td></tr> : rows.map(row => <tr key={row.rowNumber}>
      <td>{row.rowNumber}</td><td>{labels[row.outcome] || row.outcome}</td><td>{row.source.exchangeOrderId ?? '—'}</td><td>{row.source.status ?? '—'}</td>
      <td>{row.transactionId ? `#${row.transactionId} · ${row.transactionStatus ?? 'Status unavailable'}` : '—'}{row.duplicateOfRowNumber != null && ` · Duplicate of data row ${row.duplicateOfRowNumber}`}</td>
      <td><details><summary>View source row {row.rowNumber}</summary><dl>{Object.entries(row.source).map(([key, value]) => <div key={key}><dt>{sourceLabels[key] || key}</dt><dd style={{ whiteSpace: 'pre-wrap', overflowWrap: 'anywhere' }}>{value ?? '—'}</dd></div>)}</dl></details></td>
    </tr>)}</tbody></table></div>
}

export function CoinFileTransactions({ transactions }) {
  return <div className="table-wrap"><table><thead><tr><th>Transaction</th><th>Order ID</th><th>Type</th><th>Date</th><th>Amount</th><th>Units</th><th>Status</th></tr></thead>
    <tbody>{transactions.length === 0 ? <tr><td colSpan="7">This file created no transactions.</td></tr> : transactions.map(txn => <tr key={txn.mutualFundTxnId}>
      <td>#{txn.mutualFundTxnId}</td><td>{txn.exchangeOrderId}</td><td>{txn.transactionType}</td><td>{txn.txnDate}</td><td>{txn.amount}</td><td>{txn.units}</td><td>{txn.status}</td>
    </tr>)}</tbody></table></div>
}
