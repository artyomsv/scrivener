// Serves site/ under a subfolder and without any header for security, as a plain static host does.
import { existsSync, readFileSync, statSync } from 'node:fs';
import { createServer } from 'node:http';
import { extname, join } from 'node:path';

const FOLDER = '/scrivener/';
const site = join(import.meta.dirname, '../site');
const types = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.svg': 'image/svg+xml',
};

createServer((request, response) => {
  const { pathname } = new URL(request.url, 'http://localhost');
  const file = join(site, pathname.slice(FOLDER.length) || 'index.html');
  const found = pathname.startsWith(FOLDER) && file.startsWith(site) && existsSync(file) && statSync(file).isFile();
  if (request.method !== 'GET' || !found) {
    response.writeHead(404).end();
    return;
  }
  response.writeHead(200, { 'Content-Type': types[extname(file)] ?? 'text/plain' });
  response.end(readFileSync(file));
}).listen(4175, 'localhost');
