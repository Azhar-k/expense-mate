import { DurableObject } from 'cloudflare:workers';
import type { AuthRequest } from '@cloudflare/workers-oauth-provider';
import { log } from './log';
import { sendWakeUp } from './push';

export interface PhoneRequest {
  id: string;
  tool: string;
  arguments: Record<string, unknown>;
  /** How long the phone has left to start. It must not start later. */
  expiresInMs: number;
}

export type Answer =
  | { kind: 'done'; ok: boolean; body: unknown }
  /** Nobody picked the request up, and now nobody can. */
  | { kind: 'not_started'; reason: 'unlinked' | 'no_answer' | 'push_failed' | 'busy' }
  /** The phone took the request and was not heard from again. */
  | { kind: 'unknown' };

/** Somebody typed this phone's code. They get in only once the user allows it on the phone. */
export interface LinkRequest {
  id: string;
  /** Shown in the browser and on the phone, so the user can tell their own request from someone else's. */
  number: string;
  app: string;
  host: string;
}

export type LinkOutcome =
  | { kind: 'waiting'; number: string }
  | { kind: 'allowed' | 'refused'; authorization: AuthRequest }
  | { kind: 'gone' };

interface StoredLink extends LinkRequest {
  authorization: AuthRequest;
  expiresAt: number;
  allowed?: boolean;
}

interface Waiting {
  tool: string;
  arguments: Record<string, unknown>;
  expiresAt: number;
  claimed: boolean;
  finish: (answer: Answer) => void;
}

const MOST_WAITING = 10;
const LINK_LIFETIME_MS = 5 * 60 * 1000;

/**
 * One linked phone. Requests wait in memory only, so nothing about anyone's money is stored. There is one of these
 * per phone, and taking a request and giving up on one each happen without a pause, so only one of them can win.
 */
export class Phone extends DurableObject<Env> {
  private waiting = new Map<string, Waiting>();

  async register(secretHash: string): Promise<void> {
    await this.ctx.storage.put('secretHash', secretHash);
  }

  async isSecret(secretHash: string): Promise<boolean> {
    const stored = await this.ctx.storage.get<string>('secretHash');
    if (!stored || stored.length !== secretHash.length) {
      return false;
    }
    const encoder = new TextEncoder();
    return crypto.subtle.timingSafeEqual(encoder.encode(stored), encoder.encode(secretHash));
  }

  async setPushToken(token: string): Promise<void> {
    await this.ctx.storage.put('pushToken', token);
  }

  async forget(): Promise<void> {
    for (const request of this.waiting.values()) {
      request.finish(request.claimed ? { kind: 'unknown' } : { kind: 'not_started', reason: 'unlinked' });
    }
    this.waiting.clear();
    await this.ctx.storage.deleteAll();
  }

  /** Asks the user to allow a link, in place of any earlier request. False when the phone is not registered. */
  async requestLink(link: LinkRequest, authorization: AuthRequest): Promise<boolean> {
    if (!(await this.ctx.storage.get('secretHash'))) {
      return false;
    }
    const expiresAt = Date.now() + LINK_LIFETIME_MS;
    await this.ctx.storage.put<StoredLink>('link', { ...link, authorization, expiresAt });
    await this.ctx.storage.setAlarm(expiresAt);
    return true;
  }

  /** What the user has to decide on, or null. */
  async linkToDecide(): Promise<LinkRequest | null> {
    const link = await this.currentLink();
    if (!link || link.allowed !== undefined) {
      return null;
    }
    return { id: link.id, number: link.number, app: link.app, host: link.host };
  }

  /** False when that request has expired, was replaced, or was decided before. */
  async decideLink(id: string, allowed: boolean): Promise<boolean> {
    const link = await this.currentLink();
    if (link?.id !== id || link.allowed !== undefined) {
      return false;
    }
    await this.ctx.storage.put<StoredLink>('link', { ...link, allowed });
    return true;
  }

  /** For the browser that is waiting. A decision is handed out once. */
  async linkOutcome(id: string): Promise<LinkOutcome> {
    const link = await this.currentLink();
    if (link?.id !== id) {
      return { kind: 'gone' };
    }
    if (link.allowed === undefined) {
      return { kind: 'waiting', number: link.number };
    }
    await this.ctx.storage.delete('link');
    return { kind: link.allowed ? 'allowed' : 'refused', authorization: link.authorization };
  }

  private async currentLink(): Promise<StoredLink | undefined> {
    const link = await this.ctx.storage.get<StoredLink>('link');
    return link && link.expiresAt > Date.now() ? link : undefined;
  }

  async alarm(): Promise<void> {
    if (!(await this.currentLink())) {
      await this.ctx.storage.delete('link');
    }
  }

  /** Wakes the phone and waits for its answer. */
  async ask(tool: string, args: Record<string, unknown>): Promise<Answer> {
    if (!(await this.ctx.storage.get('secretHash'))) {
      return { kind: 'not_started', reason: 'unlinked' };
    }
    if (this.waiting.size >= MOST_WAITING) {
      return { kind: 'not_started', reason: 'busy' };
    }
    const id = crypto.randomUUID();
    const started = Date.now();
    const timeout = Number(this.env.ANSWER_TIMEOUT_MS);
    const { promise, resolve } = Promise.withResolvers<Answer>();
    this.waiting.set(id, { tool, arguments: args, expiresAt: started + timeout, claimed: false, finish: resolve });
    const timer = setTimeout(() => {
      resolve(this.waiting.get(id)?.claimed ? { kind: 'unknown' } : { kind: 'not_started', reason: 'no_answer' });
    }, timeout);

    // Not awaited: a phone that is already awake can answer before the push service does
    this.wake().catch((error) => {
      log('push_failed', { request: id, code: error instanceof Error ? error.message : 'unknown' });
      if (this.waiting.get(id)?.claimed === false) {
        resolve({ kind: 'not_started', reason: 'push_failed' });
      }
    });

    const answer = await promise;
    clearTimeout(timer);
    this.waiting.delete(id);
    log('answered', {
      request: id,
      tool,
      ms: Date.now() - started,
      code: answer.kind === 'not_started' ? answer.reason : answer.kind,
    });
    return answer;
  }

  private async wake(): Promise<void> {
    const token = await this.ctx.storage.get<string>('pushToken');
    // The user can still open the app and check for requests
    if (!this.env.FCM_SERVICE_ACCOUNT || !token) {
      log('push_not_configured');
      return;
    }
    await sendWakeUp(this.env.FCM_SERVICE_ACCOUNT, token);
  }

  /** The oldest request nobody has taken. Each is handed out once, so a write can never run twice. */
  claim(): PhoneRequest | null {
    for (const [id, request] of this.waiting) {
      const expiresInMs = request.expiresAt - Date.now();
      if (!request.claimed && expiresInMs > 0) {
        request.claimed = true;
        return { id, tool: request.tool, arguments: request.arguments, expiresInMs };
      }
    }
    return null;
  }

  /** False when nobody is waiting for this any more. */
  answer(id: string, ok: boolean, body: unknown): boolean {
    const request = this.waiting.get(id);
    if (!request?.claimed) {
      return false;
    }
    request.finish({ kind: 'done', ok, body });
    return true;
  }
}
