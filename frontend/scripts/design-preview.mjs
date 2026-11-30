// Local-only design review server. No API, credentials, or production writes.
// Run: node scripts/design-preview.mjs
import { createServer } from "node:http";
import { readFile, stat } from "node:fs/promises";
import { dirname, extname, resolve, sep } from "node:path";
import { fileURLToPath } from "node:url";

const root = resolve(dirname(fileURLToPath(import.meta.url)), "../public/design-lab");
const types = { ".html": "text/html; charset=utf-8", ".css": "text/css; charset=utf-8", ".js": "text/javascript; charset=utf-8", ".png": "image/png", ".jpg": "image/jpeg", ".woff2": "font/woff2", ".md": "text/plain; charset=utf-8", ".txt": "text/plain; charset=utf-8" };
const server = createServer(async (req, res) => {
  try {
    const url = new URL(req.url, "http://localhost");
    if (url.pathname === "/") { res.writeHead(302, { Location: "/design-lab/" }); res.end(); return; }
    if (!url.pathname.startsWith("/design-lab/")) { res.writeHead(404); res.end(); return; }
    let file = resolve(root, "." + decodeURIComponent(url.pathname.slice("/design-lab".length)));
    if (file !== root && !file.startsWith(root + sep)) { res.writeHead(403); res.end(); return; }
    if ((await stat(file)).isDirectory()) file = resolve(file, "index.html");
    const content = await readFile(file);
    res.writeHead(200, { "Content-Type": types[extname(file)] ?? "application/octet-stream", "Cache-Control": "no-store" });
    res.end(content);
  } catch { res.writeHead(404); res.end("Not found"); }
});
server.listen(4173, "127.0.0.1", () => console.log("Design review: http://127.0.0.1:4173/design-lab/"));
