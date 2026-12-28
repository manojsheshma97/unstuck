import { api, safe } from './app.js';
const words = { fixed: ['Fixed', 'good'], moved: ['Moved on', ''], partly: ['Partly fixed', ''], same: ['No change yet', ''], refused: ['A check said no', ''], failed: ['Failed', 'bad'], unknown: ['Interrupted', 'bad'], started: ['Running', ''] };
const span = s => s == null ? 'None yet' : s < 90 ? Math.round(s) + ' s' : s < 5400 ? Math.round(s / 60) + ' min' : Math.round(s / 3600) + ' h';
const many = o => { const l = o.split(', '); return l.length > 3 ? l.length + ' orders' : o; };

function line(d, titles) {
  const fix = d.fix === '*' ? 'Everything automatic' : titles[d.fix] || 'No fix, a person must act';
  if (d.how === 'trust') { const on = (d.ended === 'on') !== (d.fix === '*'); return `<div class="step"><h3>${safe(fix)}: ${d.fix === '*' ? on ? 'started again' : 'paused' : on ? 'may run by itself' : 'needs a person again'}</h3><p class="quiet small">${safe(d.by)} · ${safe(d.at.slice(0, 16))}</p></div>`; }
  const no = d.ended.startsWith('rejected: '), [word, tone] = no ? ['Rejected', 'bad'] : words[d.ended] || [d.ended, ''];
  const log = d.log ? JSON.parse(d.log) : [];
  return `<div class="step"><h3>${safe(fix)} <span class="${tone} small">${word}</span></h3>
    <p class="quiet small">${safe(many(d.orders))} · ${d.how === 'automatic' ? 'By itself' : (no ? 'Rejected by ' : 'Approved by ') + safe(d.by)} · ${safe(d.at.slice(0, 16))}</p>
    ${no ? `<p>${safe(d.ended.slice(10))}</p>` : ''}
    ${d.cause || log.length ? `<details data-id="log${safe(d.at + d.orders + d.ended)}"><summary>Why</summary>${d.cause ? `<p>${safe(d.cause)}</p><p class="quiet small">Found by ${d.found_by === 'rule' ? 'a rule' : d.found_by === 'memory' ? 'the AI earlier, and remembered' : 'the AI'}</p>` : ''}${log.length ? `<ul class="checks">${log.map(l => `<li class="${/^(Not |Warning|The fix did not)/.test(l) ? 'no' : ''}">${safe(l)}</li>`).join('')}</ul>` : ''}</details>` : ''}</div>`;
}

export async function decisions(name) {
  const d = await api('decisions'), s = d.sums, titles = Object.fromEntries(d.trust.map(t => [t.fix, t.title]));
  const can = d.trust.filter(t => !t.why), cannot = d.trust.filter(t => t.why), on = can.some(t => t.on);
  return `<h1>Decisions</h1><p class="lead">Who decided what, on which grounds, and how it ended.</p>
  <div class="three" style="margin-top:20px"><div class="card"><div class="big">${s.fixed}</div><p>orders fixed, ${s.automatic} of them without asking</p></div><div class="card"><div class="big">${span(s.waited)}</div><p>typical time from stuck to fixed</p></div><div class="card"><div class="big">${s.refused + s.rejected}</div><p>stopped: ${s.refused} by a check, ${s.rejected} by a person</p></div></div>
  <h2>What may run by itself</h2>
  <div class="card"><p>A fix earns this when people approved it ${d.limits.after} times in a row and it worked. One failure or one “no” takes it away.</p>
    ${on || d.paused || can.some(t => t.ready) ? `<label for="by">Your name, for the record</label><input id="by" autocomplete="off" maxlength="60" value="${safe(name)}">` : ''}
    ${can.map(t => `<div class="step split"><div><h3>${safe(t.title)}</h3><p class="quiet small">${t.on ? d.paused ? 'Paused' : 'Runs by itself' : t.ready ? 'Earned it. A person can allow it now.' : `${t.worked} of ${t.needed} approvals in a row`}</p></div>${t.on ? `<button class="go soft" data-trust="${t.fix}" data-on="">Ask a person again</button>` : t.ready ? `<button class="go" data-trust="${t.fix}" data-on="1">Allow</button>` : `<span class="dots" aria-hidden="true">${Array.from({ length: t.needed }, (_, i) => `<i class="${i < t.worked ? 'full' : ''}"></i>`).join('')}</span>`}</div>`).join('')}
    ${on || d.paused ? `<div class="row"><button class="go ${d.paused ? '' : 'soft'}" data-trust="*" data-on="${d.paused ? '' : '1'}">${d.paused ? 'Start again' : 'Pause everything automatic'}</button></div>` : ''}
    <details data-id="never"><summary>What always needs a person</summary>${cannot.map(t => `<p><b>${safe(t.title)}.</b> <span class="quiet">${safe(t.why)}.</span></p>`).join('')}<p class="quiet small">Also when more than ${d.limits.at_most ?? d.limits.atMost} orders are stuck at once, or after ${d.limits.at_most_an_hour ?? d.limits.atMostAnHour} automatic fixes in an hour. Then something bigger is wrong.</p></details></div>
  <h2>Log</h2>${d.log.length ? `<div class="card">${d.log.map(x => line(x, titles)).join('')}</div>` : '<p class="quiet">Nothing was decided yet.</p>'}`;
}
