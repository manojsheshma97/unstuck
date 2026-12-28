import { developer } from './developer.js';
import { decisions } from './decisions.js';
import { order } from './order.js';
import { flow } from './flow.js';
const $ = id => document.getElementById(id);
export const safe = s => String(s ?? '').replace(/[&<>"']/g, c => '&#' + c.charCodeAt(0) + ';');
export const big = s => s[0].toUpperCase() + s.slice(1);
export const money = n => '₹' + Number(n).toLocaleString('en-IN');
export const ago = t => { const s = Math.max(0, (Date.now() - new Date(t)) / 1000); return s < 90 ? Math.round(s) + ' seconds' : s < 5400 ? Math.round(s / 60) + ' minutes' : Math.round(s / 3600) + ' hours'; };
export async function api(path, body) {
  const r = await fetch('/api/' + path, body ? { method: 'POST', headers: { 'Content-Type': 'application/json', 'X-Unstuck': '1' }, body: JSON.stringify(body) } : {});
  const j = await r.json().catch(() => ({}));
  if (!r.ok) throw new Error(j.error || 'Something went wrong.');
  return j;
}
let timer; const say = s => { $('say').textContent = s; clearTimeout(timer); timer = setTimeout(() => $('say').textContent = '', 5000); };
let data, result = {}, shown = '', open = new Set(), approver = '', find = '';

const orders = c => c.count === 1 ? big(data.thing) + ' ' + c.orders[0] : c.count.toLocaleString('en-IN') + ' ' + data.thing + 's';
// The last step that has begun. Why it went no further is for the answer to say.
export const at = c => c.steps.findLastIndex(s => !s.startsWith('no '));
const reason = c => c.running ? `Repairing, ${c.running.done} of ${c.running.of} done` : c.looking ? 'The AI is looking…' : c.answer ? c.answer.cause : 'Cause not known yet';

// The left panel: everything that is stuck, and the search. On a phone it is the whole first page.
function list(chosen, number) {
  const n = data.cases.reduce((a, c) => a + c.count, 0), sum = data.cases.reduce((a, c) => a + c.amount, 0), h = chosen || number ? 'h2' : 'h1';
  return `<section class="list" aria-label="What is stuck"><${h} class="title">${n ? `${n.toLocaleString('en-IN')} stuck` : 'Nothing is stuck'}</${h}><p class="quiet">${n ? `${money(sum)} in all` : `${data.counts.good.toLocaleString('en-IN')} of ${data.counts.all.toLocaleString('en-IN')} ended well`}</p>
  <form id="search" class="row" role="search"><input id="find" aria-label="Find a ${data.thing} by its number" placeholder="Find by number" autocomplete="off" maxlength="40"><button class="go soft">Find</button></form>
  ${data.cases.length ? `<nav class="card rows" aria-label="Stuck ${data.thing}s">${data.cases.map(c => `<a href="#/case/${encodeURIComponent(c.key)}" ${c.key === chosen ? 'aria-current="true"' : ''}><span class="split"><b>${orders(c)}</b><span class="small">${money(c.amount)}</span></span><span class="why ${c.looking || c.running ? 'busy' : ''}">${safe(reason(c))}</span><span class="quiet small">${ago(c.since)}</span></a>`).join('')}</nav>` : ''}
  ${data.automatic.length ? `<p class="quiet small">Runs by itself: ${data.automatic.map(safe).join(', ')}. <a href="#/decisions">Change</a></p>` : ''}</section>`;
}
const panes = (right, chosen, number) => `<div class="panes ${chosen || number ? 'chosen' : ''}">${list(chosen, number)}<section class="detail">${chosen || number ? '<a class="tap back" href="#/">‹ All that is stuck</a>' : ''}${right}</section></div>`;
const home = () => `<h2 class="title">${safe(data.shop)}</h2><p class="lead">${data.cases.length ? `Choose a ${data.thing} on the list to see where it went wrong.` : 'Everything runs as it should.'}</p><div class="card">${flow(data)}</div>
  <p class="quiet">To see Unstuck work, <a href="${data.page}" target="_blank" rel="noopener">break something</a>.</p>`;
// Every fix there is, and what speaks against it.
function weighed(c) {
  if (!c.weighed) return '';
  const chosen = w => w.fix === c.answer?.fix && (!w.service || !c.answer.service || w.service === c.answer.service), rank = w => chosen(w) ? 0 : w.safe ? 1 : 2;
  const list = [...c.weighed].sort((a, b) => rank(a) - rank(b));
  return `<details data-id="weighed"><summary>What else was possible, and why not</summary><div class="card">${list.map(w => `<div class="step"><h3>${safe(w.title)}${w.money ? ' <span class="quiet small">moves money</span>' : ''}</h3>${chosen(w) ? '<p class="good">Suggested</p>' : w.safe ? '<p>Allowed, but not what was suggested</p>' : `<p class="quiet">Blocked. Not true now:</p><ul class="checks">${w.against.map(x => `<li class="no">${safe(big(x))}</li>`).join('')}</ul>`}</div>`).join('')}</div></details>`;
}
const tools = { programs: 'Checked which programs run', sql: 'Asked the database', logs: 'Read a log', messages: 'Read the messages', settings: 'Checked the settings', timeline: 'Put together what every program said', blocked: 'Checked for locks', bank: 'Asked the bank', gateway: 'Asked the gateway', guides: 'Searched the guides' };
const steps = (l, proof = []) => l.map(s => `<div class="step"><h3>${s.n}. ${tools[s.tool] || safe(s.tool)}${proof.includes(s.n) ? ' <span class="good small">proof</span>' : ''}</h3>${s.asked ? `<div class="quiet small">${safe(s.asked)}</div>` : ''}<pre tabindex="0">${safe(s.saw)}</pre></div>`).join('');

function one(key) {
  const c = data.cases.find(x => x.key === key), done = result[key];
  const each = done && done.map(d => `<p><b>${safe(d.order)}</b></p><ul class="checks">${d.log.map(l => `<li class="${/^(Not |Warning|The fix did not)/.test(l) ? 'no' : ''}">${safe(l)}</li>`).join('')}</ul>`).join('');
  const how = done && Object.entries({ fixed: 'fixed', moved: 'moved on', refused: 'left alone, a check said no', same: 'not moved yet', failed: 'failed', stopped: 'not tried, because another one did not work' }).map(([k, w]) => [done.filter(d => d.ended === k).length, w]).filter(x => x[0]).map(x => x.join(' ')).join(', ');
  const ended = done ? `<div class="card" role="status"><h2 style="margin-top:0">${done.every(d => d.ended === 'fixed') ? '<span class="good">Fixed</span>' : done.some(d => d.ended === 'moved') ? 'It moved on, but is not finished' : done.some(d => d.ended === 'fixed') ? 'Some are fixed' : done.every(d => d.ended === 'same') ? 'Done, but nothing has moved yet' : 'Not fixed'}</h2>${done.length > 1 ? `<p>${done.length} ${data.thing}s: ${how}.</p><details data-id="each"><summary>What happened to each</summary>${each}</details>` : each}</div>` : '';
  if (!c) return `<h1>No longer stuck</h1>${ended}<p><a class="go" href="#/">Back</a></p>`;
  const a = c.answer, p = c.plans, allowed = p.filter(x => x.safe), cash = p.some(x => x.money), many = c.whole ? 1 : c.orders.length;
  let what;
  if (c.running) what = `<div class="card" role="status"><h2 style="margin-top:0" class="busy">Repairing</h2><progress max="${c.running.of}" value="${c.running.done}" aria-label="Repaired"></progress><p class="quiet">${c.running.done} of ${c.running.of} done. The first one that goes wrong stops the rest.</p></div>`;
  else if (c.looking) what = `<div class="card"><h2 style="margin-top:0" class="busy">The AI is looking</h2><p class="quiet">It chooses what to check next. On a small computer this takes about five minutes.</p>${steps(c.looking)}</div>`;
  else if (!a) what = `<div class="card"><h2 style="margin-top:0">Nobody knows why yet</h2><p>No rule fits. The AI can look into the programs, the database, the messages and the ${data.outside}. It can only read.</p>${c.trouble ? `<p class="bad">${safe(c.trouble)}</p>` : ''}<div class="row"><button class="go" data-look ${data.busy ? 'disabled' : ''}>Find out why</button>${data.busy ? '<span class="quiet">The AI is busy with another problem.</span>' : ''}</div></div>`;
  else what = `<div class="card"><h2 style="margin-top:0">${a.by === 'memory' ? 'Seen before' : 'Why it is stuck'}</h2>${a.by === 'memory' ? `<p>${big(data.thing)} <a href="#/order/${safe(a.person)}">${safe(a.person)}</a> stopped at the same point, and this fix worked. The cause then:</p>` : ''}<p>${safe(a.cause)}</p><p class="quiet small">${a.by === 'rule' ? 'Found by a rule' : a.by === 'memory' ? 'Remembered from an earlier decision. The cause may be another one this time, so the AI can look again.' : a.by === 'ai' ? `Found by the AI in ${Math.round(a.seconds)} seconds. It is ${{ high: 'very', medium: 'fairly', low: 'not very' }[a.sure] || 'not very'} sure.` : 'The AI gave up'}</p>
    ${a.steps.length ? `<details data-id="steps"><summary>What the AI looked at (${a.steps.length} steps)</summary>${steps(a.steps, a.proof)}</details>` : ''}</div>
    ${a.fix ? `<div class="card"><h2 style="margin-top:0">${safe(p[0]?.title)}</h2>${cash ? `<p><b>This moves money: ${money(c.now)}.</b></p>` : ''}
      ${p.length === 1 || p.every(x => x.safe) ? `<ul class="checks">${p[0].checks.map(k => `<li class="${k.ok ? '' : 'no'}">${safe(big(k.says))}</li>`).join('')}</ul>${many > 1 ? `<p class="quiet">${many > p.length ? `True for the first ${p.length}. All ${many} are` : `True for all ${many}. Each one is`} checked right before the change. One goes first, and the rest follow only if it worked.${c.count > many ? ` These are the first ${many} of ${c.count.toLocaleString('en-IN')}.` : ''}</p>` : ''}` : `<p>${allowed.length} of ${p.length > 19 ? 'the first ' : ''}${p.length} ${data.thing}s pass every safety check. One that does not pass is left alone.</p>`}
      ${allowed.length ? `<label for="by">Your name, for the record</label><div class="row" style="margin-top:0"><input id="by" autocomplete="off" maxlength="60" value="${safe(approver)}"><button class="go" data-fix="${safe(a.fix)}">${cash ? 'Approve ' + money(c.now) : many > 1 ? 'Approve for ' + many : 'Approve'}</button></div>` : '<p class="bad">Not allowed now, because a check is not true.</p>'}</div>`
    : `<div class="card"><h2 style="margin-top:0">A person must act</h2><p>${safe(a.person)}</p></div>`}
    ${c.no ? `<div class="card"><h2 style="margin-top:0">${safe(c.no.by)} said no</h2><p>${safe(c.no.reason)}</p></div>` : `<details data-id="no"><summary>This is wrong</summary><div class="card"><label for="why" style="margin-top:0">What is wrong with it? This is kept, and this fix has to earn trust again.</label><input id="why" autocomplete="off" maxlength="300" style="max-width:none">${allowed.length ? '' : `<label for="by">Your name, for the record</label><input id="by" autocomplete="off" maxlength="60" value="${safe(approver)}">`}<div class="row"><button class="go soft" data-no>Reject</button></div></div></details>`}
    ${a.by === 'rule' ? '' : `<button class="go soft" data-look ${data.busy ? 'disabled' : ''}>${a.by === 'memory' ? 'Ask the AI instead' : 'Look again'}</button>`}`;
  return `<h1>${orders(c)}</h1><p class="lead">${money(c.amount)}, stuck for ${ago(c.since)}</p>
  <div class="card">${flow(data, c)}</div>
  ${c.count > 1 ? `<details data-id="orders"><summary>Which ${data.thing}s</summary><p class="links">${c.orders.map(o => `<a href="#/order/${safe(o)}">${safe(o)}</a>`).join(' ')}</p></details>` : `<p><a class="tap" href="#/order/${safe(c.orders[0])}">Everything that happened to it</a></p>`}${ended}${what}${c.looking || c.running ? '' : weighed(c)}`;
}

api('about').then(a => { $('break').href = a.page; });
async function draw() {
  const h = location.hash || '#/', key = h.startsWith('#/case/') ? decodeURIComponent(h.slice(7)) : null, number = h.startsWith('#/order/') ? decodeURIComponent(h.slice(8)) : null;
  document.querySelectorAll('header nav a[href^="#"]').forEach(a => a.getAttribute('href') === (key || number ? '#/' : h) ? a.setAttribute('aria-current', 'page') : a.removeAttribute('aria-current'));
  let html;
  if (h === '#/developer') { if (shown === 'dev') return; html = await developer(); shown = 'dev'; }
  else if (number) { if (shown === h) return; try { data = await api('home'); html = panes(await order(number, data), null, number); } catch (e) { html = `<h1>Not found</h1><p class="lead">${safe(e.message)}</p><p><a class="go" href="#/">Back</a></p>`; } if (location.hash !== h) return; shown = h; }
  else {
    let lost = '';
    try { if (h === '#/decisions') html = await decisions(approver); else data = await api('home' + (key ? '?case=' + encodeURIComponent(key) : '')); } catch (e) { if (data && h !== '#/decisions') lost = `<div class="card" role="alert"><b class="bad">Not connected</b><p>${safe(e.message)} This is what was last seen. It is tried again all the time.</p></div>`; else html = `<h1>Not connected</h1><p class="lead">${safe(e.message)} Run ./start.sh and wait a moment.</p>`; }
    if ((location.hash || '#/') !== h) return;
    html ??= lost + panes(key ? one(key) : home(), key);
    if (html === shown || shown && (['by', 'why'].includes(document.activeElement?.id) || $('why')?.value)) return; // do not disturb someone who is typing
    shown = html;
  }
  const by = $('by')?.value; if (by !== undefined) approver = by;
  if ($('find')) find = $('find').value;
  const id = document.activeElement?.id, y = scrollY, side = document.querySelector('.list')?.scrollTop;
  $('main').innerHTML = html;
  if ($('find')) $('find').value = find;
  if (id && $(id)) $(id).focus({ preventScroll: true });
  document.querySelectorAll('details[data-id]').forEach(d => { d.open = open.has(d.dataset.id); d.ontoggle = () => d.open ? open.add(d.dataset.id) : open.delete(d.dataset.id); });
  scrollTo(0, y); if (side) document.querySelector('.list')?.scrollTo(0, side);
  document.title = (document.querySelector('.detail h1') || document.querySelector('h1')).textContent + ' · Unstuck';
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
      const c = data.cases.find(x => x.key === key); b.disabled = true; b.classList.add('busy'); b.textContent = 'Working'; document.activeElement?.blur();
      result[key] = await api('fix', { key, fix: b.dataset.fix, orders: c.whole ? c.orders.slice(0, 1) : c.orders, by: approver });
    }
  } catch (x) { say(x.message); }
  shown = ''; b.blur(); draw();
});
$('main').addEventListener('submit', e => { e.preventDefault(); const n = $('find').value.trim(); if (n) { find = ''; $('find').value = ''; location.hash = '#/order/' + encodeURIComponent(n); } });
$('main').addEventListener('input', e => { if (e.target.id === 'by') approver = e.target.value; });
addEventListener('hashchange', () => { shown = ''; open.clear(); scrollTo(0, 0); draw().then(() => $('main').focus({ preventScroll: true })); });
draw(); setInterval(() => { if (!document.hidden) draw(); }, 2000);
