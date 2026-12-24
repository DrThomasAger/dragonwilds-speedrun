# Agents working in this repository

This file is for every AI agent that works here, from any vendor (Claude, Gemini, Codex, Copilot, Cursor, local models). `CLAUDE.md` and `GEMINI.md` point here. Read it before reading or adding data.

INHERITANCE.md holds what the files leave unsaid (where Hanjo is in the game, how the live site keeps up, the Aero kit, the Blog, the Raid Lab Guide); read it in full when inheriting this project. CONNECTION.md says what another project can take from here.

## The real-time data interface (the live feed)

Live data goes in and out of the Raid Lab through one interface, the **bridge** (`scripts/bridge.clj`). It runs on Hanjo's PC with `bb lab` (or `npm run lab`) and listens only on `127.0.0.1:5180`. The public GitHub Pages site has no bridge.

### Reading

| Call | Returns |
|---|---|
| `GET http://127.0.0.1:5180/api/status` | `{bridge, claude, game, feed, tails, twitchLive, repl, gameReplPort}`. `tails` gives the number of files followed for each source. Call this first to see whether the bridge is up. |
| `GET http://127.0.0.1:5180/api/feed` | `{events: [...last 100], snapshot}` |
| `GET http://127.0.0.1:5180/api/events` | A server-sent event stream. The first message is `{type:"hello", events, snapshot, busy}`. After it come `{type:"feed", event}`, `{type:"game", snapshot}`, `{type:"reload", files}`, `{type:"claude", event}` and `{type:"ping"}`. |
| `live/feed.jsonl` | Every feed event ever, one JSON line each, append-only. Use it when the bridge isn't running, or to read history. |

Every event is `{at, source, type, text, ...}`, with `at` in epoch milliseconds.

### Sources that already flow in

| `source` | Where it comes from |
|---|---|
| `app` | The app's own events: splits, PBs, resets and practice results (`js/lib/bridge.js` posts them) |
| `osrs` | A snapshot polled from the RuneLite client nREPL (port 7889, or `LAB_GAME_REPL_PORT`), plus the files named in `LAB_OSRS_EVENTS` |
| `kb` | `data/kb/raw/ingest-log.jsonl`: each new item the ingesters find. Progress lines are skipped. |
| `twitch` | `data/kb/raw/twitch/live-*.jsonl`: runners' live chat. The bridge starts `scripts/ingest/twitch-live.mjs` itself; `LAB_TWITCH_LIVE=0` turns that off. |
| `log` | Whatever `LAB_GAME_FILE` names |

`LAB_OSRS_EVENTS` and `LAB_GAME_FILE` take globs, and several paths separated by `;`.

### Adding a source (use these ways, never a new channel)

There are two ways in, and both reach the Claude panel, the KB page's "Live from the lab" box and `live/feed.jsonl` within a second.

1. **Push.** Send `POST http://127.0.0.1:5180/api/feed` with a JSON body `{"source":"<name>","type":"<kind>","text":"<one readable line>", ...}`. Use this from a process that is already running.
2. **Append.** Write one JSON line per item to an append-only file and have the bridge follow it. Under `data/kb/raw/`, add a pattern to `tail-sources` in `scripts/bridge.clj`. Elsewhere, add its path to `LAB_OSRS_EVENTS` or `LAB_GAME_FILE`. A line can be `{kind|type, text|title|message, ...}`; any other JSON is shown as its first 400 characters. A line that isn't JSON is shown as written.

Files the bridge already follows are read from their end, so history is never replayed. A file that appears later is read from its start.

### The hourly ingesters (not real time)

`scripts/ingest/run-all.mjs` collects speedrun.com, YouTube, Reddit, Twitch VODs and Discord into `data/kb/raw/` (`.github/workflows/ingest.yml`, hourly at :43). The details are in `scripts/ingest/README.md`. Each new item it finds is a line in `ingest-log.jsonl`, so it also shows up in the live feed when the bridge is running.

## Rules that apply to every agent

- When Hanjo asks for something, do it yourself, start to finish, and tell him afterwards what was done. Don't offer it as an option or ask whether to do it. (Hanjo, 2026-11-05: "never talk to me do it yourself".)
- Never write to the C: drive on Hanjo's PC. Temp files and caches go under `D:\claude-temp`.
- Nothing aimed at the OSRS client may run heavy work on its client thread. Read what the OSRS aids already write to files (`tick_monitor\live_<name>\...`) and leave the client alone. The OSRS project's own `CLAUDE.md` holds the full rules.
- Private data stays in the private vault (see `CLAUDE.md`). Never copy it into this public repo.

## Open

- The bridge's live tails were run end to end on 2026-12-24, twice and at the same time, by two cloud sessions with Babashka (one from nixpkgs, `nix build nixpkgs#babashka`). These passed:
  - `/api/status` listed `tails`.
  - The kb, twitch, osrs and log sources all delivered lines.
  - Globs worked in `LAB_OSRS_EVENTS` and `LAB_GAME_FILE`, with `;` between paths.
  - Files that appeared later were picked up, and a truncated file was read again from its start.
  - `POST /api/feed` reached the feed and `live/feed.jsonl`.
  - `progress` lines stayed out.
  - `/api/events` opened with its hello message.
  - The Twitch monitor joined the runners' channels over wss.

  Three things were changed in `scripts/bridge.clj` from those runs:
  - A kb line takes its text from `title`, `text` or `message`, and its type from `kind` or `type`.
  - The bridge marks where every followed file ends before the server answers.
  - A half-written last line waits for its newline.

  Not yet run on Hanjo's Windows PC: Claude in the panel (`cmd /c claude`) and the OSRS snapshot from a live game client.
- On GitHub's runners YouTube blocks the address on every hourly run, with "confirm you're not a bot" or "This content isn't available". The CI YouTube step backs off and stops after two videos, so new transcripts and comments come from a local run: `node scripts/ingest/run-all.mjs --only=youtube` on the PC. Until 2026-12-24 the second message marked 235 live videos unavailable for good. They are retried now (see `scripts/ingest/README.md`).
- Eight faults of the bridge and the app that the lab run of 18 December recorded have their mends in pull request 6 (https://github.com/DrThomasAger/dragonwilds-speedrun/pull/6). Three were run again against main on 24 December and are in its table. The other five wait for a second run before the merge.
