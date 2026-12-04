import { spacedDateTicks } from './chartTicks'

export const BENCHMARKS = { sensex: 'SENSEX', nifty50: 'NIFTY50' }
export const BENCHMARK_PRICES = { open: 'Open', high: 'High', low: 'Low', close: 'Close' }

function positiveNumber(value) {
  if (value == null || String(value).trim() === '') return null
  const number = Number(value)
  return Number.isFinite(number) && number > 0 ? number : null
}

function indexedValue(value, base) {
  if (value == null || base == null) return null
  const indexed = value / base * 100
  return Number.isFinite(indexed) ? indexed : null
}

// Receives the selected fund's chronologically ordered, date-filtered valuation rows.
export function benchmarkHistory(values, benchmark = 'sensex', price = 'close') {
  const rows = values.map(row => ({ ...row, benchmarkValue: positiveNumber(row[benchmark]?.[price]) }))
  const start = rows.findIndex(row => row.value > 0 && row.benchmarkValue !== null)
  const baseline = start < 0 ? null : rows[start]
  return {
    baseline,
    rows: rows.map((row, index) => ({
      ...row,
      fundIndex: index < start || !baseline ? null : indexedValue(row.value, baseline.value),
      benchmarkIndex: index < start || !baseline ? null : indexedValue(row.benchmarkValue, baseline.benchmarkValue)
    }))
  }
}

function axis(values, top, height) {
  const available = values.filter(value => value != null && Number.isFinite(value))
  if (!available.length) return { ticks: [], y: () => null }
  const low = available.reduce((min, value) => Math.min(min, value), Infinity)
  const high = available.reduce((max, value) => Math.max(max, value), -Infinity)
  const padding = high === low ? Math.max(Math.abs(high) * 0.05, 1) : (high - low) * 0.1
  const min = Math.max(low < 0 ? -Infinity : 0, low - padding)
  const max = high + padding
  const y = value => value == null ? null : top + (max - value) / (max - min) * height
  const ticks = Array.from({ length: 6 }, (_, index) => {
    const value = min + (max - min) * index / 5
    return { value, y: y(value) }
  }).reverse()
  return { ticks, y }
}

export function benchmarkChart(history, investments, scale = 'indexed') {
  const actual = scale === 'actual'
  const rows = actual ? history.rows : history.rows.filter(row => row.fundIndex !== null)
  const baselineTime = history.baseline?.date.getTime()
  const investedByDate = new Map(investments.map(row => [row.date.getTime(), row.invested]))
  const investmentBase = positiveNumber(investedByDate.get(baselineTime))
  const investmentIndex = row => row.date.getTime() >= baselineTime
    ? indexedValue(row.invested, investmentBase) : null
  // Use the same date as the fund/benchmark, retaining the cumulative opening balance.
  // A nonpositive base cannot be indexed; do not silently select a different start date.
  const flows = investments
    .filter(row => actual || (investmentBase !== null && row.date.getTime() >= baselineTime))
    .map(row => ({ ...row, investmentIndex: investmentIndex(row) }))
  const dates = [...new Set([...rows, ...flows].map(row => row.date.getTime()))].sort((a, b) => a - b)
  const width = Math.max(1400, dates.length * 40)
  const height = 480
  const margin = { top: 28, right: actual ? 105 : 40, bottom: 72, left: 100 }
  const plotWidth = width - margin.left - margin.right
  const plotHeight = height - margin.top - margin.bottom
  const first = dates[0]
  const span = dates.at(-1) - first
  const x = date => !span ? margin.left + plotWidth / 2 : margin.left + (date.getTime() - first) / span * plotWidth
  const left = axis(actual
    ? [...rows.map(row => row.value), ...flows.map(row => row.invested)]
    : [...rows.flatMap(row => [row.fundIndex, row.benchmarkIndex]), ...flows.map(row => row.investmentIndex)],
    margin.top, plotHeight)
  const right = actual ? axis(rows.map(row => row.benchmarkValue), margin.top, plotHeight) : left
  return {
    width, height, margin, plotWidth, plotHeight, investmentBase,
    yTicks: left.ticks, rightTicks: actual ? right.ticks : [],
    xTicks: spacedDateTicks(dates.map(time => ({ date: new Date(time), x: x(new Date(time)) }))),
    points: rows.map(row => ({ ...row, x: x(row.date),
      y: left.y(actual ? row.value : row.fundIndex),
      benchmarkY: right.y(actual ? row.benchmarkValue : row.benchmarkIndex),
      invested: investedByDate.get(row.date.getTime()),
      investmentIndex: investmentIndex({ date: row.date, invested: investedByDate.get(row.date.getTime()) }) })),
    investmentPoints: flows.map(row => ({ ...row, x: x(row.date), y: left.y(actual ? row.invested : row.investmentIndex) }))
  }
}

// A missing observation starts a new segment; it never joins across the gap.
export function seriesPath(points, yField = 'y', stepped = false) {
  let connected = false
  return points.map(point => {
    if (point[yField] == null || !Number.isFinite(point[yField])) {
      connected = false
      return ''
    }
    const command = connected ? (stepped ? `H ${point.x} V` : `L ${point.x}`) : `M ${point.x}`
    connected = true
    return `${command} ${point[yField]}`
  }).filter(Boolean).join(' ')
}
