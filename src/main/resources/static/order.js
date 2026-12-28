import { api, safe, money, big } from './app.js';
import { flow } from './flow.js';
// One order, stuck or not: everything the programs, the messages and the bank or gateway say about it. No AI is needed for this.
const clock = t => new Date(t).toLocaleTimeString('en-GB', { hour: '2-digit', minute: '2-digit', second: '2-digit' });
const ended = { fixed: 'Fixed', moved: 'Moved on', same: 'No change', refused: 'A check said no', failed: 'Failed', unknown: 'Interrupted', started: 'Running' };

const did = { taken: 'took', collected: 'took', approved: 'holds, but has not collected,', refunded: 'gave back', failed: 'could not take' };
function charges(text, who) {
  let b; try { b = JSON.parse(text); } catch { return `The ${who} did not answer.`; }
  if (!b.charges.length) return `The ${who} never took money for it.`;
  return b.charges.map(c => `The ${who} ${did[c.state] || safe(c.state)} ${money(c.amount)}.`).join(' ');
}
export async function order(number, home) {
  const d = await api('order?id=' + encodeURIComponent(number)), o = d.order;
  const events = d.events.map(e => {
    const bad = !e.topic && /^\S+ (WARN|ERROR)/.test(e.text), text = e.topic ? 'Message “' + e.from + '”' : big(e.text.replace(/^\S+ \S+\s+/, ''));
    return `<li class="${bad ? 'no' : e.topic ? 'sent' : ''}"><time datetime="${e.at}">${clock(e.at)}</time><span><b>${e.topic ? 'Sent' : big(safe(e.from))}</b> ${safe(text)}</span></li>`; }).join('');
  return `<h1>${big(d.thing)} ${safe(o.id)}</h1><p class="lead">${money(o.amount)}. ${o.ok ? 'It ended well.' : d.key ? 'It is stuck.' : 'It is not finished.'}</p>
  <div class="card">${flow(home, home.cases.find(c => c.key === d.key) || o)}</div>
  ${d.key ? `<p><a class="go" href="#/case/${encodeURIComponent(d.key)}">See why it is stuck</a></p>` : ''}
  <div class="card"><h2 style="margin-top:0">The money</h2><p>${charges(d.charges, safe(d.outside))}</p></div>
  <div class="card"><h2 style="margin-top:0">What happened</h2>${events ? `<ol class="events">${events}</ol>` : '<p class="quiet">The logs and the last messages do not mention it any more.</p>'}${d.silent.length && !o.ok ? `<p class="quiet">No word about it from: ${d.silent.map(safe).join(', ')}.</p>` : ''}</div>
  ${d.done.length ? `<div class="card"><h2 style="margin-top:0">What was decided</h2>${d.done.map(x => `<div class="step"><h3>${safe(d.titles[x.fix] || x.fix)}</h3><p class="quiet small">${ended[x.ended] || safe(x.ended)} · ${x.how === 'automatic' ? 'By itself' : 'Approved by ' + safe(x.by)} · ${safe(x.at.slice(0, 16))}</p></div>`).join('')}</div>` : ''}`;
}
