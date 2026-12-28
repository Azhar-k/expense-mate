import { AuthorizationError, CimdFetchError, type ConsentDescription, type OAuthHelpers } from '@cloudflare/workers-oauth-provider';
import { log } from './log';

type PageEnv = Env & { OAUTH_PROVIDER: OAuthHelpers };

/** The page Claude opens to connect: it asks for the code shown on the phone. */
export async function linkPage(request: Request, env: PageEnv): Promise<Response> {
  try {
    return request.method === 'POST' ? await submit(request, env) : await show(request, env);
  } catch (error) {
    if (error instanceof AuthorizationError && error.redirectTo) {
      return Response.redirect(error.redirectTo, 302);
    }
    if (error instanceof AuthorizationError || error instanceof CimdFetchError) {
      return message('This page has expired or was opened incorrectly. Go back to Claude and connect again.');
    }
    throw error;
  }
}

async function show(request: Request, env: PageEnv): Promise<Response> {
  const authorization = await env.OAUTH_PROVIDER.parseAuthRequest(request);
  const details = await env.OAUTH_PROVIDER.describeConsent(authorization);
  const consent = await env.OAUTH_PROVIDER.beginConsent(authorization);
  consent.headers.set('Content-Type', 'text/html; charset=utf-8');
  return new Response(page(details, consent.handle), { headers: consent.headers });
}

async function submit(request: Request, env: PageEnv): Promise<Response> {
  const form = await request.formData();
  const handle = String(form.get('handle'));
  if (form.get('decision') !== 'approve') {
    const denied = await env.OAUTH_PROVIDER.denyConsent(request, handle);
    return new Response(null, { status: 302, headers: denied.headers });
  }
  const { success } = await env.CODE_TRIES.limit({ key: request.headers.get('CF-Connecting-IP') ?? 'local' });
  if (!success) {
    return message('Too many tries. Wait a minute, then connect again from Claude.', 429);
  }
  // Before the code, so a forged form can't use one up
  const approved = await env.OAUTH_PROVIDER.approveConsent(request, handle);
  const phone = await env.LINK_CODES.getByName('all').use(String(form.get('code') ?? ''));
  if (!phone) {
    log('wrong_code');
    return message('That code is wrong or has expired. Get a new one in Expense Mate, then connect again from Claude.');
  }
  const { redirectTo } = await env.OAUTH_PROVIDER.completeAuthorization({
    request: approved.request,
    userId: phone,
    metadata: {},
    scope: approved.request.scope,
    props: { phone },
  });
  log('linked', { phone });
  approved.headers.set('Location', redirectTo);
  return new Response(null, { status: 302, headers: approved.headers });
}

const escape = (value: string) => value.replace(/[&<>"']/g, (letter) => `&#${letter.charCodeAt(0)};`);

const STYLE = `<meta name="viewport" content="width=device-width, initial-scale=1"><style>
:root { color-scheme: light dark }
body { font: 16px/1.5 system-ui, sans-serif; max-width: 26rem; margin: 3rem auto; padding: 0 1.25rem }
input { font: 1.5rem ui-monospace, monospace; letter-spacing: .15em; text-transform: uppercase; width: 100%; box-sizing: border-box; padding: .5rem }
button { font: inherit; padding: .6rem 1.2rem; margin: 1rem .5rem 0 0 }
</style>`;

function page(details: ConsentDescription, handle: string): string {
  const name = escape(details.clientName);
  const origin = details.clientDomain
    ? `Published by <strong>${escape(details.clientDomain)}</strong>.`
    : 'This app registered itself, so its name is not verified.';
  return `<!doctype html><html lang="en"><meta charset="utf-8"><title>Link Expense Mate</title>${STYLE}
<h1>Link Expense Mate to ${name}</h1>
<p>${name} will be able to read your transactions and totals, and add transactions. It never sees the text of your bank messages.</p>
<p>${origin} Access goes to <strong>${escape(details.redirectHost)}</strong>.</p>
${details.redirectIsLoopback ? '<p><strong>This gives access to an app on your computer.</strong> Continue only if you just started this from it.</p>' : ''}
<form method="post">
<input type="hidden" name="handle" value="${escape(handle)}">
<label>Code shown in Expense Mate<br><input name="code" autocomplete="off" autocapitalize="characters" spellcheck="false" maxlength="12" autofocus></label>
<button name="decision" value="approve">Link</button><button name="decision" value="deny">Cancel</button>
</form></html>`;
}

function message(text: string, status = 400): Response {
  return new Response(`<!doctype html><html lang="en"><meta charset="utf-8"><title>Expense Mate</title>${STYLE}<p>${escape(text)}</p></html>`, {
    status,
    headers: { 'Content-Type': 'text/html; charset=utf-8', 'Content-Security-Policy': "frame-ancestors 'none'" },
  });
}
