import { OAuthProvider, type OAuthHelpers } from '@cloudflare/workers-oauth-provider';
import { env as settings } from 'cloudflare:workers';
import { linkPage, waitPage } from './link-page';
import { phoneApi } from './phone-api';
import { mcpHandler } from './tools';

export { LinkCodes } from './link-codes';
export { Phone } from './phone';

const site = settings.PUBLIC_URL;

export default new OAuthProvider<Env>({
  apiRoute: '/mcp',
  apiHandler: {
    fetch(request: Request, env: Env, ctx: ExecutionContext) {
      const { phone } = (ctx as ExecutionContext & { props: { phone: string } }).props;
      return mcpHandler((tool, args) => env.PHONES.getByName(phone).ask(tool, args)).fetch(request);
    },
  },
  defaultHandler: {
    async fetch(request: Request, env: Env) {
      const { pathname } = new URL(request.url);
      const withHelpers = env as Env & { OAUTH_PROVIDER: OAuthHelpers };
      if (pathname === '/authorize') {
        return linkPage(request, withHelpers);
      }
      if (pathname === '/authorize/wait') {
        return waitPage(request, withHelpers);
      }
      if (pathname === '/phone' || pathname.startsWith('/phone/')) {
        return phoneApi(request, withHelpers);
      }
      return new Response('Expense Mate relay', { status: pathname === '/' ? 200 : 404 });
    },
  },
  authorizeEndpoint: '/authorize',
  tokenEndpoint: '/oauth/token',
  clientRegistrationEndpoint: '/oauth/register',
  clientIdMetadataDocumentEnabled: true,
  scopesSupported: ['expenses', 'offline_access'],
  requiredScopes: ['expenses'],
  resourceMetadata: { resource: `${site}/mcp`, authorization_servers: [site] },
});
