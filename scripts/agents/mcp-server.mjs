#!/usr/bin/env node
// Sangha History & Smile MCP Server (zero-dependency JSON-RPC 2.0 over stdio).
// Exposes all ingested Claude / Claude Code / Instance Harvest / ChatGPT / Antigravity / Smile conversations,
// standing memory, local GitHub repositories, and Smile Prompt Language lint/mend tools.
import {
  getStats, searchConversations, getConversation, continueConversation, searchMemory, listRepos, smileTask, runSync,
} from './search-lib.mjs';
import { readFileSync, readdirSync, existsSync } from 'node:fs';
import { join } from 'node:path';
import { homedir } from 'node:os';

// The full Smile instructions are the text of the skill smile-prompt-language-syntax, read on each call.
// SMILE_INSTRUCTIONS_FILE names another file when set.
function smileInstructions() {
  if (process.env.SMILE_INSTRUCTIONS_FILE) return readFileSync(process.env.SMILE_INSTRUCTIONS_FILE, 'utf8');
  const synced = join(homedir(), '.claude', 'skills', 'synced');
  for (const dir of readdirSync(synced)) {
    const file = join(synced, dir, 'smile-prompt-language-syntax', 'SKILL.md');
    if (existsSync(file)) return readFileSync(file, 'utf8');
  }
  throw new Error(`No smile-prompt-language-syntax\\SKILL.md under ${synced}`);
}
// The sections are the pairs of lines indented by exactly four spaces, a header and then its footer.
function smileSections() {
  const lines = smileInstructions().split('\n');
  const marks = lines.map((l, i) => (/^ {4}\S/.test(l) ? i : -1)).filter(i => i >= 0);
  const sections = [];
  for (let k = 0; k + 1 < marks.length; k += 2) {
    const name = lines[marks[k]].trim().split(/\s+/).slice(1, -1).join(' ');
    sections.push({ name, firstLine: marks[k] + 1, lines: marks[k + 1] - marks[k] + 1, text: lines.slice(marks[k], marks[k + 1] + 1).join('\n') });
  }
  return sections;
}
function smileSection(wanted) {
  const found = smileSections().filter(s => s.name.toLowerCase().includes(String(wanted).toLowerCase()));
  if (!found.length) throw new Error(`No section named like "${wanted}". Call smile_sections for the names.`);
  return found.map(s => s.text).join('\n\n');
}
// Each prompt is read from its file on every call. A prompt whose file is absent is left out of the list.
const AGENT_PROMPTS_DIR = process.env.SMILE_AGENT_PROMPTS_DIR || 'D:\\Work\\New Agent Prompts';
function smilePrompts() {
  const prompts = [{
    name: 'smile-instructions',
    description: 'The full Smile Prompt Language instructions, the text of the skill smile-prompt-language-syntax.',
    read: smileInstructions,
  }];
  if (existsSync(AGENT_PROMPTS_DIR)) {
    for (const f of readdirSync(AGENT_PROMPTS_DIR).filter(f => f.endsWith('.smile'))) {
      prompts.push({
        name: f.slice(0, -'.smile'.length).replaceAll(' ', '-'),
        description: `A prompt for a new agent, ${f}, written in Smile.`,
        read: () => readFileSync(join(AGENT_PROMPTS_DIR, f), 'utf8'),
      });
    }
  }
  return prompts;
}
function smileResources() {
  return [
    { uri: 'smile://instructions', name: 'The full Smile instructions', read: smileInstructions },
    ...smileSections().map((s, i) => ({ uri: `smile://instructions/${i + 1}`, name: s.name, read: () => s.text })),
  ];
}

