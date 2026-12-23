// Serves dist/ with the headers of part 09, section 9. The values are read from the specification,
// so this server cannot differ from it. Needs only Node.
import { readdirSync, readFileSync } from 'node:fs';
import { createServer } from 'node:http';
import { extname, join } from 'node:path';

const dist = join(import.meta.dirname, 'dist');
const spec = readFileSync(
  join(import.meta.dirname, '../../docs/spec/09-build-deploy-operate.md'),
  'utf8',
);
const types = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript', '.css': 'text/css' };

function fromSpec(name) {
  const value = spec.match(new RegExp(`^\\| \`${name}\` \\| \`([^\`]+)\``, 'm'))?.[1];
  if (!value) throw new Error(`No value for ${name} in part 09`);
  return value;
}

const headers = Object.fromEntries(
  [
    'Content-Security-Policy',
    'X-Content-Type-Options',
    'Referrer-Policy',
    'Cross-Origin-Opener-Policy',
    'Cross-Origin-Resource-Policy',
    'Permissions-Policy',
  ].map((name) => [name, fromSpec(name)]),
);

const files = new Map(
  readdirSync(dist, { recursive: true, withFileTypes: true })
    .filter((entry) => entry.isFile())
    .map((entry) => join(entry.parentPath, entry.name))
    .map((file) => [file.slice(dist.length).replaceAll('\\', '/'), file]),
);
files.set('/', files.get('/index.html'));

createServer((request, response) => {
  const file = files.get(new URL(request.url, 'http://localhost').pathname);
  if (!file) {
    response.writeHead(404, headers).end();
    return;
  }
  response.writeHead(200, { ...headers, 'Content-Type': types[extname(file)] ?? 'text/plain' });
  response.end(readFileSync(file));
}).listen(4173, 'localhost', () => console.log('http://localhost:4173/?part=all'));
