// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// The transcripts of the agents one Claude Code session started, for ingest.mjs.
// An agent started with the Agent tool is <session>\subagents\<name>.jsonl.
// An agent started by a workflow is two folders deeper, <session>\subagents\workflows\<workflow>\agent-<id>.jsonl,
// beside the workflow's own journal.jsonl, which is the record of the workflow and no agent's transcript.
// Until 2026-12-21 the store read the first kind alone, and 1,662 agents of workflows were on disk and in no store.
import fs from 'node:fs';
import path from 'node:path';

const ls = dir => { try { return fs.readdirSync(dir, { withFileTypes: true }); } catch { return []; } };

// Every agent transcript under one session folder, each with the name of the workflow it ran in, or null.
export function subagentFiles(sessionDir) {
  const sdir = path.join(sessionDir, 'subagents'), out = [];
  for (const s of ls(sdir)) if (!s.isDirectory() && s.name.endsWith('.jsonl')) out.push({ file: path.join(sdir, s.name), workflow: null });
  const wdir = path.join(sdir, 'workflows');
  for (const w of ls(wdir)) {
    if (!w.isDirectory()) continue;
    for (const a of ls(path.join(wdir, w.name))) {
      if (!a.isDirectory() && /^agent-.+\.jsonl$/.test(a.name)) out.push({ file: path.join(wdir, w.name, a.name), workflow: w.name });
    }
  }
  return out;
}