const TOOLS = [
  {
    name: 'smile_instructions',
    description: 'Return the full Smile Prompt Language instructions, the whole text of the skill smile-prompt-language-syntax, or only the sections whose name contains the section argument. Read it before writing any text for a model.',
    inputSchema: {
      type: 'object',
      properties: { section: { type: 'string', description: 'Optional part of a section name from smile_sections, any letter case.' } },
    },
    handler: async ({ section } = {}) => (section ? smileSection(section) : smileInstructions()),
  },
  {
    name: 'smile_sections',
    description: 'List the sections of the full Smile instructions, each with its name, its first line and its number of lines.',
    inputSchema: { type: 'object', properties: {} },
    handler: async () => smileSections().map(({ name, firstLine, lines }) => ({ name, firstLine, lines })),
  },
  {
    name: 'conversation_stats',
    description: 'Return counts and status across every AI conversation source of the Sangha History store, and local GitHub repositories. totalConversations counts each conversation once, and secondCopies counts the further copies of them.',
    inputSchema: { type: 'object', properties: {} },
    handler: async () => getStats(),
  },
  {
    name: 'search_conversations',
    description: 'Full-text and metadata search across every conversation of the Sangha History store. Returns matching conversation metadata and timestamped turn excerpts.',
    inputSchema: {
      type: 'object',
      properties: {
        query: { type: 'string', description: 'Keywords to search across titles, project names, and conversation turns (leave empty for most recent).' },
        source: { type: 'string', description: 'Optional source filter, all or a source named by conversation_stats, such as claude-code, claude-web, claude-code-harvest, claude-code-subagent, chatgpt, antigravity, gemini-cli, kimi, pi-session, opencode-session, instance-messages. Part of a name finds each source that has it.' },
        project: { type: 'string', description: 'Optional project name substring (e.g. osrs, smile, amenti, dragonwilds).' },
        role: { type: 'string', description: 'Optional turn role filter: user, assistant, tool, tool_error, agent, attachment, system.' },
        limit: { type: 'number', description: 'Max conversations to return (default 15, max 100).' },
      },
    },
    handler: async (args = {}) => searchConversations(args),
  },
  {
    name: 'get_conversation',
    description: 'Fetch the full normalised transcript (turns) and Instance Harvest report (if available) for a conversation by ID, filename, or title words.',
    inputSchema: {
      type: 'object',
      properties: {
        id: { type: 'string', description: 'Conversation ID (full or prefix), filename, or title words from search_conversations.' },
        maxTurns: { type: 'number', description: 'Maximum turns to return (default 80).' },
        wholeFiles: { type: 'boolean', description: 'Give the whole text of each attached file (default false, the first 2,000 characters of each).' },
        thinking: { type: 'boolean', description: 'Give the thinking the model wrote before each turn (default false, its number of characters as thinkingCharacters).' },
      },
      required: ['id'],
    },
    handler: async ({ id, maxTurns = 80, wholeFiles = false, thinking = false } = {}) => getConversation(id, { maxTurns, thinking, fileCharacters: wholeFiles ? 0 : 2000 }),
  },
  {
    name: 'continue_conversation',
    description: 'Return a conversation formatted with its origin label line (service, model, project, date, title) followed by its verbatim turns and harvest report, ready to continue.',
    inputSchema: {
      type: 'object',
      properties: {
        id: { type: 'string', description: 'Conversation ID (full or prefix), filename, or title words.' },
        maxTurns: { type: 'number', description: 'Maximum turns to include (default 250).' },
        wholeFiles: { type: 'boolean', description: 'Give the whole text of each attached file (default false, the first 2,000 characters of each).' },
      },
      required: ['id'],
    },
    handler: async ({ id, maxTurns = 250, wholeFiles = false } = {}) => continueConversation(id, { maxTurns, fileCharacters: wholeFiles ? 0 : 2000 }),
  },
  {
    name: 'search_standing_memory',
    description: 'Search standing agent instructions (CLAUDE.md, custom-prompt.md, project memory/*.md, slash commands) and the Instance Harvest requirement/learning reports.',
    inputSchema: {
      type: 'object',
      properties: {
        query: { type: 'string', description: 'Keywords to search in standing memories and harvest reports.' },
        limit: { type: 'number', description: 'Max results to return (default 15).' },
      },
    },
    handler: async (args = {}) => searchMemory(args),
  },
  {
    name: 'list_github_repos',
    description: 'List or filter all local GitHub repositories cloned on this PC.',
    inputSchema: {
      type: 'object',
      properties: {
        filter: { type: 'string', description: 'Optional substring filter on repo name, path, or remote URL.' },
        limit: { type: 'number', description: 'Max repos to return (default 100).' },
      },
    },
    handler: async (args = {}) => listRepos(args),
  },
  {
    name: 'smile_lint',
    description: 'Lint Smile Prompt Language text using the canonical Smile checker (Smile for VS Code). Returns diagnostics or "Every face meets the conventions."',
    inputSchema: {
      type: 'object',
      properties: {
        text: { type: 'string', description: 'Smile text content to lint (or omit if filePath is provided).' },
        filePath: { type: 'string', description: 'Path to an existing .smile or .md file to lint.' },
      },
    },
    handler: async ({ text, filePath } = {}) => {
      if (filePath) return smileTask('lint', [filePath]);
      if (typeof text === 'string') return smileTask('lint', [], text);
      throw new Error('Provide either text or filePath');
    },
  },
  {
    name: 'smile_mend',
    description: 'Auto-mend Smile Prompt Language text (indentation, labels, outer gratitude) without changing a single word.',
    inputSchema: {
      type: 'object',
      properties: {
        text: { type: 'string', description: 'Smile text content to mend and return.' },
        filePath: { type: 'string', description: 'Optional file path to mend in place.' },
      },
    },
    handler: async ({ text, filePath } = {}) => {
      if (filePath) return smileTask('mend', [filePath]);
      if (typeof text === 'string') return smileTask('mend', ['--print'], text);
      throw new Error('Provide either text or filePath');
    },
  },
  {
    name: 'sync_repos_and_history',
    description: 'Pull/clone GitHub repos, re-ingest conversation histories, and refresh sangha-vault.',
    inputSchema: {
      type: 'object',
      properties: {
        repos: { type: 'boolean', description: 'Pull/clone GitHub repos (default false unless requested).' },
        history: { type: 'boolean', description: 'Re-run conversation history ingest (default true).' },
        vault: { type: 'boolean', description: 'Refresh sangha-vault copies (default false).' },
      },
    },
    handler: async ({ repos = false, history = true, vault = false } = {}) => runSync({ repos, history, vault }),
  },
];

