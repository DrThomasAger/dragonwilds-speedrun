// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// Cases for claude-subagent-files.mjs, run with node scripts/agents/claude-subagent-files.test.mjs.
// A planted session folder under D:\Temp, then every session folder under ~\.claude\projects.
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { subagentFiles } from './claude-subagent-files.mjs';

let pass = 0, fail = 0;
const check = (name, ok, got) => { if (ok) { pass++; console.log('PASS', name); } else { fail++; console.log('FAIL', name, '| got', JSON.stringify(got)); } };

// a planted session
const ROOT = fs.mkdtempSync(path.join(fs.existsSync('D:\\Temp') ? 'D:\\Temp' : os.tmpdir(), 'subagent-files-'));
const session = path.join(ROOT, 'session-lotus');
const put = (rel, text = '{"type":"user"}\n') => { const f = path.join(session, rel); fs.mkdirSync(path.dirname(f), { recursive: true }); fs.writeFileSync(f, text); return f; };
put('subagents/agent-amber.jsonl');
put('subagents/agent-amber.meta.json', '{}');
put('subagents/workflows/wf_meadow-111/agent-cedar.jsonl');
put('subagents/workflows/wf_meadow-111/agent-cedar.meta.json', '{}');
put('subagents/workflows/wf_meadow-111/journal.jsonl');
put('subagents/workflows/wf_sunbeam-222/agent-jasmine.jsonl');
put('subagents/workflows/wf_sunbeam-222/agent-willow.jsonl');
put('subagents/workflows/a-note-beside-the-workflows.jsonl');
fs.mkdirSync(path.join(session, 'subagents', 'workflows', 'wf_quiet-333'), { recursive: true });
const got = subagentFiles(session);
const names = got.map(a => `${a.workflow || 'direct'}/${path.basename(a.file)}`).sort();
check('one agent of the Agent tool and three agents of two workflows are found',
  JSON.stringify(names) === JSON.stringify(['direct/agent-amber.jsonl', 'wf_meadow-111/agent-cedar.jsonl', 'wf_sunbeam-222/agent-jasmine.jsonl', 'wf_sunbeam-222/agent-willow.jsonl']), names);
check('the journal of a workflow is left out', !got.some(a => path.basename(a.file) === 'journal.jsonl'), names);
check('a file beside the workflow folders is left out', !got.some(a => /a-note-beside/.test(a.file)), names);
check('the files that describe an agent are left out', got.every(a => a.file.endsWith('.jsonl')), names);
check('each file found is on disk', got.every(a => fs.existsSync(a.file)), names);
check('a session with no agents gives none', subagentFiles(path.join(ROOT, 'session-with-no-agents')).length === 0, null);
check('a workflow folder with nothing in it gives none of its own', !got.some(a => a.workflow === 'wf_quiet-333'), names);
fs.rmSync(ROOT, { recursive: true, force: true });

// every session on this PC
const projects = path.join(os.homedir(), '.claude', 'projects');
if (fs.existsSync(projects)) {
  const t0 = Date.now();
  let sessions = 0, direct = 0, ofWorkflows = 0, workflows = new Set(), journals = 0, bytes = 0;
  for (const p of fs.readdirSync(projects, { withFileTypes: true })) {
    if (!p.isDirectory()) continue;
    for (const s of fs.readdirSync(path.join(projects, p.name), { withFileTypes: true })) {
      if (!s.isDirectory()) continue;
      const found = subagentFiles(path.join(projects, p.name, s.name));
      if (found.length) sessions++;
      for (const a of found) {
        if (a.workflow) { ofWorkflows++; workflows.add(`${s.name}/${a.workflow}`); bytes += fs.statSync(a.file).size; } else direct++;
        if (path.basename(a.file) === 'journal.jsonl') journals++;
      }
    }
  }
  const ms = Date.now() - t0;
  console.log(`on this PC, ${sessions} sessions have agents: ${direct} of the Agent tool, ${ofWorkflows} of ${workflows.size} workflows in ${Math.round(bytes / 1048576)} MB, found in ${ms} ms`);
  check('agents of workflows are found on this PC', ofWorkflows > 0, { ofWorkflows });
  check('no journal is among them', journals === 0, { journals });
} else console.log('SKIP the sessions of this PC, no ~\\.claude\\projects here');

console.log(`${pass} of ${pass + fail} pass`);
process.exitCode = fail ? 1 : 0;
