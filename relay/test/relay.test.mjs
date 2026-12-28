// Runs the relay with wrangler dev and plays both sides: Claude signing in and calling tools, and the phone answering.
import assert from 'node:assert/strict';
import { spawn, execFileSync } from 'node:child_process';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { after, before, test } from 'node:test';
import * as claude from './fake-claude.mjs';

const PORT = 8799;
const SITE = `http://localhost:${PORT}`;
const TIMEOUT_MS = 2000;
const state = mkdtempSync(join(tmpdir(), 'relay-test-'));
let server;
let output = '';

before(async () => {
  server = spawn(
    process.execPath,
    ['node_modules/wrangler/bin/wrangler.js', 'dev', '--ip', '127.0.0.1', '--port', String(PORT), '--persist-to', state,
      '--env-file', '.dev.vars.example', '--var', `PUBLIC_URL:${SITE}`, '--var', `ANSWER_TIMEOUT_MS:${TIMEOUT_MS}`],
    { stdio: ['ignore', 'pipe', 'pipe'], env: { ...process.env, WRANGLER_SEND_METRICS: 'false', CI: '1' } },
  );
  for (const stream of [server.stdout, server.stderr]) stream.on('data', (chunk) => (output += chunk));
  for (let tries = 0; tries < 120; tries++) {
    if (await fetch(SITE).then((r) => r.ok, () => false)) return;
    await new Promise((done) => setTimeout(done, 250));
  }
  throw new Error(`The relay did not start:\n${output}`);
});

after(() => {
  // On Windows, wrangler's own child outlives it unless the whole tree is stopped
  if (process.platform === 'win32') execFileSync('taskkill', ['/pid', String(server.pid), '/T', '/F'], { stdio: 'ignore' });
  else server.kill();
  rmSync(state, { recursive: true, force: true, maxRetries: 10, retryDelay: 200 });
});

/****************************************************************************************************/
// The phone

// Limits count by address. Cloudflare sets this header itself, so only a local run can choose it
let address = 0;
const nextAddress = () => ({ 'CF-Connecting-IP': `192.0.2.${++address}` });

async function newPhone() {
  const response = await fetch(`${SITE}/phone/register`, { method: 'POST', headers: nextAddress() });
  assert.equal(response.status, 200);
  const { credential } = await response.json();
  return phoneWith(credential);
}

function phoneWith(credential) {
  const call = (method, path, body) =>
    fetch(`${SITE}/phone${path}`, {
      method,
      headers: { Authorization: `Bearer ${credential}` },
      body: body && JSON.stringify(body),
    });
  return {
    credential,
    call,
    claim: async () => (await (await call('POST', '/claim')).json()).request,
    code: async () => (await (await call('POST', '/link-code')).json()).code,
    linkRequest: async () => (await (await call('GET', '/link-request')).json()).request,
    decide: async (id, allow) => (await call('POST', '/link-request', { id, allow })).status,
    async claimSoon() {
      for (let tries = 0; tries < 40; tries++) {
        const request = await this.claim();
        if (request) return request;
        await new Promise((done) => setTimeout(done, 25));
      }
      throw new Error('No request arrived');
    },
  };
}

/****************************************************************************************************/
// Claude

const openLinkPage = () => claude.openLinkPage(SITE, nextAddress());
const link = async (phone) =>
  claude.link(SITE, await phone.code(), async (number) => {
    const request = await phone.linkRequest();
    assert.equal(request.number, number);
    assert.equal(await phone.decide(request.id, true), 204);
  });
const waitPage = async (submitted) => claude.waitForPhone(SITE, submitted, 1).catch(() => 'waiting');
const rpc = (...args) => claude.rpc(SITE, ...args);
const callTool = (...args) => claude.callTool(SITE, ...args);
const lunch = { amount: 98765.4321, type: 'expense', category: 'Food' };

/****************************************************************************************************/

test('Claude links, sees the tools, and gets the phone’s answer', async () => {
  const phone = await newPhone();
  const token = await link(phone);

  const hello = await rpc(token, 'initialize', {
    protocolVersion: '2025-06-18', capabilities: {}, clientInfo: { name: 'test', version: '1' },
  });
  assert.equal(hello.result.protocolVersion, '2025-06-18');
  const { tools } = (await rpc(token, 'tools/list')).result;
  assert.deepEqual(tools.map((each) => [each.name, each.annotations.readOnlyHint]), [
    ['list_transactions', true], ['get_spending_summary', true], ['add_transaction', false],
  ]);

  const reply = callTool(token, 'add_transaction', lunch);
  const request = await phone.claimSoon();
  assert.equal(request.tool, 'add_transaction');
  assert.deepEqual(request.arguments, lunch);
  assert.ok(request.expiresInMs > 0 && request.expiresInMs <= TIMEOUT_MS);
  assert.equal(await phone.claim(), null, 'a request is handed out once');
  assert.equal((await phone.call('POST', '/result', { id: request.id, ok: true, body: { added: { id: 7 } } })).status, 204);
  const result = await reply;
  assert.ok(!result.isError);
  assert.equal(result.content[0].text, '{"added":{"id":7}}');
});

test('An error from the phone reaches Claude as one', async () => {
  const phone = await newPhone();
  const reply = callTool(await link(phone), 'list_transactions');
  const { id } = await phone.claimSoon();
  await phone.call('POST', '/result', { id, ok: false, body: { error: 'Choose one of: Food' } });
  const result = await reply;
  assert.equal(result.isError, true);
  assert.match(result.content[0].text, /Choose one of/);
});

