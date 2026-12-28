interface ServiceAccount {
  project_id: string;
  client_email: string;
  private_key: string;
}

let access: { token: string; expiresAt: number; account: string } | undefined;

/** Tells the phone that something is waiting. The message says nothing about what. */
export async function sendWakeUp(serviceAccount: string, pushToken: string): Promise<void> {
  const account = JSON.parse(serviceAccount) as ServiceAccount;
  const response = await fetch(`https://fcm.googleapis.com/v1/projects/${account.project_id}/messages:send`, {
    method: 'POST',
    headers: { Authorization: `Bearer ${await accessToken(account)}`, 'Content-Type': 'application/json' },
    body: JSON.stringify({
      message: { token: pushToken, data: { type: 'request' }, android: { priority: 'HIGH', ttl: '30s' } },
    }),
  });
  if (!response.ok) {
    await response.body?.cancel();
    throw new Error(`fcm_${response.status}`);
  }
}

async function accessToken(account: ServiceAccount): Promise<string> {
  const now = Math.floor(Date.now() / 1000);
  if (access && access.account === account.client_email && access.expiresAt > now + 60) {
    return access.token;
  }
  const claims = {
    iss: account.client_email,
    scope: 'https://www.googleapis.com/auth/firebase.messaging',
    aud: 'https://oauth2.googleapis.com/token',
    iat: now,
    exp: now + 3600,
  };
  const unsigned = `${encode(JSON.stringify({ alg: 'RS256', typ: 'JWT' }))}.${encode(JSON.stringify(claims))}`;
  const pem = account.private_key.replace(/-----[^-]+-----|\s/g, '');
  const key = await crypto.subtle.importKey(
    'pkcs8',
    Uint8Array.from(atob(pem), (letter) => letter.charCodeAt(0)),
    { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' },
    false,
    ['sign'],
  );
  const signature = await crypto.subtle.sign('RSASSA-PKCS1-v1_5', key, new TextEncoder().encode(unsigned));
  const response = await fetch('https://oauth2.googleapis.com/token', {
    method: 'POST',
    body: new URLSearchParams({
      grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer',
      assertion: `${unsigned}.${encode(String.fromCharCode(...new Uint8Array(signature)))}`,
    }),
  });
  if (!response.ok) {
    await response.body?.cancel();
    throw new Error(`google_sign_in_${response.status}`);
  }
  const { access_token, expires_in } = (await response.json()) as { access_token: string; expires_in: number };
  access = { token: access_token, expiresAt: now + expires_in, account: account.client_email };
  return access_token;
}

function encode(binary: string): string {
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}
