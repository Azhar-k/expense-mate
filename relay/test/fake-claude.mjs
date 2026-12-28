// Signs in to the relay and calls its tools the way Claude does. Also a command, for trying a phone without Claude:
//   node test/fake-claude.mjs link <code from the phone>
//   node test/fake-claude.mjs add_transaction '{"amount":450,"type":"expense","category":"Food"}'
// RELAY=https://... picks a relay other than the local one.
import assert from 'node:assert/strict';
import { createHash, randomBytes } from 'node:crypto';
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const CALLBACK = 'https://claude.ai/api/mcp/auth_callback';

export async function openLinkPage(site, headers = {}) {
  const { client_id } = await (
    await fetch(`${site}/oauth/register`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ client_name: 'Claude <b>', redirect_uris: [CALLBACK], token_endpoint_auth_method: 'none' }),
    })
  ).json();
  const verifier = randomBytes(32).toString('base64url');
  const url = `${site}/authorize?${new URLSearchParams({
    response_type: 'code',
    client_id,
    redirect_uri: CALLBACK,
    state: 'abc',
    scope: 'expenses offline_access',
    resource: `${site}/mcp`,
    code_challenge: createHash('sha256').update(verifier).digest('base64url'),
    code_challenge_method: 'S256',
  })}`;
  const page = await fetch(url);
  const html = await page.text();
  assert.equal(page.status, 200, html);
  return {
    html,
    client_id,
    verifier,
    submit: (code, decision = 'approve') =>
      fetch(url, {
        method: 'POST',
        redirect: 'manual',
        headers: { ...headers, Cookie: page.headers.getSetCookie().map((each) => each.split(';')[0]).join('; '), Origin: site },
        body: new URLSearchParams({ handle: /name="handle" value="([^"]+)"/.exec(html)[1], code, decision }),
      }),
  };
}

/** Reloads the waiting page the way a browser does, until it leads somewhere. */
export async function waitForPhone(site, submitted, tries = 120) {
  const Cookie = submitted.headers.getSetCookie().find((each) => each.startsWith('link_wait='))?.split(';')[0] ?? '';
  for (; tries > 0; tries--) {
    const page = await fetch(`${site}/authorize/wait`, { headers: { Cookie }, redirect: 'manual' });
    if (page.status !== 200) return page;
    await new Promise((done) => setTimeout(done, 1000));
  }
  throw new Error('Nobody decided on the phone');
}

export const numberOn = (html) => /<strong>(\d{4})<\/strong>/.exec(html)?.[1];

/** @param decide called with the number the browser shows; by default a person decides on the phone */
export async function link(site, code, decide = (number) => console.log(`Allow it on the phone if it shows ${number}`)) {
  const page = await openLinkPage(site);
  const submitted = await page.submit(code);
  assert.equal(submitted.status, 303, await submitted.text());
  const cookie = submitted.headers.getSetCookie().find((each) => each.startsWith('link_wait=')).split(';')[0];
  await decide(numberOn(await (await fetch(`${site}/authorize/wait`, { headers: { Cookie: cookie } })).text()));
  const approved = await waitForPhone(site, submitted);
  assert.equal(approved.status, 302, await approved.text());
  const back = new URL(approved.headers.get('Location'));
  assert.equal(back.origin + back.pathname, CALLBACK);
  const tokens = await (
    await fetch(`${site}/oauth/token`, {
      method: 'POST',
      body: new URLSearchParams({
        grant_type: 'authorization_code',
        code: back.searchParams.get('code'),
        client_id: page.client_id,
        redirect_uri: CALLBACK,
        code_verifier: page.verifier,
        resource: `${site}/mcp`,
      }),
    })
  ).json();
  assert.ok(tokens.access_token && tokens.refresh_token, JSON.stringify(Object.keys(tokens)));
  return tokens.access_token;
}

export async function rpc(site, token, method, params = {}) {
  const response = await fetch(`${site}/mcp`, {
    method: 'POST',
    headers: {
      ...(token && { Authorization: `Bearer ${token}` }),
      'Content-Type': 'application/json',
      Accept: 'application/json, text/event-stream',
      ...(method !== 'initialize' && { 'MCP-Protocol-Version': '2025-06-18' }),
    },
    body: JSON.stringify({ jsonrpc: '2.0', id: 1, method, params }),
  });
  const text = await response.text();
  if (!response.ok) return { status: response.status, headers: response.headers };
  return JSON.parse(text.startsWith('{') ? text : /^data: (\{.*)$/m.exec(text)[1]);
}

export const callTool = async (site, token, name, args = {}) => (await rpc(site, token, 'tools/call', { name, arguments: args })).result;

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const site = process.env.RELAY ?? 'http://localhost:8787';
  const saved = new URL('../.wrangler/fake-claude-token', import.meta.url);
  const [command, argument] = process.argv.slice(2);
  if (command === 'link') {
    mkdirSync(new URL('.', saved), { recursive: true });
    writeFileSync(saved, await link(site, argument));
    console.log('Linked');
  } else {
    const started = Date.now();
    const result = await callTool(site, readFileSync(saved, 'utf8'), command, JSON.parse(argument ?? '{}'));
    console.log(`${result.isError ? 'Error' : 'OK'} in ${Date.now() - started} ms\n${result.content[0].text}`);
  }
}
