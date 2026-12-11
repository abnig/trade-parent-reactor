import DateInput from './DateInput'
import CoinUploadForm from './CoinUploadForm'
import CoinUploadHistory from './CoinUploadHistory'
import { useEffect, useRef, useState } from 'react'
import api from '../api/api'
import Pagination from './Pagination'
import { formatDisplayDate } from '../utils/date'

const empty = { mutualFundId: '', transactionType: 'BUY', amount: '', units: '', avgPrice: '', txnDate: '', status: '', exchangeOrderId: '', remarks: '', tag: '', settlementId: '' }
const initialPage = { page: 0, size: 20, totalPages: 0, totalElements: 0, first: true, last: true }

export default function MutualFundTransactions() {
  const [items, setItems] = useState([])
  const [funds, setFunds] = useState([])
  const [fundsLoading, setFundsLoading] = useState(true)
  const [fundsError, setFundsError] = useState('')
  const [paging, setPaging] = useState(initialPage)
  const [selectedFundId, setSelectedFundId] = useState('')
  const [form, setForm] = useState(empty)
  const [editingId, setEditingId] = useState(null)
  const [showForm, setShowForm] = useState(false)
  const [error, setError] = useState('')
  const [loading, setLoading] = useState(true)
  const [refreshKey, setRefreshKey] = useState(0)
  const [transactionSummary, setTransactionSummary] = useState(null)
  const [summaryLoading, setSummaryLoading] = useState(true)
  const [summaryError, setSummaryError] = useState('')
  const [summaryRefreshKey, setSummaryRefreshKey] = useState(0)
  const [uploading, setUploading] = useState(false)
  const [uploadMessage, setUploadMessage] = useState('')
  const [uploadFile, setUploadFile] = useState(null)
  const [showHistory, setShowHistory] = useState(false)
  const uploadInput = useRef(null)

  useEffect(() => {
    if (!selectedFundId) {
      setItems([])
      setLoading(false)
      return
    }
    let active = true
    const load = async () => {
      try {
        setLoading(true)
        const response = await api.transactions.byFund(selectedFundId, paging)
        if (!active) return
        setItems(response.content)
        setPaging(response)
        setError('')
      } catch (e) {
        if (active) setError(e.message)
      } finally {
        if (active) setLoading(false)
      }
    }
    load()
    return () => { active = false }
  }, [paging.page, paging.size, selectedFundId, refreshKey])

  useEffect(() => {
    let active = true
    setFundsLoading(true)
    setFundsError('')
    api.transactions.fundInvestments()
      .then((response) => { if (active) setFunds(response) })
      .catch((e) => { if (active) setFundsError(e.message || 'Failed to load fund totals.') })
      .finally(() => { if (active) setFundsLoading(false) })
    return () => { active = false }
  }, [summaryRefreshKey])

  useEffect(() => {
    let active = true
    if (!selectedFundId) return
    const loadSummary = async () => {
      try {
        setSummaryLoading(true)
        const response = await api.transactions.summary({ mutualFundId: selectedFundId || 0 })
        if (!active) return
        setTransactionSummary(response)
        setSummaryError('')
      } catch (e) {
        if (active) setSummaryError(e.message)
      } finally {
        if (active) setSummaryLoading(false)
      }
    }
    loadSummary()
    return () => { active = false }
  }, [selectedFundId, summaryRefreshKey])

  const reload = () => setRefreshKey((key) => key + 1)
  const reloadSummary = () => setSummaryRefreshKey((key) => key + 1)
  const reset = () => { setForm(empty); setEditingId(null); setShowForm(false) }
  const fundName = (id) => funds.find((fund) => String(fund.mutualFundId) === String(id))?.mutualFundName || `Fund #${id}`

  const submit = async (event) => {
    event.preventDefault()
    try {
      const data = {
        mutualFundId: Number(form.mutualFundId), transactionType: form.transactionType,
        amount: Number(form.amount), units: Number(form.units), avgPrice: Number(form.avgPrice),
        txnDate: form.txnDate,
        status: form.status, exchangeOrderId: form.exchangeOrderId, remarks: form.remarks, tag: form.tag, settlementId: form.settlementId
      }
      if (editingId) await api.transactions.update(editingId, { ...data, mutualFundTxnId: editingId })
      else await api.transactions.create(data)
      reset()
      reload()
      reloadSummary()
    } catch (e) { setError(e.message) }
  }

  const remove = async (id) => {
    if (!window.confirm('Delete this transaction?')) return
    try {
      await api.transactions.remove(id)
      reloadSummary()
      if (items.length === 1 && paging.page > 0) setPaging(c => ({ ...c, page: c.page - 1 }))
      else reload()
    } catch (e) { setError(e.message) }
  }

  const selectFund = (value) => {
    setItems([])
    setError('')
    setLoading(Boolean(value))
    setSummaryLoading(true)
    setSelectedFundId(value)
    setPaging((current) => ({ ...current, page: 0 }))
  }

  const upload = (event) => {
    const file = event.target.files?.[0]
    if (file) { setUploadFile(file); setUploadMessage(''); setError('') }
    event.target.value = ''
  }

  const imported = (file) => {
    setUploadFile(null)
    setShowHistory(true)
    setUploadMessage(`${file.name}: import completed.`)
  }

  return <section>
    <div className="section-header"><div><h2>Mutual Fund Transactions</h2><p>Track purchases, redemptions and other transactions.</p></div><div className="section-actions"><button type="button" className="primary" onClick={() => { reset(); setShowForm(true) }}>Add Single Transaction</button><button type="button" className="primary" disabled={uploading} onClick={() => uploadInput.current?.click()}>{uploading ? 'Importing…' : 'Upload Zerodha Transactions File'}</button><input ref={uploadInput} className="visually-hidden" type="file" accept=".csv,text/csv" onChange={upload} /></div></div>
    {error && <div className="error">{error}</div>}
    {uploadMessage && <div className="success" role="status">{uploadMessage}</div>}
    {uploadFile && <CoinUploadForm file={uploadFile} uploading={uploading} setUploading={setUploading}
      onCancel={() => setUploadFile(null)} onImported={imported} onSettled={() => { reload(); reloadSummary() }} />}
    <button type="button" className="secondary" onClick={() => setShowHistory(value => !value)}>{showHistory ? 'Hide upload history' : 'View uploaded files'}</button>
    {showHistory && <CoinUploadHistory refreshKey={refreshKey} uploading={uploading}
      onChanged={() => { reset(); reload(); reloadSummary() }} onReload={() => uploadInput.current?.click()} />}
    {showForm && <form className="form-card" onSubmit={submit}><div className="form-grid">
      <label>Mutual Fund<select required value={form.mutualFundId} onChange={e => setForm({ ...form, mutualFundId: e.target.value })}><option value="">Select fund</option>{funds.map(f => <option key={f.mutualFundId} value={f.mutualFundId}>{f.mutualFundName}</option>)}</select></label>
      <label>Transaction Type<select value={form.transactionType} onChange={e => setForm({ ...form, transactionType: e.target.value })}><option value="BUY">BUY</option><option value="SELL">SELL</option></select></label>
      <label>Amount<input required type="number" min="0" step="0.01" value={form.amount} onChange={e => setForm({ ...form, amount: e.target.value })} /></label>
      <label>Units<input required type="number" min="0" step="0.001" value={form.units} onChange={e => setForm({ ...form, units: e.target.value })} /></label>
      <label>Average Price<input required type="number" min="0" step="0.001" value={form.avgPrice} onChange={e => setForm({ ...form, avgPrice: e.target.value })} /></label>
      <label>Transaction Date<DateInput required value={form.txnDate} onChange={value => setForm({ ...form, txnDate: value })} /></label>
      <TransactionMetadataFields form={form} setForm={setForm} />
    </div><div className="form-actions"><button type="button" className="secondary" onClick={reset}>Cancel</button><button className="primary" type="submit">{editingId ? 'Update' : 'Create'}</button></div></form>}
    <div className="filter-card"><label>Filter by Mutual Fund<select value={selectedFundId} onChange={e => selectFund(e.target.value)}><option value="">All Mutual Funds</option>{funds.map(f => <option key={f.mutualFundId} value={f.mutualFundId}>{f.mutualFundName}</option>)}</select></label>{selectedFundId && <button className="secondary clear-filter" type="button" onClick={() => selectFund('')}>Clear Filter</button>}</div>
    {selectedFundId && <section className="transaction-summary" aria-label="Transaction summary">
      {summaryLoading ? <p className="summary-label">Loading transaction summary...</p> : summaryError ? <p className="error" role="alert">Unable to load transaction summary: {summaryError}</p> : <>
        <div className="summary-item"><span className="summary-label">Total Transaction Value</span><strong>{formatCurrency(transactionSummary?.totalValue)}</strong></div>
        <div className="summary-item"><span className="summary-label">Total Transaction Units</span><strong>{formatUnits(transactionSummary?.totalUnits)}</strong></div>
      </>}
    </section>}
    {!selectedFundId ? <FundInvestmentOverview funds={funds} loading={fundsLoading} error={fundsError} /> : <>
    <div className="table-wrap"><table><thead><tr><th>Mutual Fund</th><th>Type</th><th>Amount</th><th>Units</th><th>Avg Price</th><th>Transaction Date</th><th>Order Metadata</th><th>Actions</th></tr></thead><tbody>
      {loading ? <tr><td colSpan="8" className="empty">Loading...</td></tr> : items.length === 0 ? <tr><td colSpan="8" className="empty">No transactions found.</td></tr> : items.map(t => <tr key={t.mutualFundTxnId}><td>{fundName(t.mutualFundId)}</td><td>{t.transactionType}</td><td>{formatNumber(t.amount)}</td><td>{formatNumber(t.units)}</td><td>{formatNumber(t.avgPrice)}</td><td>{formatDate(t.txnDate)}</td><td><TransactionMetadataDetails transaction={t} /></td><td>{t.sourceUploadId != null ? <span>Imported · Upload #{t.sourceUploadId}. Use file undo to change.</span> : <div className="actions"><button onClick={() => { setForm({ mutualFundId: String(t.mutualFundId), transactionType: t.transactionType || 'BUY', amount: String(t.amount ?? ''), units: String(t.units ?? ''), avgPrice: String(t.avgPrice ?? ''), txnDate: toInputDate(t.txnDate), status: t.status ?? '', exchangeOrderId: t.exchangeOrderId ?? '', remarks: t.remarks ?? '', tag: t.tag ?? '', settlementId: t.settlementId ?? '' }); setEditingId(t.mutualFundTxnId); setShowForm(true) }}>Edit</button><button className="danger-text" onClick={() => remove(t.mutualFundTxnId)}>Delete</button></div>}</td></tr>)}
    </tbody></table></div>
    {!loading && <Pagination {...paging} loading={loading} onPrevious={() => setPaging(c => ({ ...c, page: c.page - 1 }))} onNext={() => setPaging(c => ({ ...c, page: c.page + 1 }))} onSizeChange={(size) => setPaging(c => ({ ...c, page: 0, size }))} />}
    </>}
  </section>
}

function formatNumber(value) { return Number(value || 0).toLocaleString(undefined, { minimumFractionDigits: 2, maximumFractionDigits: 2 }) }
function formatCurrency(value) { return new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', minimumFractionDigits: 2, maximumFractionDigits: 2 }).format(Number(value ?? 0)) }
function formatUnits(value) { return new Intl.NumberFormat('en-IN', { minimumFractionDigits: 0, maximumFractionDigits: 4 }).format(Number(value ?? 0)) }
function formatDate(value) { return formatDisplayDate(value) }
function toInputDate(value) { return value ? formatDate(value) : '' }

export function FundInvestmentOverview({ funds, loading, error }) {
  return <section aria-label="Investment totals by fund">
    <p className="transaction-note">Select a fund from the drop-down above to see its individual transactions.</p>
    <p className="transaction-note">Total invested amount is purchases minus redemptions.</p>
    <div className="table-wrap"><table>
      <thead><tr><th>Mutual Fund</th><th>Total Invested Amount</th></tr></thead>
      <tbody>{loading ? <tr><td colSpan="2" className="empty">Loading fund totals...</td></tr>
        : error ? <tr><td colSpan="2" className="error" role="alert">Unable to load fund totals: {error}</td></tr>
        : funds.length === 0 ? <tr><td colSpan="2" className="empty">No mutual funds found.</td></tr>
        : funds.map(fund => <tr key={fund.mutualFundId}>
          <td>{fund.mutualFundName}</td><td>{formatCurrency(fund.totalInvested)}</td>
        </tr>)}</tbody>
      {!loading && !error && <tfoot><tr>
        <th scope="row">Grand Total</th>
        <td><strong>{formatCurrency(funds.reduce((total, fund) => total + Number(fund.totalInvested ?? 0), 0))}</strong></td>
      </tr></tfoot>}
    </table></div>
  </section>
}

const metadataFields = [
  ['status', 'Status'], ['exchangeOrderId', 'Exchange Order ID'],
  ['settlementId', 'Settlement ID'], ['remarks', 'Remarks'], ['tag', 'Tag']
]

export function TransactionMetadataFields({ form, setForm }) {
  return <>{metadataFields.map(([key, label]) => <label key={key}>{label}
    {key === 'status'
      ? <select value={form.status} onChange={event => setForm({ ...form, status: event.target.value })}>
        <option value="">Select status</option>
        {form.status && !['Processed', 'Completed'].includes(form.status) &&
          <option value={form.status} disabled>Current: {form.status}</option>}
        <option value="Processed">Processed</option>
        <option value="Completed">Completed</option>
      </select>
      : key === 'remarks' || key === 'tag'
      ? <textarea value={form[key]} onChange={event => setForm({ ...form, [key]: event.target.value })} />
      : <input value={form[key]} onChange={event => setForm({ ...form, [key]: event.target.value })} />}
  </label>)}</>
}

export function TransactionMetadataDetails({ transaction }) {
  const present = metadataFields.filter(([key]) => transaction[key] != null && transaction[key] !== '')
  if (!present.length) return '—'
  return <details><summary>{transaction.status || 'View metadata'}</summary>
    <dl>{present.map(([key, label]) => <div key={key}><dt>{label}</dt>
      <dd style={{ whiteSpace: 'pre-wrap', overflowWrap: 'anywhere' }}>{transaction[key]}</dd></div>)}</dl>
  </details>
}
