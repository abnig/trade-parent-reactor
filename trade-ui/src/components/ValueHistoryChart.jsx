import { useMemo, useState } from 'react'
import { formatDisplayDate } from '../utils/date'
import { formatMetric } from './analyticsMetrics'
import { BENCHMARKS, BENCHMARK_PRICES, benchmarkHistory, benchmarkChart, seriesPath } from './benchmarkHistory'

const axisLabel = value => Math.abs(value) >= 1000000 ? `${(value / 1000000).toFixed(1)}M`
  : Math.abs(value) >= 1000 ? `${(value / 1000).toFixed(1)}K` : formatMetric(value)

export function BenchmarkControls({ benchmark, price, scale, onBenchmarkChange, onPriceChange, onScaleChange }) {
  return <div className="filter-card analytics-filter benchmark-controls">
    <label>Benchmark
      <select value={benchmark} onChange={event => onBenchmarkChange(event.target.value)}>
        {Object.entries(BENCHMARKS).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
      </select>
    </label>
    <label>Benchmark price
      <select value={price} onChange={event => onPriceChange(event.target.value)}>
        {Object.entries(BENCHMARK_PRICES).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
      </select>
    </label>
    <label>Scale
      <select value={scale} onChange={event => onScaleChange(event.target.value)}>
        <option value="indexed">Indexed to 100</option>
        <option value="actual">Actual values</option>
      </select>
    </label>
  </div>
}

export default function ValueHistoryChart({ values, investments, fundName }) {
  const [benchmark, setBenchmark] = useState('sensex')
  const [price, setPrice] = useState('close')
  const [scale, setScale] = useState('indexed')
  return <div className="analytics-card">
    <div className="analytics-card-header">
      <div><h3>{fundName || 'Mutual Fund'}</h3><p>Relative value change</p></div>
      <div className="analytics-summary">
        <span>{values.length} data point{values.length === 1 ? '' : 's'}</span>
        <strong>₹{formatMetric(values.at(-1)?.value)}</strong>
        <small>Latest total value</small>
      </div>
    </div>
    <BenchmarkControls benchmark={benchmark} price={price} scale={scale}
      onBenchmarkChange={setBenchmark} onPriceChange={setPrice} onScaleChange={setScale} />
    <BenchmarkChart values={values} investments={investments} fundName={fundName}
      benchmark={benchmark} price={price} scale={scale} />
  </div>
}

export function BenchmarkChart({ values, investments, fundName = 'selected mutual fund',
  benchmark = 'sensex', price = 'close', scale = 'indexed' }) {
  const history = useMemo(() => benchmarkHistory(values, benchmark, price), [values, benchmark, price])
  const chart = useMemo(() => benchmarkChart(history, investments, scale), [history, investments, scale])
  const actual = scale === 'actual'
  const label = `${BENCHMARKS[benchmark]} ${BENCHMARK_PRICES[price]}`
  const rightX = chart.width - chart.margin.right
  const bottom = chart.height - chart.margin.bottom
  const middleY = chart.margin.top + chart.plotHeight / 2
  const missing = history.rows.filter(row => row.benchmarkValue === null).length
  const investmentTooltip = point => `${formatDisplayDate(point.date)}: Net investment ₹${formatMetric(point.invested)}; ` +
    `Net investment indexed ${formatMetric(point.investmentIndex)}`
  const tooltip = point => `${formatDisplayDate(point.date)}: Total value ₹${formatMetric(point.value)}; ` +
    `${label} ${formatMetric(point.benchmarkValue)} points; ` +
    `Fund indexed ${formatMetric(point.fundIndex)}; ${label} indexed ${formatMetric(point.benchmarkIndex)}; ` +
    `Net investment ₹${formatMetric(point.invested)}; Net investment indexed ${formatMetric(point.investmentIndex)}` +
    (actual ? `; Gain/loss ₹${formatMetric(point.value - point.invested)}` : '')

  return <>
    <div className="chart-legend">
      <span><i className="chart-value-swatch" />Total value{actual ? ' (₹, left axis)' : ''}</span>
      <span><i className="chart-benchmark-swatch" />{label}{actual ? ' (points, right axis)' : ''}</span>
      <span><i className="chart-investment-swatch" />Cumulative net investment{actual ? ' (₹, left axis)' : ' (indexed)'}</span>
    </div>
    <p className="chart-explanation">This compares relative value change, not investment returns. SIPs, purchases and withdrawals also change the fund's total value.</p>
    <p className="chart-explanation" aria-live="polite">
      {actual ? 'Fund value and net investment use the left ₹ axis; the benchmark uses the right index-points axis.'
        : history.baseline ? `${chart.investmentBase === null ? 'Fund and benchmark' : 'All three series'} start at 100 on ${formatDisplayDate(history.baseline.date)}: each value ÷ its own starting value × 100. The starting date is the first date in this range with positive fund and benchmark values.` : ''}
      {' '}Net investment = BUY amounts − SELL amounts, including investments before the selected range.
      {!actual && history.baseline && chart.investmentBase === null && ' Net investment cannot be indexed because its starting amount is missing, zero or negative. Choose Actual values to see its rupee amounts.'}
      {' '}Benchmarks use saved candles on recorded valuation dates; missing candles remain gaps.
      {missing > 0 && ` ${label} unavailable for ${missing} of ${values.length} valuation points.`}
    </p>
    {!actual && !history.baseline ? <div className="analytics-empty" role="status">
      <h3>No common starting value</h3>
      <p>Indexed comparison needs a positive fund value and {label} on the same date in this range. Choose Actual values to see the available history.</p>
    </div> : <div className="analytics-chart-wrap" role="region" aria-label="Scrollable value and benchmark graph" tabIndex={0}>
      <svg className="analytics-chart" style={{ minWidth: chart.width }} viewBox={`0 0 ${chart.width} ${chart.height}`}
        role="img" aria-label={`Relative value change for ${fundName}: total value, cumulative net investment and ${label}, ${actual ? 'actual values with separate axes' : 'indexed to 100'}`}>
        <desc>Recorded fund values and cumulative net investment compared with {label}. Hover or focus a marker for original and indexed values. Missing benchmarks are gaps.</desc>
        {chart.yTicks.map(tick => <g key={tick.value}>
          <line x1={chart.margin.left} x2={rightX} y1={tick.y} y2={tick.y} className="chart-grid-line" />
          <text x={chart.margin.left - 12} y={tick.y + 5} textAnchor="end" className="chart-axis-text">
            {actual ? axisLabel(tick.value) : formatMetric(tick.value)}
          </text>
        </g>)}
        <line x1={chart.margin.left} x2={chart.margin.left} y1={chart.margin.top} y2={bottom} className="chart-axis-line" />
        <line x1={chart.margin.left} x2={rightX} y1={bottom} y2={bottom} className="chart-axis-line" />
        {actual && <>
          <line x1={rightX} x2={rightX} y1={chart.margin.top} y2={bottom} className="chart-axis-line" />
          {chart.rightTicks.map(tick => <text key={tick.value} x={rightX + 12} y={tick.y + 5} className="chart-axis-text">{axisLabel(tick.value)}</text>)}
          <text x={chart.width - 16} y={middleY} textAnchor="middle" transform={`rotate(90 ${chart.width - 16} ${middleY})`}
            className="chart-axis-title">{label} (points)</text>
        </>}
        {chart.xTicks.map((tick, index) => <g key={tick.date.getTime()}>
          <line x1={tick.x} x2={tick.x} y1={chart.margin.top} y2={bottom + 7} className="chart-grid-line" />
          <text x={tick.x} y={bottom + 28} textAnchor={chart.xTicks.length === 1 ? 'middle' : index === 0 ? 'start' : index === chart.xTicks.length - 1 ? 'end' : 'middle'}
            className="chart-axis-text">{formatDisplayDate(tick.date)}</text>
        </g>)}
        <path d={seriesPath(chart.points)} fill="none" className="chart-line" />
        <path d={seriesPath(chart.points, 'benchmarkY')} fill="none" className="chart-benchmark-line" />
        {chart.investmentPoints.length > 0 && <path d={seriesPath(chart.investmentPoints, 'y', true)} fill="none" className="chart-investment-line" />}
        {chart.investmentPoints.filter(point => point.y !== null).map(point => <circle key={point.date.getTime()} cx={point.x} cy={point.y} r="3" fill="black" tabIndex={0}
          aria-label={investmentTooltip(point)}>
          <title>{investmentTooltip(point)}</title>
        </circle>)}
        {chart.points.map(point => <g key={point.valId}>
          <circle cx={point.x} cy={point.y} r="5" className="chart-point" tabIndex={0} aria-label={tooltip(point)}><title>{tooltip(point)}</title></circle>
          {point.benchmarkY !== null && <circle cx={point.x} cy={point.benchmarkY} r="5" className="chart-point chart-benchmark-point"
            tabIndex={0} aria-label={tooltip(point)}><title>{tooltip(point)}</title></circle>}
        </g>)}
        <text x={18} y={middleY} textAnchor="middle" transform={`rotate(-90 18 ${middleY})`} className="chart-axis-title">
          {actual ? 'Fund value / net investment (₹)' : 'Relative value (start = 100)'}
        </text>
        <text x={chart.margin.left + chart.plotWidth / 2} y={chart.height - 10} textAnchor="middle" className="chart-axis-title">Value as of</text>
      </svg>
    </div>}
  </>
}
