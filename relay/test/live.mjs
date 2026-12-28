// Checks a deployed relay with a made-up phone and made-up answers, then unlinks the phone:
//   npm run live -- https://expense-mate-relay.<your-subdomain>.workers.dev
import assert from 'node:assert/strict';
import * as claude from './fake-claude.mjs';

const CALLS = 5;
const site = process.argv[2];
const { credential } = await (await fetch(`${site}/phone/register`, { method: 'POST' })).json();
const phone = (method, path, body) =>
  fetch(`${site}/phone${path}`, {
    method,
    headers: { Authorization: `Bearer ${credential}` },
    body: body && JSON.stringify(body),
  });

let token;
try {
  token = await claude.link(site, (await (await phone('POST', '/link-code')).json()).code);
  console.log('Linked');
  for (let i = 0; i < CALLS; i++) {
    const started = Date.now();
    const reply = claude.callTool(site, token, 'list_transactions', { limit: 1 });
    let request;
    while (!request && Date.now() - started < 9000) {
      ({ request } = await (await phone('POST', '/claim')).json());
    }
    assert.ok(request, 'the request reaches the phone');
    // With Firebase set up, the made-up phone has no push token, so the relay may already have given up on it
    await phone('POST', '/result', { id: request.id, ok: true, body: { made_up: i } });
    const result = await reply;
    assert.ok(!result.isError, result.content[0].text);
    assert.deepEqual(JSON.parse(result.content[0].text), { made_up: i });
    console.log(`Call ${i + 1}: ${Date.now() - started} ms`);
  }
} finally {
  const status = (await phone('DELETE', '')).status;
  console.log(`Unlinked (${status})`);
}
// The token store can take a minute to catch up everywhere, but the phone's own record is gone at once
const { status, result } = await claude.rpc(site, token, 'tools/call', { name: 'list_transactions', arguments: {} });
assert.ok(status === 401 || (result.isError && /no longer linked/.test(result.content[0].text)));
console.log(`Access ended with it (${status ?? 'refused by the phone record'})`);
