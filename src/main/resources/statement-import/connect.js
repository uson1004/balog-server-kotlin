'use strict'
const $ = (id) => document.getElementById(id)
let connected = false

function say(text, kind = '') {
  $('message').hidden = !text
  $('message').textContent = text
  $('message').className = 'message ' + kind
}

async function call(path, method = 'GET') {
  let response
  try {
    response = await fetch('/connect' + path, { method, headers: { 'X-Naedon-Import': '1' } })
  } catch {
    throw new Error('서버에 연결하지 못했어요. Tailscale이 켜져 있는지 확인해 주세요.')
  }
  if (!response.ok) throw new Error('처리하지 못했어요. 잠시 뒤 다시 해 주세요.')
  return response.status === 204 ? null : response.json()
}

async function refresh() {
  const status = await call('/status')
  connected = status.connected
  $('state').textContent = connected ? '연결 토큰이 있어요' : '아직 연결하지 않았어요'
  $('issue').textContent = connected ? '토큰 새로 만들기' : '연결 토큰 만들기'
  $('issue').className = connected ? 'plain' : ''
  $('issue').disabled = false
  $('disconnect').hidden = !connected
  $('rule-writes').checked = status.ruleWrites
  $('rule-writes').disabled = false
  $('url').value = status.url
}

async function run(work) {
  say('')
  try { await work() } catch (error) { say(error.message, 'bad') }
}

$('issue').addEventListener('click', () => run(async () => {
  if (connected && !confirm('새로 만들면 지금 쓰는 토큰은 바로 못 쓰게 돼요. Claude에도 새 토큰을 다시 넣어야 해요. 새로 만들까요?')) return
  const { token } = await call('/token?ruleWrites=' + $('rule-writes').checked, 'POST')
  await refresh()
  $('header-value').value = 'Bearer ' + token
  $('token-box').hidden = false
  $('token-box').scrollIntoView()
}))

$('disconnect').addEventListener('click', () => run(async () => {
  if (!confirm('연결을 끊을까요? Claude가 바로 거래를 못 보게 돼요.')) return
  await call('', 'DELETE')
  $('header-value').value = ''
  $('token-box').hidden = true
  await refresh()
  say('연결을 끊었어요.', 'ok')
}))

$('rule-writes').addEventListener('change', () => run(async () => {
  if (!connected) return
  const allowed = $('rule-writes').checked
  try {
    await call('/rule-writes?allowed=' + allowed, 'PUT')
    say(allowed ? '이제 AI가 내 규칙을 바꿀 수 있어요.' : '이제 AI는 보기만 할 수 있어요.', 'ok')
  } catch (error) {
    $('rule-writes').checked = !allowed
    throw error
  }
}))

// 이 화면은 http라 navigator.clipboard가 없다. 글자를 골라 예전 방식으로 복사한다.
document.querySelectorAll('[data-copy]').forEach((button) => button.addEventListener('click', () => {
  const input = $(button.dataset.copy)
  input.focus()
  input.setSelectionRange(0, input.value.length)
  button.textContent = document.execCommand('copy') ? '복사됨' : '길게 눌러 복사'
  setTimeout(() => { button.textContent = '복사' }, 2000)
}))

run(refresh)
