import test from 'node:test'
import assert from 'node:assert/strict'
import { renderToStaticMarkup } from 'react-dom/server'
import CoinUploadForm from './CoinUploadForm'

const render = (uploading = false) => renderToStaticMarkup(<CoinUploadForm
  file={{ name: 'orders.csv' }} uploading={uploading} setUploading={() => {}}
  onCancel={() => {}} onImported={() => {}} onSettled={() => {}} />)

test('Coin upload needs only the selected file and offers enabled import and cancel actions', () => {
  const html = render()
  assert.match(html, /Import orders\.csv/)
  assert.match(html, /<button type="submit"[^>]*>Import Coin CSV<\/button>/)
  assert.match(html, />Cancel<\/button>/)
  assert.doesNotMatch(html, /disabled|Loading broker accounts/)
})

test('Coin upload leaves account, dates, posting and fund matching to the backend', () => {
  const html = render()
  for (const text of ['Broker account', 'Export start date', 'Export end date', 'Dates in the CSV', 'Import completed orders as', 'Add fund match', 'Match records with missing fund details', 'CSV record number']) {
    assert.ok(!html.includes(text), text)
  }
  assert.doesNotMatch(html, /<input|<select|<fieldset|PROCESSING|COMPLETE|duplicate orders/)
})

test('Coin upload disables both actions and shows progress while importing', () => {
  const html = render(true)
  assert.match(html, /<button type="button"[^>]*disabled=""[^>]*>Cancel<\/button>/)
  assert.match(html, /<button type="submit"[^>]*disabled=""[^>]*>Importing…<\/button>/)
  assert.match(html, /role="status">Validating and importing records/)
})