function send(msg) {
  process.stdout.write(JSON.stringify(msg) + '\n');
}

async function handleMessage(msg) {
  if (!msg || typeof msg !== 'object') return;
  const { id, method, params } = msg;
  if (id === undefined) return; // notification (e.g. notifications/initialized)

  try {
    if (method === 'initialize') {
      return send({
        jsonrpc: '2.0',
        id,
        result: {
          protocolVersion: params?.protocolVersion || '2024-11-05',
          capabilities: { tools: {}, prompts: {}, resources: {} },
          serverInfo: { name: 'sangha-history', version: '1.1.0' },
        },
      });
    }
    if (method === 'ping') {
      return send({ jsonrpc: '2.0', id, result: {} });
    }
    if (method === 'tools/list') {
      return send({
        jsonrpc: '2.0',
        id,
        result: {
          tools: TOOLS.map(({ name, description, inputSchema }) => ({ name, description, inputSchema })),
        },
      });
    }
    if (method === 'tools/call') {
      const tool = TOOLS.find(t => t.name === params?.name);
      if (!tool) {
        return send({
          jsonrpc: '2.0',
          id,
          result: { isError: true, content: [{ type: 'text', text: `Unknown tool: ${params?.name}` }] },
        });
      }
      const out = await tool.handler(params?.arguments || {});
      return send({
        jsonrpc: '2.0',
        id,
        result: { content: [{ type: 'text', text: typeof out === 'string' ? out : JSON.stringify(out, null, 2) }] },
      });
    }
    if (method === 'resources/list') {
      return send({
        jsonrpc: '2.0',
        id,
        result: { resources: smileResources().map(({ uri, name }) => ({ uri, name, mimeType: 'text/plain' })) },
      });
    }
    if (method === 'resources/read') {
      const resource = smileResources().find(r => r.uri === params?.uri);
      if (!resource) throw new Error(`Unknown resource: ${params?.uri}`);
      return send({
        jsonrpc: '2.0',
        id,
        result: { contents: [{ uri: resource.uri, mimeType: 'text/plain', text: resource.read() }] },
      });
    }
    if (method === 'prompts/list') {
      return send({
        jsonrpc: '2.0',
        id,
        result: { prompts: smilePrompts().map(({ name, description }) => ({ name, description })) },
      });
    }
    if (method === 'prompts/get') {
      const prompt = smilePrompts().find(p => p.name === params?.name);
      if (!prompt) throw new Error(`Unknown prompt: ${params?.name}`);
      return send({
        jsonrpc: '2.0',
        id,
        result: {
          description: prompt.description,
          messages: [{ role: 'user', content: { type: 'text', text: prompt.read() } }],
        },
      });
    }
    return send({
      jsonrpc: '2.0',
      id,
      error: { code: -32601, message: `Method not found: ${method}` },
    });
  } catch (e) {
    return send({
      jsonrpc: '2.0',
      id,
      result: { isError: true, content: [{ type: 'text', text: String(e?.message || e) }] },
    });
  }
}

let buf = '';
process.stdin.setEncoding('utf8');
process.stdin.on('data', chunk => {
  buf += chunk;
  let nl;
  while ((nl = buf.indexOf('\n')) !== -1) {
    const line = buf.slice(0, nl).trim();
    buf = buf.slice(nl + 1);
    if (!line || line.startsWith('Content-Length:')) continue;
    try {
      const parsed = JSON.parse(line);
      handleMessage(parsed);
    } catch {}
  }
});
