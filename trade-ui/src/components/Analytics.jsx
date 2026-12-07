import DateInput from './DateInput'
import ValueHistoryChart from './ValueHistoryChart'
import { useEffect, useMemo, useState } from 'react'
import api from '../api/api'
import { investmentHistory } from './investmentHistory'
import { analyticsSummary, valueHistory } from './analyticsMetrics'
import AnalyticsSummary from './AnalyticsSummary'
import PortfolioAnalytics, { PORTFOLIO_SELECTION } from './PortfolioAnalytics'
import AnalyticsDetails, { AnalyticsResults, AnalyticsViewSelector } from './AnalyticsDetails'
import { dateRangeError } from '../utils/date'


export default function Analytics() {
  const [funds, setFunds] = useState([])
  const [values, setValues] = useState([])
  const [transactions, setTransactions] = useState([])
  const [selectedFundId, setSelectedFundId] = useState('')
  const [fromDate, setFromDate] = useState('')
  const [toDate, setToDate] = useState('')
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [view, setView] = useState('value')
  const rangeError = dateRangeError(fromDate, toDate)

  useEffect(() => {
    let active = true
    const load = async () => {
      try {
        setLoading(true)

        const fundData = await api.analytics.funds()
        if (!active) return

        setFunds(fundData)
        setError('')
      } catch (e) {
        if (active) setError(e.message || 'Failed to load analytics data.')
      } finally {
        if (active) setLoading(false)
      }
    }

    load()
    return () => { active = false }
  }, [])

  useEffect(() => {
    let active = true
    if (!selectedFundId || selectedFundId === PORTFOLIO_SELECTION) {
      setValues([])
      setTransactions([])
      if (selectedFundId === PORTFOLIO_SELECTION) {
        setError('')
        setLoading(false)
      }
      return () => { active = false }
    }

    setValues([])
    setTransactions([])
    const loadHistory = async () => {
      try {
        setLoading(true)
        const [response, transactionData] = await Promise.all([
          api.analytics.valueHistory(selectedFundId),
          api.analytics.transactionHistory(selectedFundId)
        ])
        if (!active) return
        // Validate before displaying a potentially misleading comparison.
        investmentHistory(transactionData, selectedFundId, [])
        setValues(response)
        setTransactions(transactionData)
        setError('')
      } catch (e) {
        if (active) setError(e.message || 'Failed to load value history.')
      } finally {
        if (active) setLoading(false)
      }
    }
    loadHistory()
    return () => { active = false }
  }, [selectedFundId])

  const selectedFund = funds.find(
    (fund) =>
      String(fund.mutualFundId) === String(selectedFundId)
  )

  const chartData = useMemo(() => valueHistory(values, selectedFundId, fromDate, toDate),
    [values, selectedFundId, fromDate, toDate])

  const summary = useMemo(() => analyticsSummary(transactions, values, selectedFundId, fromDate, toDate),
    [transactions, values, selectedFundId, fromDate, toDate])

  const investments = useMemo(() => investmentHistory(
    transactions, selectedFundId, chartData.map(item => item.date), fromDate, toDate
  ), [transactions, selectedFundId, chartData, fromDate, toDate])

  return (
    <section>
      <div className="section-header">
        <div>
          <h2>Analytics</h2>
          <p>
            Explore value history, cash flows, and holdings for a mutual fund.
          </p>
        </div>
      </div>

      {error && selectedFundId !== PORTFOLIO_SELECTION && (
        <div className="error">
          {error}
        </div>
      )}

      {/* Mutual Fund Selection */}
      <div className="filter-card analytics-filter">
        <label>
          Select Mutual Fund

          <select
            value={selectedFundId}
            onChange={(event) =>
              setSelectedFundId(
                event.target.value
              )
            }
            disabled={loading}
          >
            <option value="">
              Select Mutual Fund
            </option>
            <option value={PORTFOLIO_SELECTION}>All funds — Portfolio</option>

            {funds.map((fund) => (
              <option
                key={fund.mutualFundId}
                value={fund.mutualFundId}
              >
                {fund.mutualFundName}
              </option>
            ))}
          </select>
        </label>
        <label>
          From date
          <DateInput
            aria-invalid={Boolean(rangeError)}
            aria-describedby={rangeError ? "date-range-error" : undefined}
            value={fromDate}
            onChange={setFromDate}
            disabled={loading}
          />
        </label>
        <label>
          To date
          <DateInput
            aria-invalid={Boolean(rangeError)}
            aria-describedby={rangeError ? "date-range-error" : undefined}
            value={toDate}
            onChange={setToDate}
            disabled={loading}
          />
        </label>
      </div>

      {rangeError && (
        <div id="date-range-error" className="error" role="alert">{rangeError}</div>
      )}

      {selectedFundId === PORTFOLIO_SELECTION ? (
        rangeError ? <div className="analytics-empty"><h3>Invalid date range</h3><p>{rangeError}</p></div> :
          <PortfolioAnalytics key={`${fromDate}:${toDate}`} fromDate={fromDate} toDate={toDate}
            onSelectFund={fundId => { setSelectedFundId(String(fundId)); setView('value') }} />
      ) : (
      <AnalyticsResults fundId={selectedFundId} loading={loading} error={error} rangeError={rangeError}>
        <AnalyticsSummary summary={summary} fromDate={fromDate} toDate={toDate} />
        <AnalyticsViewSelector view={view} onChange={setView} />

        {view !== 'value' ? (
        <AnalyticsDetails view={view}
          transactions={transactions} values={values} fundId={selectedFundId} fromDate={fromDate} toDate={toDate} />

      ) : chartData.length === 0 ? (

        /* No data */
        <div className="analytics-empty">
          <h3>
            No value history available
          </h3>

          <p>
            {selectedFund?.mutualFundName ||
              'The selected fund'}{' '}
            has no fund values to plot in the selected range.
          </p>
        </div>

      ) : (

        <ValueHistoryChart values={chartData} investments={investments}
          fundName={selectedFund?.mutualFundName} />
        )}
      </AnalyticsResults>
      )}
    </section>
  )
}
