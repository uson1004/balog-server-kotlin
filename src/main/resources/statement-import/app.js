'use strict'
const $ = (id) => document.getElementById(id)
const won = (amount) => amount.toLocaleString('ko-KR') + '원'
const FIELDS = [
  ['date', '날짜', true], ['title', '가맹점·내용', true], ['amount', '금액'], ['withdrawal', '출금액'], ['deposit', '입금액'],
  ['direction', '입금/출금 구분'], ['status', '취소 표시'], ['time', '시간'],
]
let file = null
let password = ''
let preview = null
let chosen = null
let selected = new Set()
let ticket = 0

function element(tag, options = {}, ...children) {
  const node = document.createElement(tag)
  for (const [key, value] of Object.entries(options)) {
    if (key === 'class') node.className = value
    else node[key] = value
  }
  node.append(...children.filter((child) => child !== null))
  return node
}

function say(text, kind = '') {
  $('message').hidden = !text
  $('message').textContent = text
  $('message').className = 'message ' + kind
}

async function call(path, options = {}) {
  let response
  try {
    response = await fetch('/import' + path, { ...options, headers: { 'X-Naedon-Import': '1' } })
  } catch {
    throw { message: '서버에 연결하지 못했어요. Tailscale이 켜져 있는지 확인해 주세요.' }
  }
  const body = await response.json().catch(() => ({}))
  if (!response.ok) throw { code: body.code, message: (response.status === 422 && body.message) || '처리하지 못했어요. 잠시 뒤 다시 해 주세요.' }
  return body
}

function form() {
  const data = new FormData()
  data.append('file', file)
  if (password) data.append('password', password)
  if (chosen) {
    data.append('columns', JSON.stringify(chosen))
    data.append('table', preview.table)
  }
  return data
}

function clearResult() {
  for (const id of ['columns', 'result', 'save-bar', 'password-form']) $(id).hidden = true
}

function open(next) {
  if (!next) return
  if (next.size > 10 * 1024 * 1024) {
    say('파일이 너무 커요. 10MB까지 올릴 수 있어요.', 'bad')
    return
  }
  file = next
  password = ''
  chosen = null
  preview = null
  $('password').value = ''
  $('file-name').textContent = file.name
  $('file-hint').textContent = '다른 파일로 바꾸려면 누르세요.'
  load()
}

async function load() {
  const mine = ++ticket
  clearResult()
  say('파일을 읽고 있어요…')
  try {
    const result = await call('/preview', { method: 'POST', body: form() })
    if (mine !== ticket) return
    preview = result
    say('')
    if (preview.columns) showResult()
    else showColumns('날짜, 이름, 금액 열을 찾지 못했어요. 한 번만 골라 주시면 다음부터 기억해요.')
  } catch (error) {
    if (mine !== ticket) return
    if (error.code === 'PASSWORD_REQUIRED' || error.code === 'WRONG_PASSWORD') {
      $('password-form').hidden = false
      $('password').focus()
    }
    say(error.message, error.code === 'PASSWORD_REQUIRED' ? '' : 'bad')
    if (error.code === 'INVALID_COLUMNS' && preview) $('columns').hidden = false
  }
}

/* 열 고르기 */
function showColumns(help) {
  $('columns-help').textContent = help
  const columns = preview.columns || { headerRow: preview.guessedHeaderRow }
  const header = element('select', { id: 'field-headerRow', onchange: () => { drawFields({ headerRow: Number(header.value) }); drawSample() } })
  preview.sample.forEach((row, index) => {
    const text = row.filter(Boolean).join(' · ')
    if (text) header.append(element('option', { value: index, textContent: `${index + 1}번째 줄: ${text.slice(0, 40)}` }))
  })
  header.value = columns.headerRow
  $('column-fields').replaceChildren(element('label', {}, '제목이 있는 줄', header))
  drawFields(columns)
  drawSample()
  $('columns').hidden = false
}