test('A request nobody took cannot be taken later', async () => {
  const phone = await newPhone();
  const result = await callTool(await link(phone), 'add_transaction', lunch);
  assert.equal(result.isError, true);
  assert.match(result.content[0].text, /nothing was changed/);
  assert.equal(await phone.claim(), null);
});

test('A write that was taken but not confirmed is reported as unknown', async () => {
  const phone = await newPhone();
  const reply = callTool(await link(phone), 'add_transaction', lunch);
  const { id } = await phone.claimSoon();
  assert.match((await reply).content[0].text, /may or may not have been saved/);
  assert.equal((await phone.call('POST', '/result', { id, ok: true, body: {} })).status, 410);
});

test('Requests only reach the phone that was linked', async () => {
  const [mine, other] = [await newPhone(), await newPhone()];
  const reply = callTool(await link(mine), 'list_transactions');
  const { id } = await mine.claimSoon();
  assert.equal(await other.claim(), null);
  assert.equal((await other.call('POST', '/result', { id, ok: true, body: {} })).status, 410);
  await mine.call('POST', '/result', { id, ok: true, body: { mine: true } });
  assert.match((await reply).content[0].text, /mine/);
});

test('Without the right secret or token there is no way in', async () => {
  const phone = await newPhone();
  const [id] = phone.credential.split('.');
  for (const credential of ['', id, `${id}.${'0'.repeat(64)}`, `${crypto.randomUUID()}.${'0'.repeat(64)}`]) {
    assert.equal((await phoneWith(credential).call('POST', '/claim')).status, 401);
  }
  const refused = await rpc(null, 'tools/list');
  assert.equal(refused.status, 401);
  assert.match(refused.headers.get('WWW-Authenticate'), /resource_metadata=/);
  assert.equal((await rpc('made:up:token', 'tools/list')).status, 401);
});

test('A link code works once, and a wrong one links nothing', async () => {
  const phone = await newPhone();
  const page = await openLinkPage();
  assert.ok(!page.html.includes('Claude <b>'), 'the client’s name is escaped');
  assert.equal((await page.submit('ABCD2345')).status, 400);

  const code = await phone.code();
  const replaced = await phone.code();
  assert.equal((await (await openLinkPage()).submit(code)).status, 400, 'a new code replaces the old one');
  const spaced = `${replaced.slice(0, 4).toLowerCase()} ${replaced.slice(4)}`;
  assert.equal((await (await openLinkPage()).submit(spaced)).status, 303);
  assert.equal((await (await openLinkPage()).submit(replaced)).status, 400);

  const cancelled = await (await openLinkPage()).submit('', 'deny');
  assert.match(cancelled.headers.get('Location'), /error=access_denied/);
});

test('Typing the code gives no access until the phone allows it', async () => {
  const [phone, other] = [await newPhone(), await newPhone()];
  assert.equal(await phone.linkRequest(), null);
  const submitted = await (await openLinkPage()).submit(await phone.code());
  assert.equal(submitted.headers.get('Location'), '/authorize/wait');
  assert.equal(await waitPage(submitted), 'waiting');

  const request = await phone.linkRequest();
  assert.deepEqual(Object.keys(request).sort(), ['app', 'host', 'id', 'number']);
  assert.equal(request.host, 'claude.ai');
  assert.equal(await other.linkRequest(), null);
  assert.equal(await other.decide(request.id, true), 410, 'another phone cannot allow it');
  assert.equal((await fetch(`${SITE}/authorize/wait`)).status, 400, 'another browser cannot collect it');

  assert.equal(await phone.decide(request.id, true), 204);
  assert.equal(await phone.decide(request.id, false), 410, 'it is decided once');
  assert.match((await waitPage(submitted)).headers.get('Location'), /^https:\/\/claude\.ai\/.*code=/);
  assert.equal((await waitPage(submitted)).status, 400, 'access is handed out once');
});

test('Refusing on the phone, a newer request and unlinking all end a waiting link', async () => {
  const phone = await newPhone();
  const refused = await (await openLinkPage()).submit(await phone.code());
  assert.equal(await phone.decide((await phone.linkRequest()).id, false), 204);
  const location = (await waitPage(refused)).headers.get('Location');
  assert.match(location, /error=access_denied/);
  assert.doesNotMatch(location, /[?&]code=/);

  const first = await (await openLinkPage()).submit(await phone.code());
  const old = await phone.linkRequest();
  const second = await (await openLinkPage()).submit(await phone.code());
  assert.equal(await phone.decide(old.id, true), 410);
  assert.equal((await waitPage(first)).status, 400);
  assert.equal(await waitPage(second), 'waiting');
  await phone.call('DELETE', '');
  assert.equal((await waitPage(second)).status, 400);
});

test('Unlinking ends Claude’s access and the phone’s', async () => {
  const phone = await newPhone();
  const token = await link(phone);
  assert.equal((await phone.call('DELETE', '')).status, 204);
  assert.equal((await rpc(token, 'tools/list')).status, 401);
  assert.equal((await phone.call('POST', '/claim')).status, 401);
});

test('One address can only register so many phones', async () => {
  const headers = nextAddress();
  const statuses = [];
  for (let i = 0; i < 12; i++) statuses.push((await fetch(`${SITE}/phone/register`, { method: 'POST', headers })).status);
  assert.equal(statuses[0], 200);
  assert.equal(statuses.at(-1), 429);
});

test('The log holds nothing personal', () => {
  assert.match(output, /"event":"answered"/);
  // Ids and timings hold random digits, so the amount has a point, which they never do
  const leaked = output.split("\n").filter((line) => /98765\.4321|Food|Choose one of|"mine"/.test(line));
  assert.deepEqual(leaked, []);
});
