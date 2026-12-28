// Zero-dependency static server. ES modules and the YouTube iframe API both
// need an http(s) origin, so opening index.html from disk will not work.
//   npm start            -> http://localhost:5173
//   PORT=8080 npm start  -> custom port
import { createServer } from 'node:http';
import { readFile, stat } from 'node:fs/promises';
import { extname, join, normalize, resolve, sep } from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = resolve(fileURLToPath(new URL('..', import.meta.url)));
const PORT = Number(process.env.PORT || 5173);
const TYPES = {
  '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.mjs': 'text/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8', '.json': 'application/json; charset=utf-8', '.svg': 'image/svg+xml',
  '.png': 'image/png', '.jpg': 'image/jpeg', '.webp': 'image/webp', '.ico': 'image/x-icon', '.md': 'text/markdown; charset=utf-8',
  '.lss': 'application/xml; charset=utf-8', '.smile': 'text/plain; charset=utf-8',
  // the public guide in speedrunning-guide: narration, video, captions and feeds
  '.mp3': 'audio/mpeg', '.mp4': 'video/mp4', '.vtt': 'text/vtt; charset=utf-8', '.xml': 'application/xml; charset=utf-8',
};

const server = createServer(async (req, res) => {
  try {
    const url = new URL(req.url, 'http://x');
    let p = normalize(decodeURIComponent(url.pathname)).replace(/^([/\\])+/, '');
    let file = resolve(ROOT, p);
    if (file !== ROOT && !file.startsWith(ROOT + sep)) { res.writeHead(403).end(); return; }
    const s = await stat(file).catch(() => null);
    if (s && s.isDirectory()) file = join(file, 'index.html');
    const body = await readFile(file);
    const head = { 'Content-Type': TYPES[extname(file)] || 'application/octet-stream', 'Cache-Control': 'no-store', 'Accept-Ranges': 'bytes' };
    // A player asks for sound and video in byte ranges, and it can jump to a time only when it is answered in parts.
    const part = /^bytes=(\d+)-(\d*)$/.exec(req.headers.range || '');
    if (part) {
      const from = Number(part[1]), to = Math.min(part[2] ? Number(part[2]) : Infinity, body.length - 1);
      if (from > to) { res.writeHead(416, { 'Content-Range': `bytes */${body.length}` }).end(); return; }
      res.writeHead(206, { ...head, 'Content-Range': `bytes ${from}-${to}/${body.length}` });
      res.end(body.subarray(from, to + 1));
      return;
    }
    res.writeHead(200, head);
    res.end(body);
  } catch {
    res.writeHead(404, { 'Content-Type': 'text/plain' }).end('Not found');
  }
});

server.listen(PORT, () => console.log(`Dragonwilds raid lab → http://localhost:${PORT}`));