function drawFields(columns) {
  document.querySelectorAll('.column-field').forEach((node) => node.remove())
  const titles = preview.sample[columns.headerRow] || []
  const width = Math.max(...preview.sample.map((row) => row.length))
  for (const [key, label, required] of FIELDS) {
    const select = element('select', { id: 'field-' + key }, element('option', { value: '', textContent: required ? '고르세요' : '없음' }))
    for (let index = 0; index < width; index++) select.append(element('option', { value: index, textContent: titles[index] || `${index + 1}번째 열` }))
    select.value = columns[key] ?? ''
    $('column-fields').append(element('label', { class: 'column-field' }, label, select))
  }
}

function drawSample() {
  const head = Number($('field-headerRow').value)
  $('sample').replaceChildren(...preview.sample.slice(head, head + 6).map((row, index) =>
    element('tr', { class: index === 0 ? 'head' : '' }, ...row.map((text) => element('td', { textContent: text })))))
}

function applyColumns() {
  // 자동으로 찾은 나머지 열(승인번호 등)은 제목 줄이 같을 때만 이어 쓴다.
  const headerRow = Number($('field-headerRow').value)
  const next = preview.columns && preview.columns.headerRow === headerRow ? { ...preview.columns } : {}
  next.headerRow = headerRow
  for (const [key] of FIELDS) next[key] = $('field-' + key).value === '' ? null : Number($('field-' + key).value)
  if (next.date === null || next.title === null || (next.amount === null && next.withdrawal === null && next.deposit === null)) {
    say('날짜, 가맹점·내용, 그리고 금액(또는 출금액·입금액)을 골라 주세요.', 'bad')
    return
  }
  if (next.withdrawal !== null || next.deposit !== null) next.amount = null
  chosen = next
  load()
}

/* 미리 보기 */
const GROUPS = [
  ['CHECK', '확인 필요', true], ['DELETE_SAVED', '취소돼서 지울 거래', true], ['NEW', '새 거래', true],
  ['CANCELED', '취소된 결제', false], ['SAVED', '이미 저장된 거래', false],
]

function showResult() {
  const count = (state) => preview.rows.filter((row) => row.state === state).length
  selected = new Set(preview.rows.filter((row) => row.selected).map((row) => row.line))
  $('summary').textContent = preview.rows.length ? `거래 ${preview.rows.length}건을 읽었어요` : '거래를 찾지 못했어요'
  const details = [
    [count('NEW'), '새 거래'], [count('CHECK'), '확인 필요'], [count('DELETE_SAVED'), '지울 거래'], [count('SAVED'), '이미 있음'], [count('CANCELED'), '취소'], [preview.skipped.length, '건너뛴 줄'],
  ].filter(([number]) => number).map(([number, label]) => `${label} ${number}건`)
  if (preview.tables.length > 1) details.push(`표 ${preview.tables.length}개 중 "${preview.tables[preview.table]}"만 읽음`)
  $('summary-detail').textContent = details.join(' · ')
  $('groups').replaceChildren(...GROUPS.map(drawGroup).filter(Boolean))
  if (preview.skipped.length) {
    $('groups').append(element('details', {}, element('summary', { textContent: `건너뛴 줄 ${preview.skipped.length}건` }),
      element('ul', { class: 'list' }, ...preview.skipped.map((skip) => element('li', {}, element('div', { class: 'item fixed' }, element('span', { textContent: skip.reason }), element('small', { textContent: `${skip.line}번째 줄` })))))))
  }
  $('result').hidden = false
  updateSave()
}

function drawGroup([state, label, open]) {
  const rows = preview.rows.filter((row) => row.state === state).sort((a, b) => b.date.localeCompare(a.date) || a.line - b.line)
  if (!rows.length) return null
  return element('details', { open }, element('summary', { textContent: `${label} ${rows.length}건` }), element('ul', { class: 'list' }, ...rows.map(drawRow)))
}

