import { safe, big, at } from './app.js';
// A picture of the way through the programs: how far it came, and where it went wrong.

/** Which part is at fault, and the words for it. part: a number for a program, 'out' for the other company, 'edge 1' for the way after program 1. */
function fault(d, c) {
  const names = d.stops.map(s => s.program), last = names.length - 1, i = at(c), a = c.answer, name = k => big(names[k]), asker = Math.max(0, names.indexOf(d.asker ?? names[1]));
  const own = names.indexOf(a?.service), here = names.indexOf(a?.where), next = Math.min(i + 1, last), sure = a && a.by !== 'nobody';
  const say = (part, words) => ({ part, words, sure });
  if (c.ok) return null;
  if (here >= 0) return say(here, d.stops[here].up ? `In ${name(here)}` : `${name(here)} has stopped`);
  if (a?.where === d.outside) return say('out', `Between ${name(asker)} and the ${d.outside}`);
  if (a?.where === 'messages') { const from = Math.max(0, i); return say('edge ' + from, `The message from ${name(from)} to ${name(from === last ? 0 : from + 1)}`); }
  if (a?.where === 'settings') { const k = own >= 0 ? own : asker; return say(k, `The settings of ${name(k)}`); }
  if (a?.where === 'database') return say(next, `The database, while ${name(next)} was working`);
  return i === last ? say('end', 'It went all the way, but the result is not right') : say('edge ' + i, `After ${name(i)}. Why is not known yet`);
}

/** c: what is stuck, or nothing for a picture of the whole business. */
export function flow(d, c) {
  const f = c && fault(d, c), i = c ? at(c) : -1, n = d.stops.length, asker = Math.max(0, d.stops.findIndex(s => s.program === (d.asker ?? d.stops[1].program)));
  const tone = part => f && String(f.part) === String(part) ? (f.sure ? 'bad' : 'maybe') : '';
  const mark = t => t === 'bad' ? '✕' : t === 'maybe' ? '?' : t === 'done' ? '✓' : '';
  const node = (cls, col, title, text) => `<li class="node ${cls}" style="--at:${col}"><b><i aria-hidden="true">${mark(cls.split(' ')[0])}</i>${safe(title)}</b><span>${text}</span></li>`;
  const line = (t, col, k) => `<li class="line ${t}" style="--at:${col}" ${t ? `aria-label="${t === 'bad' ? 'Broken here' : 'Stopped here'}"` : 'aria-hidden="true"'}><i>${t && t !== 'done' ? mark(t) : ''}</i></li>`;
  let out = '';
  d.stops.forEach((s, k) => {
    const stuck = c ? 0 : d.cases.filter(x => at(x) === k).reduce((sum, x) => sum + x.count, 0), t = tone(k) || (c ? k <= i || c.ok ? 'done' : 'todo' : s.up ? stuck ? 'maybe' : 'done' : 'bad');
    const text = c ? safe(big(c.steps[k])) : `${s.up ? 'Runs' : 'Stopped'}${s.waiting ? `, ${s.waiting} waiting` : ''}${stuck ? `<br><strong>${stuck.toLocaleString('en-IN')} stuck</strong>` : ''}`;
    out += node(t, 2 * k + 1, big(s.program), text);
    if (k === asker) out += `<li class="line down ${tone('out')}" style="--at:${2 * k + 1}" aria-hidden="true"><i>${mark(tone('out'))}</i></li>` + node(`${tone('out') || 'todo'} out`, 2 * k + 1, big(d.outside), 'Another company');
    out += line(tone('edge ' + k) || (c && (k < i || c.ok) ? 'done' : ''), 2 * k + 2);
  });
  out += node(c?.ok ? 'done' : tone('end') || 'todo', 2 * n + 1, 'Finished', c ? c.ok ? 'It ended well' : f.part === 'end' ? 'Not right' : 'Not reached' : `${d.counts.good.toLocaleString('en-IN')} of ${d.counts.all.toLocaleString('en-IN')}`);
  return `${f ? `<p class="fault ${f.sure ? 'bad' : ''}"><span>${f.sure ? 'What went wrong' : f.part === 'end' ? 'What is wrong' : 'Where it stopped'}</span>${safe(f.words)}</p>` : ''}<ol class="flow" style="--n:${n}" aria-label="The way through the programs">${out}</ol>`;
}
