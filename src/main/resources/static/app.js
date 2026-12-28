import { developer } from './developer.js';
import { decisions } from './decisions.js';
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

// Where orders are now. The steps of an order follow the order of the programs.
function map() {
  return `<ol class="map" aria-label="The programs an order passes">${data.stops.map((p, i) => {
    const here = data.cases.filter(c => at(c) === i), n = here.reduce((a, c) => a + c.orders.length, 0);
    return `<li class="${n || !p.up ? 'here' : ''}"><b>${safe(p.program[0].toUpperCase() + p.program.slice(1))}</b><span><i class="dot ${p.up ? '' : 'off'}"></i>${p.up ? 'Runs' : 'Stopped'}</span><span class="quiet">${p.waiting === null ? 'Messages unknown' : p.waiting ? p.waiting + (p.waiting === 1 ? ' message waits' : ' messages wait') : 'No message waits'}</span>${n ? `<strong>${n} stuck</strong>` : ''}</li>`; }).join('')}</ol>`;
}
function home() {
  const n = data.cases.reduce((a, c) => a + c.orders.length, 0), sum = data.cases.reduce((a, c) => a + c.amount, 0);
  return `<h1>${n ? n + (n === 1 ? ' order is stuck' : ' orders are stuck') : 'Nothing is stuck'}</h1>
  <p class="lead">${n ? `Worth ${money(sum)}. Open one to see why, and what can be done.` : `${data.counts.good} of ${data.counts.all} orders ended well. To see Unstuck work, <a href="http://localhost:8210" target="_blank" rel="noopener">break the shop</a>.`}</p>
  ${map()}
  ${data.cases.map(c => `<a class="card item" href="#/case/${encodeURIComponent(c.key)}"><span><b>${orders(c)}</b><br><span class="${c.looking ? 'busy' : ''}">${safe(reason(c))}</span></span><span class="quiet small">${money(c.amount)}<br>${ago(c.since)}</span></a>`).join('')}
  ${data.automatic.length ? `<p class="quiet small">Runs by itself: ${data.automatic.map(safe).join(', ')}. <a href="#/decisions">Change</a></p>` : ''}`;
}
// Every fix there is, and what speaks against it.
function weighed(c) {
  if (!c.weighed) return '';
  const chosen = w => w.fix === c.answer?.fix && (!w.service || !c.answer.service || w.service === c.answer.service), rank = w => chosen(w) ? 0 : w.safe ? 1 : 2;
  const list = [...c.weighed].sort((a, b) => rank(a) - rank(b));
  return `<details data-id="weighed"><summary>What else was possible, and why not</summary><div class="card">${list.map(w => `<div class="step"><h3>${safe(w.title)}${w.money ? ' <span class="quiet small">moves money</span>' : ''}</h3>${chosen(w) ? '<p class="good">Suggested</p>' : w.safe ? '<p>Allowed, but not what was suggested</p>' : `<p class="quiet">Blocked. Not true now:</p><ul class="checks">${w.against.map(x => `<li class="no">${safe(x)}</li>`).join('')}</ul>`}</div>`).join('')}</div></details>`;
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
    ${c.no ? `<div class="card"><h2 style="margin-top:0">${safe(c.no.by)} said no</h2><p>${safe(c.no.reason)}</p></div>` : `<details data-id="no"><summary>This is wrong</summary><div class="card"><label for="why" style="margin-top:0">What is wrong with it? This is kept, and this fix has to earn trust again.</label><input id="why" autocomplete="off" maxlength="300" style="max-width:none">${allowed.length ? '' : `<label for="by">Your name, for the record</label><input id="by" autocomplete="off" maxlength="60" value="${safe(approver)}">`}<div class="row"><button class="go soft" data-no>Reject</button></div></div></details>`}
    ${a.by === 'rule' ? '' : `<button class="go soft" data-look ${data.busy ? 'disabled' : ''}>Look again</button>`}`;
  return `<h1>${orders(c)}</h1><p class="lead">${money(c.amount)}, stuck for ${ago(c.since)}</p>
  <ol class="path" aria-label="How far it came">${c.steps.map((s, i) => `<li class="${i === at(c) ? 'here' : ''}">${safe(s[0].toUpperCase() + s.slice(1))}${i === at(c) ? ' · got this far' : ''}</li>`).join('')}</ol>
  ${c.orders.length > 1 ? `<details data-id="orders"><summary>Which orders</summary><p>${c.orders.map(safe).join(', ')}</p></details>` : ''}${ended}${what}${c.looking ? '' : weighed(c)}`;
}

async function draw() {
  const h = location.hash || '#/', key = h.startsWith('#/case/') ? decodeURIComponent(h.slice(7)) : null;
  document.querySelectorAll('nav a[href^="#"]').forEach(a => a.getAttribute('href') === (key ? '#/' : h) ? a.setAttribute('aria-current', 'page') : a.removeAttribute('aria-current'));
  let html;
  if (h === '#/developer') { if (shown === 'dev') return; html = await developer(); shown = 'dev'; }
  else {
    try { if (h === '#/decisions') html = await decisions(approver); else data = await api('home' + (key ? '?case=' + encodeURIComponent(key) : '')); } catch (e) { html = `<h1>Not connected</h1><p class="lead">${safe(e.message)} Run ./start.sh and wait a moment.</p>`; }
    if ((location.hash || '#/') !== h) return;
    html ??= key ? one(key) : home();
    if (html === shown || shown && (['by', 'why'].includes(document.activeElement?.id) || $('why')?.value)) return; // do not disturb someone who is typing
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
    if ('no' in b.dataset || 'trust' in b.dataset) {
      approver = $('by').value.trim(); if (!approver) { $('by').focus(); return say('Please write your name first.'); }
      if ('trust' in b.dataset) await api('trust', { fix: b.dataset.trust, on: !!b.dataset.on, by: approver });
      else { const reason = $('why').value.trim(); if (!reason) { $('why').focus(); return say('Please say what is wrong.'); } await api('reject', { key, by: approver, reason }); $('why').value = ''; }
    }
    if (b.dataset.fix) {
      approver = $('by').value.trim(); if (!approver) { $('by').focus(); return say('Please write your name first.'); }
      const c = data.cases.find(x => x.key === key); b.disabled = true; b.classList.add('busy'); b.textContent = 'Working';
      result[key] = await api('fix', { key, fix: b.dataset.fix, orders: c.plans.filter(p => p.safe).map(p => p.order), by: approver });
    }
  } catch (x) { say(x.message); }
  shown = ''; b.blur(); draw();
});
$('main').addEventListener('input', e => { if (e.target.id === 'by') approver = e.target.value; });
addEventListener('hashchange', () => { shown = ''; open.clear(); scrollTo(0, 0); draw().then(() => $('main').focus({ preventScroll: true })); });
draw(); setInterval(() => { if (!document.hidden) draw(); }, 2000);