function drawRow(row) {
  const income = row.type === 'INCOME'
  const text = element('span', {}, element('span', { class: 'title', textContent: row.title }),
    element('small', { textContent: `${row.date} · ${row.categoryName}` }),
    row.reason ? element('small', { class: 'reason', textContent: row.reason }) : null)
  const amount = element('span', { class: 'amount' + (income ? ' income' : ''), textContent: (income ? '+' : '') + won(row.amount) })
  if (!row.selectable) return element('li', {}, element('div', { class: 'item fixed ' + row.state.toLowerCase() }, text, amount))
  const box = element('input', { type: 'checkbox', checked: selected.has(row.line) })
  box.addEventListener('change', () => { box.checked ? selected.add(row.line) : selected.delete(row.line); updateSave() })
  return element('li', {}, element('label', { class: 'item' }, box, text, amount))
}

function updateSave() {
  const rows = preview.rows.filter((row) => selected.has(row.line))
  const deleting = rows.filter((row) => row.state === 'DELETE_SAVED').length
  const saving = rows.length - deleting
  $('save').textContent = [saving && `${saving}건 저장`, deleting && `${deleting}건 지우기`].filter(Boolean).join(', ') || '저장할 거래가 없어요'
  $('save').disabled = !rows.length
  $('save-bar').hidden = !preview.rows.some((row) => row.selectable)
}

async function save() {
  $('save').disabled = true
  const data = form()
  data.append('lines', [...selected].join(','))
  // 표가 여러 개인 파일도 미리 본 그 표로 저장한다.
  if (!chosen) data.append('table', preview.table)
  try {
    const result = await call('/save', { method: 'POST', body: data })
    clearResult()
    file = null
    $('file').value = ''
    $('file-name').textContent = '파일 고르기'
    $('file-hint').textContent = '여기로 끌어다 놓아도 돼요. 10MB까지.'
    say([`${result.saved}건을 저장했어요.`, result.deleted ? `취소된 거래 ${result.deleted}건은 지웠어요.` : ''].join(' ').trim(), 'ok')
    scrollTo(0, 0)
    await loadHistory()
  } catch (error) {
    say(error.message, 'bad')
    scrollTo(0, 0)
    $('save').disabled = false
  }
}

/* 가져온 파일 */
async function loadHistory() {
  const items = await call('/history').catch(() => [])
  $('history').hidden = !items.length
  $('history-list').replaceChildren(...items.map((item) => {
    const undo = element('button', { type: 'button', class: 'plain', textContent: '되돌리기' })
    undo.addEventListener('click', async () => {
      const lost = item.deleted ? `\n이때 지운 취소 거래 ${item.deleted}건은 돌아오지 않아요.` : ''
      if (!confirm(`"${item.fileName}"에서 온 거래를 모두 지울까요?${lost}`)) return
      undo.disabled = true
      try {
        const result = await call('/history/' + item.id, { method: 'DELETE' })
        if (file) await load()
        say(`${result.deleted}건을 지웠어요.`, 'ok')
      } catch (error) { say(error.message, 'bad') }
      scrollTo(0, 0)
      loadHistory()
    })
    return element('li', {}, element('div', { class: 'item fixed' },
      element('span', {}, element('span', { class: 'title', textContent: item.fileName }),
        element('small', { textContent: `${item.firstDate} ~ ${item.lastDate} · ${item.saved}건` })), undo))
  }))
}

$('file').addEventListener('change', (event) => open(event.target.files[0]))
$('password-form').addEventListener('submit', (event) => { event.preventDefault(); password = $('password').value; load() })
$('apply-columns').addEventListener('click', applyColumns)
$('change-columns').addEventListener('click', () => { showColumns('맞는 열로 바꿔 주세요. 저장하면 다음부터 기억해요.'); $('columns').scrollIntoView() })
$('save').addEventListener('click', save)
for (const type of ['dragover', 'dragleave', 'drop']) {
  document.addEventListener(type, (event) => {
    event.preventDefault()
    $('drop').classList.toggle('over', type === 'dragover')
    if (type === 'drop') open(event.dataTransfer.files[0])
  })
}
loadHistory()
