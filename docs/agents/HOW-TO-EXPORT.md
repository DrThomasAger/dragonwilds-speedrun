# Exports that need your action

The Observatory has already ingested everything on this machine (`data/kb/agents/sources.json`). Some sources live only on the providers' servers, so you have to export them. Each section below gives the steps and where to put the file. After that, run:

```
node scripts/agents/ingest.mjs && node --max-old-space-size=8192 scripts/agents/score.mjs
```

Always save exports to **D:**, never to C:.

## 1. Gemini web/app chats (gemini.google.com): Google Takeout

There are no Gemini chats on disk, and Drive only has Gemini images.

1. Open https://takeout.google.com while signed in as **hanjoyoutaku@gmail.com**. Repeat later for crystallizationculture@gmail.com and hanjopurebuddha@gmail.com if you used Gemini there.
2. Click **Deselect all**.
3. Tick **My Activity**, then click **All activity data included**. In that list, **Deselect all** and tick only **Gemini Apps**.
4. Click **Multiple formats** and change *Activity records* from HTML to **JSON**.
5. Optionally tick **Gemini** (Gems and saved info) as well.
6. Click **Next step**: Export once, .zip, 2 GB. Click **Create export**.
7. When the email arrives, download the zip and extract it to `D:\labyrinth\Exports\Takeout\<account>\`. The file you need is `Takeout\My Activity\Gemini Apps\MyActivity.json`.
8. Tell Claude "ingest Gemini Takeout". The ingest step then gets a `gemini-web` parser for `MyActivity.json`. Each record has `time`, `title` (your prompt) and `safeHtmlItem` (the reply).

## 2. ChatGPT after November 2023

The newest export on disk is from 2023-11-12. It holds 3,265 unique conversations across 3 accounts.

1. Go to https://chatgpt.com → profile → **Settings → Data controls → Export data → Confirm export**.
2. Do this for each account you still use: hanjoyoutaku, crystallizationculture and hanjopurebuddha.
3. Download the zip from the email link. The link expires after 24 hours.
4. Extract each account to `D:\labyrinth\Github\OpenSophia\OpenSophia\data_exports\<n>-2026\`. Any folder under `D:\labyrinth\Github\OpenSophia\OpenSophia\data_exports` is picked up automatically.
5. Re-run ingest. Conversations are deduplicated by id, and the longest copy is kept.

## 3. Claude.ai web / desktop chats

These are separate from Claude Code, whose sessions are already ingested.

1. Go to https://claude.ai → **Settings → Privacy → Export data**.
2. Download the zip from the email. It contains `conversations.json`, `projects.json` and `users.json`.
3. Extract it to `D:\labyrinth\Exports\claude-ai\<date>\`.
4. Tell Claude "ingest claude.ai export". Its `conversations.json` has `chat_messages[]` with a `sender` of human/assistant and `created_at`. It is a different shape from the ChatGPT export, so it needs its own small parser.

## 4. Claude Code sessions that only survive as prompt history

131 sessions (Nov 2025 – Oct 2026) exist only in `~/.claude/history.jsonl`. Claude Code removed their transcripts (`cleanupPeriodDays`, which defaults to 30 days).

To keep future transcripts:

1. Add `"cleanupPeriodDays": 100000` to `C:\Users\Hanjo\.claude\settings.json`. Make this change yourself, or ask Claude to do it via `/config` (update-config).
2. To keep a copy on D:, schedule `robocopy C:\Users\Hanjo\.claude\projects D:\labyrinth\Exports\claude-code-projects /E /XO`. Then add that folder to the ingest's Claude roots.

## 5. Antigravity IDE

Nothing to export. The `others` step reads each conversation from the files Antigravity keeps:

- `~/.gemini/antigravity/brain/<id>/.system_generated/logs/transcript_full.jsonl` has the prompts, the tool calls and the replies. The CLI has the same under `~/.gemini/antigravity-cli/brain`.
- `~/.gemini/antigravity/conversations/<id>.db` is a SQLite database with protobuf rows. A reply the transcript lacks is read from it (`antigravity-databases.mjs`).
- `~/.gemini/antigravity/conversation_summaries.db` has the workspace folder and the title (`antigravity-workspaces.mjs`).
- An agent started by another conversation has its task in the first `SYSTEM_MESSAGE` of its transcript, with the id of the conversation that gave it. It is stored as a turn of the role `agent`, and `parent` names that conversation (`more-programs.mjs`).

## 6. Other assistants

- **Kimi, Grok, Perplexity, DeepSeek web:** each has *Settings → Export / Download data*. Save the file to `D:\labyrinth\Exports\<service>\` and ask for a parser.
- **GitHub Copilot (VS Code):** nothing to export. The `copilot` step reads the `.json` and `.jsonl` files in `chatSessions` of every workspace and in `globalStorage\emptyWindowChatSessions`. A session with no request is left out.
- **LM Studio:** nothing to export. The `others` step reads `conversations\*.json` under `~/.lmstudio`, `D:\LMStudio\LM Studio` and `D:\LMStudio`.
- **OpenCode:** nothing to export. The `programs` step reads `~/.local/share/opencode/opencode.db`.
