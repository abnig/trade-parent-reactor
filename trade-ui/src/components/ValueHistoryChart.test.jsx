import test from 'node:test'
import assert from 'node:assert/strict'
import { renderToStaticMarkup } from 'react-dom/server'
import { valueHistory } from './analyticsMetrics'
import { investmentHistory } from './investmentHistory'
import { benchmarkHistory, benchmarkChart, seriesPath } from './benchmarkHistory'
import ValueHistoryChart, { BenchmarkChart, BenchmarkControls } from './ValueHistoryChart'

const candle = (close, open = close, high = close, low = close) => ({ close, open, high, low })
const snapshot = (day, totalValue, sensex, nifty50 = null, mutualFundId = 1, valId = day) => ({
  valId, mutualFundId, valueAsOfDate: `2026-01-${String(day).padStart(2, '0')}T00:00:00`,
  totalValue, sensex, nifty50
})
const rows = values => valueHistory(values, 1)
const near = (actual, expected) => assert.ok(Math.abs(actual - expected) < 1e-9, `${actual} != ${expected}`)

test('fund rupees and benchmark points share a 100 baseline and preserve the raw values', () => {
  const values = rows([snapshot(1, 250000, candle(80000)), snapshot(2, 275000, candle(81600))])
  const history = benchmarkHistory(values)
  assert.equal(history.baseline.date.getDate(), 1)
  near(history.rows[0].fundIndex, 100)
  near(history.rows[0].benchmarkIndex, 100)
  near(history.rows[1].fundIndex, 110)
  near(history.rows[1].benchmarkIndex, 102)
  assert.equal(history.rows[1].value, 275000)
  assert.equal(history.rows[1].benchmarkValue, 81600)
  assert.equal(values[0].fundIndex, undefined)
})

test('normalization starts at the first shared positive observation and keeps later zero fund values', () => {
  const history = benchmarkHistory(rows([snapshot(1, 100, null), snapshot(2, 0, candle(80)),
    snapshot(3, 200, candle(80)), snapshot(4, 0, candle(88))]))
  assert.equal(history.baseline.date.getDate(), 3)
  assert.deepEqual(history.rows.map(row => row.fundIndex), [null, null, 100, 0])
  near(history.rows.at(-1).benchmarkIndex, 110)
  const chart = benchmarkChart(history, [])
  assert.deepEqual(chart.points.map(point => point.date.getDate()), [3, 4])
})

test('changing the inclusive date range recalculates both bases within that range and ignores other funds', () => {
  const values = [snapshot(1, 100, candle(80)), snapshot(2, 200, candle(100)),
    snapshot(3, 220, candle(105)), snapshot(2, 999, candle(999), null, 2, 22)]
  const full = benchmarkHistory(rows(values))
  near(full.rows.at(-1).fundIndex, 220)
  const filtered = benchmarkHistory(valueHistory(values, '1', '02-Jan-2026', '03-Jan-2026'))
  assert.equal(filtered.rows.length, 2)
  assert.equal(filtered.baseline.date.getDate(), 2)
  near(filtered.rows[1].fundIndex, 110)
  near(filtered.rows[1].benchmarkIndex, 105)
  assert.equal(benchmarkHistory(valueHistory(values, 1, '04-Jan-2026')).baseline, null)
})

test('every SENSEX and NIFTY50 OHLC choice uses its own prices and baseline', () => {
  const values = rows([
    snapshot(1, 100, candle(80, 70, 90, 60), candle(20, 18, 22, 16)),
    snapshot(2, 120, candle(88, 84, 99, 63), candle(21, 19.8, 26.4, 20))
  ])
  const expected = { sensex: { close: 110, open: 120, high: 110, low: 105 },
    nifty50: { close: 105, open: 110, high: 120, low: 125 } }
  for (const [benchmark, prices] of Object.entries(expected)) {
    for (const [price, index] of Object.entries(prices)) {
      const history = benchmarkHistory(values, benchmark, price)
      near(history.rows[0].benchmarkIndex, 100)
      near(history.rows[1].benchmarkIndex, index)
    }
  }
  const partial = rows([snapshot(1, 100, candle(80), null), snapshot(2, 120, candle(88), candle(20))])
  assert.equal(benchmarkHistory(partial, 'sensex').baseline.date.getDate(), 1)
  assert.equal(benchmarkHistory(partial, 'nifty50').baseline.date.getDate(), 2)
})

