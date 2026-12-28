import type { OAuthHelpers } from '@cloudflare/workers-oauth-provider';
import * as z from 'zod';
import { log } from './log';

/** Claude takes about 150,000 characters; the app sends far less. */
const MOST_CHARACTERS = 140_000;

const pushToken = z.object({ token: z.string().min(1).max(4096) });
const decision = z.object({ id: z.uuid(), allow: z.boolean() });
const result = z.object({ id: z.uuid(), ok: z.boolean(), body: z.record(z.string(), z.unknown()) });

/** What the app calls. Everything but registering needs the secret that registering gave out. */
export async function phoneApi(request: Request, env: Env & { OAUTH_PROVIDER: OAuthHelpers }): Promise<Response> {
  const route = `${request.method} ${new URL(request.url).pathname}`;
  if (route === 'POST /phone/register') {
    const { success } = await env.NEW_PHONES.limit({ key: request.headers.get('CF-Connecting-IP') ?? 'local' });
    if (!success) {
      return problem(429);
    }
    const phone = crypto.randomUUID();
    const secret = [...crypto.getRandomValues(new Uint8Array(32))].map((b) => b.toString(16).padStart(2, '0')).join('');
    await env.PHONES.getByName(phone).register(await sha256(secret));
    log('registered', { phone });
    return Response.json({ credential: `${phone}.${secret}` });
  }

  const [, id, secret] = /^Bearer ([0-9a-f-]{36})\.([0-9a-f]{64})$/.exec(request.headers.get('Authorization') ?? '') ?? [];
  if (!id) {
    return problem(401);
  }
  const phone = env.PHONES.getByName(id);
  if (!(await phone.isSecret(await sha256(secret)))) {
    return problem(401);
  }

  switch (route) {
    case 'POST /phone/link-code':
      return Response.json(await env.LINK_CODES.getByName('all').create(id));
    case 'GET /phone/link-request':
      return Response.json({ request: await phone.linkToDecide() });
    case 'POST /phone/link-request': {
      const body = await read(request, decision);
      if (!body) {
        return problem(400);
      }
      return (await phone.decideLink(body.id, body.allow)) ? new Response(null, { status: 204 }) : problem(410);
    }
    case 'POST /phone/claim':
      return Response.json({ request: await phone.claim() });
    case 'PUT /phone/push-token': {
      const body = await read(request, pushToken);
      if (!body) {
        return problem(400);
      }
      await phone.setPushToken(body.token);
      return new Response(null, { status: 204 });
    }
    case 'POST /phone/result': {
      const body = await read(request, result);
      if (!body) {
        return problem(400);
      }
      // 410: the wait is over, and Claude was told the outcome is unknown
      return (await phone.answer(body.id, body.ok, body.body)) ? new Response(null, { status: 204 }) : problem(410);
    }
    case 'DELETE /phone': {
      await env.LINK_CODES.getByName('all').dropFor(id);
      let cursor: string | undefined;
      do {
        const grants = await env.OAUTH_PROVIDER.listUserGrants(id, { cursor });
        await Promise.all(grants.items.map((grant) => env.OAUTH_PROVIDER.revokeGrant(grant.id, id)));
        cursor = grants.cursor;
      } while (cursor);
      // Last, so a failure above leaves a phone that can try again
      await phone.forget();
      log('unlinked', { phone: id });
      return new Response(null, { status: 204 });
    }
    default:
      return problem(404);
  }
}

async function read<T>(request: Request, schema: z.ZodType<T>): Promise<T | null> {
  if (Number(request.headers.get('Content-Length') ?? 0) > MOST_CHARACTERS * 4) {
    return null;
  }
  const text = await request.text();
  if (text.length > MOST_CHARACTERS) {
    return null;
  }
  try {
    return schema.safeParse(JSON.parse(text)).data ?? null;
  } catch {
    return null;
  }
}

function problem(status: number): Response {
  return Response.json({ error: status }, { status });
}

async function sha256(text: string): Promise<string> {
  const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(text));
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, '0')).join('');
}
