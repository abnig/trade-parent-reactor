import test from 'node:test'
import assert from 'node:assert/strict'
import { renderToStaticMarkup } from 'react-dom/server'
import { CoinFileTable, CoinSourceRows, CoinFileTransactions } from './CoinUploadHistory'
import { normalizedTransactions } from './investmentHistory'

test('history distinguishes reload generations and retains original counts after cancellation', () => {
  const html = renderToStaticMarkup(<CoinFileTable onSelect={() => {}} files={[
    { uploadId: 10, originalFilename: 'orders.csv', status: 'CANCELLED_BY_USER', postedRows: 2, processingRows: 1, duplicateRows: 3, totalRows: 6 },
    { uploadId: 11, originalFilename: 'orders.csv', status: 'COMPLETED', postedRows: 2, processingRows: 1, duplicateRows: 3, totalRows: 6 }
  ]} />)
  assert.match(html, /View upload #10/)
  assert.match(html, /View upload #11/)
  assert.match(html, /CANCELLED_BY_USER/)
  assert.match(html, /Ignored PROCESSING/)
  assert.match(html, /<td>6<\/td><td>2<\/td><td>1<\/td><td>3<\/td>/)
})

test('source history preserves ignored status, exact IDs and decimals and escapes CSV content', () => {
  const html = renderToStaticMarkup(<CoinSourceRows rows={[
    { rowNumber: 1, outcome: 'IGNORED_PROCESSING', source: { status: 'PROCESSING', exchangeOrderId: '00001', amount: '9999999999999999.99', remarks: '<script>private</script>' } },
    { rowNumber: 2, outcome: 'DUPLICATE_SKIPPED', transactionId: '9007199254740993', duplicateOfRowNumber: 1, transactionStatus: 'CANCELLED_BY_USER', source: { status: 'COMPLETE' } }
  ]} />)
  assert.match(html, /00001/)
  assert.match(html, /9999999999999999.99/)
  assert.match(html, /Ignored PROCESSING/)
  assert.match(html, /9007199254740993/)
  assert.match(html, /Duplicate of data row 1/)
  assert.match(html, /CANCELLED_BY_USER/)
  assert.doesNotMatch(html, /<script>/)
  assert.doesNotMatch(html, /<button[^>]*>.*Cancel/)
})

test('transaction audit shows cancellation without offering row edits or cancellation', () => {
  const html = renderToStaticMarkup(<CoinFileTransactions transactions={[
    { mutualFundTxnId: 1, exchangeOrderId: '0001', status: 'CANCELLED_BY_USER', amount: '10.00', units: '1', transactionType: 'BUY', txnDate: '01-Dec-2026' }
  ]} />)
  assert.match(html, /CANCELLED_BY_USER/)
  assert.doesNotMatch(html, /<button|Edit|Delete/)
})

test('return and investment calculations exclude cancelled rows while keeping null statuses', () => {
  const rows = normalizedTransactions([
    { mutualFundId: 1, status: 'CANCELLED_BY_USER', amount: 900, txnDate: '2026-12-01', transactionType: 'BUY' },
    { mutualFundId: 1, status: null, amount: 10, txnDate: '2026-12-01', transactionType: 'BUY' }
  ], 1)
  assert.equal(rows.length, 1)
  assert.equal(rows[0].change, 10)
})