test('missing and invalid benchmark prices remain gaps without a zero or carried-forward candle', () => {
  for (const missing of [null, undefined, '', ' ', 0, -1, 'bad', Infinity]) {
    const history = benchmarkHistory(rows([snapshot(1, 100, candle(80)),
      snapshot(2, 110, candle(missing)), snapshot(3, 120, candle(88))]))
    assert.equal(history.rows[1].benchmarkValue, null)
    assert.equal(history.rows[1].benchmarkIndex, null)
    for (const scale of ['indexed', 'actual']) {
      const chart = benchmarkChart(history, [], scale)
      const path = seriesPath(chart.points, 'benchmarkY')
      assert.equal((path.match(/M /g) || []).length, 2)
      assert.doesNotMatch(path, /L |NaN|Infinity/)
      assert.equal(chart.points[1].benchmarkY, null)
      assert.equal(chart.points.length, 3)
    }
  }
})

test('actual values keep net investment on the rupee axis including transaction-only dates', () => {
  const values = rows([snapshot(2, 1000, candle(80000)), snapshot(4, 1200, candle(82000))])
  const transactions = [{ mutualFundId: 1, txnDate: '2026-01-01', amount: 900, transactionType: 'BUY' },
    { mutualFundId: 1, txnDate: '2026-01-03', amount: 100, transactionType: 'BUY' }]
  const investments = investmentHistory(transactions, 1, values.map(row => row.date), '02-Jan-2026', '04-Jan-2026')
  const chart = benchmarkChart(benchmarkHistory(values), investments, 'actual')
  assert.deepEqual(chart.investmentPoints.map(point => point.invested), [900, 1000, 1000])
  assert.ok(chart.yTicks.every(tick => tick.value < 2000))
  assert.ok(chart.rightTicks.every(tick => tick.value > 70000))
  assert.equal(chart.points[0].invested, 900)
  assert.equal(chart.points[1].invested, 1000)
  assert.match(seriesPath(chart.investmentPoints, 'y', true), /H .* V /)
  const indexed = benchmarkChart(benchmarkHistory(values), investments)
  assert.equal(indexed.investmentPoints.length, 3)
  near(indexed.investmentPoints[0].investmentIndex, 100)
  near(indexed.investmentPoints[1].investmentIndex, 1000 / 900 * 100)
  assert.equal(indexed.rightTicks.length, 0)
})

test('indexed investment includes opening purchases, transaction-only dates, and later zero or negative balances', () => {
  const values = rows([snapshot(2, 110, candle(80)), snapshot(7, 0, candle(88))])
  const transactions = [
    { mutualFundId: 1, txnDate: '2026-01-01', amount: 100, transactionType: 'BUY' },
    { mutualFundId: 1, txnDate: '2026-01-03', amount: 100, transactionType: 'BUY' },
    { mutualFundId: 1, txnDate: '2026-01-04', amount: 50, transactionType: 'SELL' },
    { mutualFundId: 1, txnDate: '2026-01-05', amount: 150, transactionType: 'SELL' },
    { mutualFundId: 1, txnDate: '2026-01-06', amount: 25, transactionType: 'SELL' }
  ]
  const investments = investmentHistory(transactions, 1, values.map(row => row.date), '02-Jan-2026', '07-Jan-2026')
  const chart = benchmarkChart(benchmarkHistory(values), investments)
  assert.equal(chart.investmentBase, 100)
  assert.deepEqual(chart.investmentPoints.map(point => point.date.getDate()), [2, 3, 4, 5, 6, 7])
  assert.deepEqual(chart.investmentPoints.map(point => point.investmentIndex), [100, 200, 150, 0, -25, -25])
  assert.equal(chart.points[0].investmentIndex, 100)
  assert.equal(chart.points[1].investmentIndex, -25)
  assert.ok(chart.yTicks[0].value > 200)
  assert.ok(chart.yTicks.at(-1).value < -25)
  assert.match(seriesPath(chart.investmentPoints, 'y', true), /H .* V /)
  assert.ok(chart.investmentPoints.every(point => Number.isFinite(point.y)))
})

