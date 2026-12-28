import { developer } from './developer.js';
const $ = id => document.getElementById(id);
export const safe = s => String(s ?? '').replace(/[&<>"']/g, c => '&#' + c.charCodeAt(0) + ';');
export const money = n => '₹' + Number(n).toLocaleString('en-IN');
const ago = t => { const s = Math.max(0, (Date.now() - new Date(t)) / 1000); return s < 90 ? Math.round(s) + ' seconds' : s < 5400 ? Math.round(s / 60) + ' minutes' : Math.round(s / 3600) + ' hours'; };
export async function api(path, body) {
  const r = await fetch('/api/' + path, body ? { method: 'POST', headers: { 'Content-Type': 'application/json', 'X-Unstuck': '1' }, body: JSON.stringify(body) } : {});
  const j = await r.json().catch(() => ({}));
  if (!r.ok) throw new Error(j.error || 'Something went wrong.');
  return j;
}
let timer; const say = s => { $('say').textContent = s; clearTimeout(timer); timer = setTimeout(() => $('say').textContent = '', 5000); };
let data, result = {}, shown = '', open = new Set(), approver = '';

const orders = c => c.orders.length === 1 ? 'Order ' + c.orders[0] : c.orders.length + ' orders';
// The last step that has begun. Why it went no further is for the answer to say.
const at = c => c.steps.findLastIndex(s => !s.startsWith('no '));
const reason = c => c.looking ? 'The AI is looking…' : c.answer ? c.answer.cause : 'Cause not known yet';

function home() {
  const n = data.cases.reduce((a, c) => a + c.orders.length, 0);
  const past = data.history.slice(0, 5).map(h => `<tr><td>${safe(h.order_id)}</td><td>${safe(h.fix.replaceAll('_', ' '))}</td><td>${{ fixed: '<span class="good">Fixed</span>', moved: 'Moved on', same: 'No change yet', refused: 'Not allowed', failed: '<span class="bad">Failed</span>' }[h.ended]}</td><td>${safe(h.approved_by)}</td></tr>`).join('');
  return `<h1>${n ? n + (n === 1 ? ' order is stuck' : ' orders are stuck') : 'Nothing is stuck'}</h1>
  <p class="lead">${n ? 'Open one to see why, and what can be done.' : `${data.counts.good} of ${data.counts.all} orders ended well. To see Unstuck work, <a href="http://localhost:8210" target="_blank" rel="noopener">break the shop</a>.`}</p>
  ${data.cases.map(c => `<a class="card item" href="#/case/${encodeURIComponent(c.key)}"><span><b>${orders(c)}</b><br><span class="${c.looking ? 'busy' : ''}">${safe(reason(c))}</span></span><span class="quiet small">${money(c.amount)}<br>${ago(c.since)}</span></a>`).join('')}
  ${past ? `<h2>Fixed lately</h2><div class="card wide"><table><thead><tr><th>Order</th><th>Fix</th><th>Result</th><th>Approved by</th></tr></thead><tbody>${past}</tbody></table></div>` : ''}`;
}
const tools = { programs: 'Checked which programs run', sql: 'Asked the database', logs: 'Read a log', messages: 'Read the messages', settings: 'Checked the settings', timeline: 'Put together what every program said', blocked: 'Checked for locks', bank: 'Asked the bank', guides: 'Searched the guides' };
const steps = (l, proof = []) => l.map(s => `<div class="step"><h3>${s.n}. ${tools[s.tool] || safe(s.tool)}${proof.includes(s.n) ? ' <span class="good small">proof</span>' : ''}</h3>${s.asked ? `<div class="quiet small">${safe(s.asked)}</div>` : ''}<pre tabindex="0">${safe(s.saw)}</pre></div>`).join('');

function one(key) {
  const c = data.cases.find(x => x.key === key), done = result[key];
  const ended = done ? `<div class="card" role="status"><h2 style="margin-top:0">${done.every(d => d.ended === 'fixed') ? '<span class="good">Fixed</span>' : done.some(d => d.ended === 'moved') ? 'It moved on, but is not finished' : done.some(d => d.ended === 'fixed') ? 'Some are fixed' : done.every(d => d.ended === 'same') ? 'Done, but the order has not moved yet' : 'Not fixed'}</h2>${done.map(d => `<p><b>${safe(d.order)}</b></p><ul class="checks">${d.log.map(l => `<li class="${/^(Not true|Warning|The fix did not)/.test(l) ? 'no' : ''}">${safe(l)}</li>`).join('')}</ul>`).join('')}</div>` : '';
  if (!c) return `<h1>No longer stuck</h1>${ended}<p><a class="go" href="#/">Back</a></p>`;
  const a = c.answer, p = c.plans, allowed = p.filter(x => x.safe), cash = p.some(x => x.money);
  let what;
  if (c.looking) what = `<div class="card"><h2 style="margin-top:0" class="busy">The AI is looking</h2><p class="quiet">It chooses what to check next. On a small computer this takes about five minutes.</p>${steps(c.looking)}</div>`;
  else if (!a) what = `<div class="card"><h2 style="margin-top:0">Nobody knows why yet</h2><p>No rule fits. The AI can look into the programs, the database, the messages and the bank. It can only read.</p>${c.trouble ? `<p class="bad">${safe(c.trouble)}</p>` : ''}<div class="row"><button class="go" data-look ${data.busy ? 'disabled' : ''}>Find out why</button>${data.busy ? '<span class="quiet">The AI is busy with another problem.</span>' : ''}</div></div>`;
  else what = `<div class="card"><h2 style="margin-top:0">Why it is stuck</h2><p>${safe(a.cause)}</p><p class="quiet small">${a.by === 'rule' ? 'Found by a rule' : a.by === 'ai' ? `Found by the AI in ${Math.round(a.seconds)} seconds. It is ${{ high: 'very', medium: 'fairly', low: 'not very' }[a.sure] || 'not very'} sure.` : 'The AI gave up'}</p>
    ${a.steps.length ? `<details data-id="steps"><summary>What the AI looked at (${a.steps.length} steps)</summary>${steps(a.steps, a.proof)}</details>` : ''}</div>
    ${a.fix ? `<div class="card"><h2 style="margin-top:0">${safe(p[0]?.title)}</h2>${cash ? `<p><b>This moves money: ${money(c.amount)}.</b></p>` : ''}
      ${p.length === 1 || p.every(x => x.safe) ? `<ul class="checks">${p[0].checks.map(k => `<li class="${k.ok ? '' : 'no'}">${safe(k.says)}</li>`).join('')}</ul>${p.length > 1 ? `<p class="quiet">True for all ${p.length} orders. Each one is checked again before it is changed.</p>` : ''}` : `<p>${allowed.length} of ${p.length} orders pass every safety check. The others will be left alone.</p>`}
      ${allowed.length ? `<label for="by">Your name, for the record</label><div class="row" style="margin-top:0"><input id="by" autocomplete="off" maxlength="60" value="${safe(approver)}"><button class="go" data-fix="${safe(a.fix)}">${cash ? 'Approve ' + money(c.amount) : 'Approve'}</button></div>` : '<p class="bad">Not allowed now, because a check is not true.</p>'}</div>`
    : `<div class="card"><h2 style="margin-top:0">A person must act</h2><p>${safe(a.person)}</p></div>`}
    ${a.by === 'rule' ? '' : `<button class="go soft" data-look ${data.busy ? 'disabled' : ''}>Look again</button>`}`;
  return `<h1>${orders(c)}</h1><p class="lead">${money(c.amount)}, stuck for ${ago(c.since)}</p>
  <ol class="path" aria-label="How far it came">${c.steps.map((s, i) => `<li class="${i === at(c) ? 'here' : ''}">${safe(s[0].toUpperCase() + s.slice(1))}${i === at(c) ? ' · got this far' : ''}</li>`).join('')}</ol>
  ${c.orders.length > 1 ? `<details data-id="orders"><summary>Which orders</summary><p>${c.orders.map(safe).join(', ')}</p></details>` : ''}${ended}${what}`;
}

async function draw() {
  const h = location.hash || '#/', key = h.startsWith('#/case/') ? decodeURIComponent(h.slice(7)) : null;
  document.querySelectorAll('nav a[href^="#"]').forEach(a => a.getAttribute('href') === (key ? '#/' : h) ? a.setAttribute('aria-current', 'page') : a.removeAttribute('aria-current'));
  let html;
  if (h === '#/developer') { if (shown === 'dev') return; html = await developer(); shown = 'dev'; }
  else {
    try { data = await api('home'); } catch (e) { html = `<h1>Not connected</h1><p class="lead">${safe(e.message)} Run ./start.sh and wait a moment.</p>`; }
    if ((location.hash || '#/') !== h) return;
    html ??= key ? one(key) : home();
    if (html === shown || document.activeElement?.id === 'by' && $('by').value !== approver) return; // do not disturb someone who is typing
    shown = html;
  }
  const by = $('by')?.value; if (by !== undefined) approver = by;
  const id = document.activeElement?.id, y = scrollY;
  $('main').innerHTML = html;
  if (id && $(id)) $(id).focus({ preventScroll: true });
  document.querySelectorAll('details[data-id]').forEach(d => { d.open = open.has(d.dataset.id); d.ontoggle = () => d.open ? open.add(d.dataset.id) : open.delete(d.dataset.id); });
  scrollTo(0, y);
  document.title = document.querySelector('h1').textContent + ' · Unstuck';
}
$('main').addEventListener('click', async e => {
  const b = e.target.closest('button'), key = decodeURIComponent(location.hash.slice(7)); if (!b) return;
  try {
    if ('look' in b.dataset) { b.disabled = true; await api('look', { key }); delete result[key]; }
    if (b.dataset.fix) {
      approver = $('by').value.trim(); if (!approver) { $('by').focus(); return say('Please write your name first.'); }
      const c = data.cases.find(x => x.key === key); b.disabled = true; b.classList.add('busy'); b.textContent = 'Working';
      result[key] = await api('fix', { key, fix: b.dataset.fix, orders: c.plans.filter(p => p.safe).map(p => p.order), by: approver });
    }
  } catch (x) { say(x.message); }
  shown = ''; draw();
});
$('main').addEventListener('input', e => { if (e.target.id === 'by') approver = e.target.value; });
addEventListener('hashchange', () => { shown = ''; open.clear(); scrollTo(0, 0); draw().then(() => $('main').focus({ preventScroll: true })); });
draw(); setInterval(() => { if (!document.hidden) draw(); }, 2000);