test('date range, benchmark and price changes rebase investment on the same new starting date', () => {
  const source = [snapshot(1, 110, candle(80, null), null), snapshot(3, 240, candle(88, 80), candle(20))]
  const values = rows(source)
  const investments = [{ date: values[0].date, invested: 100 }, { date: values[1].date, invested: 200 }]
  const original = benchmarkChart(benchmarkHistory(values), investments)
  assert.equal(original.investmentBase, 100)
  assert.equal(original.points[1].investmentIndex, 200)
  for (const history of [benchmarkHistory(values, 'sensex', 'open'), benchmarkHistory(values, 'nifty50'),
    benchmarkHistory(valueHistory(source, 1, '03-Jan-2026'))]) {
    const chart = benchmarkChart(history, investments)
    assert.equal(chart.investmentBase, 200)
    assert.equal(chart.investmentPoints.length, 1)
    assert.equal(chart.investmentPoints[0].date.getDate(), 3)
    assert.equal(chart.investmentPoints[0].investmentIndex, 100)
    near(chart.points[0].y, chart.investmentPoints[0].y)
  }
})

test('nonpositive or missing starting investment leaves the indexed fund and benchmark visible with an explanation', () => {
  const values = rows([snapshot(1, 100, candle(80)), snapshot(2, 200, candle(88))])
  for (const invested of [0, -10, null, undefined]) {
    const investments = [{ date: values[0].date, invested }, { date: values[1].date, invested: 100 }]
    const chart = benchmarkChart(benchmarkHistory(values), investments)
    assert.equal(chart.investmentBase, null)
    assert.equal(chart.investmentPoints.length, 0)
    assert.equal(chart.points.length, 2)
    const html = renderToStaticMarkup(<BenchmarkChart values={values} investments={investments} />)
    assert.match(html, /Net investment cannot be indexed/)
    assert.match(html, /Fund and benchmark start at 100/)
    assert.match(html, /Choose Actual values to see its rupee amounts/)
    assert.doesNotMatch(html, /class="chart-investment-line"|NaN|Infinity/)
    if (invested != null) {
      const actual = benchmarkChart(benchmarkHistory(values), investments, 'actual')
      assert.equal(actual.investmentPoints[0].invested, invested)
      assert.ok(Number.isFinite(actual.investmentPoints[0].y))
    }
  }
})

test('a single observation, flat prices, absent benchmarks and negative net investment produce finite coordinates', () => {
  for (const values of [rows([snapshot(1, 0, null)]), rows([snapshot(1, 100, candle(80))]),
    rows([snapshot(1, 100, candle(80)), snapshot(2, 100, candle(80))])]) {
    const history = benchmarkHistory(values)
    for (const scale of ['indexed', 'actual']) {
      const chart = benchmarkChart(history, [{ date: values[0].date, invested: -50 }], scale)
      for (const point of [...chart.points, ...chart.investmentPoints]) {
        assert.ok(Number.isFinite(point.x))
        assert.ok(Number.isFinite(point.y))
        if (point.benchmarkY != null) assert.ok(Number.isFinite(point.benchmarkY))
      }
    }
  }
  assert.equal(benchmarkHistory([]).baseline, null)
})

test('the controls offer both benchmarks, all OHLC prices, both scales and forward changes', () => {
  const changes = []
  const controls = BenchmarkControls({ benchmark: 'sensex', price: 'close', scale: 'indexed',
    onBenchmarkChange: value => changes.push(value), onPriceChange: value => changes.push(value),
    onScaleChange: value => changes.push(value) })
  const selects = controls.props.children.map(label => label.props.children[1])
  assert.deepEqual(selects.map(select => select.props.value), ['sensex', 'close', 'indexed'])
  for (const [index, value] of [[0, 'nifty50'], [1, 'high'], [1, 'low'], [1, 'open'], [1, 'close'], [2, 'actual']]) {
    selects[index].props.onChange({ target: { value } })
  }
  assert.deepEqual(changes, ['nifty50', 'high', 'low', 'open', 'close', 'actual'])
  const html = renderToStaticMarkup(controls)
  for (const label of ['SENSEX', 'NIFTY50', 'Open', 'High', 'Low', 'Close', 'Indexed to 100', 'Actual values']) {
    assert.ok(html.includes(label))
  }
})

test('the default chart explains relative value change and exposes raw and indexed marker values', () => {
  const values = rows([snapshot(1, 1000, candle(80000)), snapshot(2, 1100, candle(81600))])
  const investments = [{ date: values[0].date, invested: 900 }, { date: values[1].date, invested: 1800 }]
  const html = renderToStaticMarkup(<ValueHistoryChart values={values} investments={investments} fundName="Example fund" />)
  for (const label of ['Relative value change', 'SENSEX Close', 'All three series start at 100 on 01-Jan-2026',
    'not investment returns', 'withdrawals', 'Total value ₹1,100.00', 'SENSEX Close 81,600.00 points',
    'Fund indexed 110.00', 'SENSEX Close indexed 102.00', 'Cumulative net investment (indexed)',
    'Net investment ₹1,800.00', 'Net investment indexed 200.00']) assert.ok(html.includes(label), label)
  assert.match(html, /value="sensex" selected=""/)
  assert.match(html, /value="close" selected=""/)
  assert.match(html, /value="indexed" selected=""/)
  assert.match(html, /class="chart-investment-line"/)
  assert.doesNotMatch(html, /NaN|Infinity/)
})

test('actual mode labels both axes and retains the investment and gain/loss tooltip', () => {
  const values = rows([snapshot(1, 1000, candle(80000), candle(24000, 23900, 24500, 23800))])
  const html = renderToStaticMarkup(<BenchmarkChart values={values} investments={[{ date: values[0].date, invested: 900 }]}
    benchmark="nifty50" price="high" scale="actual" />)
  for (const label of ['NIFTY50 High (points, right axis)', 'Cumulative net investment (₹, left axis)',
    'Fund value / net investment (₹)', 'Net investment ₹900.00', 'Gain/loss ₹100.00', '24,500.00 points']) {
    assert.ok(html.includes(label), label)
  }
  assert.doesNotMatch(html, /NaN|Infinity/)
})

test('a missing common starting point explains the unavailable comparison but actual history remains visible', () => {
  const values = rows([snapshot(1, 100, null), snapshot(2, 200, null)])
  const indexed = renderToStaticMarkup(<BenchmarkChart values={values} investments={[]} />)
  assert.match(indexed, /No common starting value/)
  assert.match(indexed, /Choose Actual values/)
  assert.doesNotMatch(indexed, /<svg/)
  const actual = renderToStaticMarkup(<BenchmarkChart values={values} investments={[]} scale="actual" />)
  assert.match(actual, /<svg/)
  assert.match(actual, /SENSEX Close unavailable for 2 of 2 valuation points/)
  assert.match(actual, /SENSEX Close Unavailable points/)
  assert.doesNotMatch(actual, /class="chart-point chart-benchmark-point"|NaN|Infinity/)
})
