import { DurableObject } from 'cloudflare:workers';

// Nothing that reads as something else: no 0 or O, 1, I or L, U or V
const ALPHABET = '23456789ABCDEFGHJKMNPQRSTWXYZ';
const LENGTH = 8;
const LIFETIME_MS = 5 * 60 * 1000;
/** Wrong codes everybody together may try in a minute, on top of the limit per address. */
const MOST_WRONG = 60;

/** The one-time codes shown on phones. One object holds them all, so a code is only ever used once. */
export class LinkCodes extends DurableObject<Env> {
  private wrong: number[] = [];

  /** A new code for the phone, in place of any it had. */
  async create(phone: string): Promise<{ code: string; expiresInSeconds: number }> {
    await this.dropFor(phone);
    const code = Array.from({ length: LENGTH }, randomLetter).join('');
    await this.ctx.storage.put(code, { phone, expiresAt: Date.now() + LIFETIME_MS });
    await this.ctx.storage.setAlarm(Date.now() + LIFETIME_MS + 1000);
    return { code, expiresInSeconds: LIFETIME_MS / 1000 };
  }

  /** The phone the code was shown on, or null. The code stops working. */
  async use(typed: string): Promise<string | null> {
    const now = Date.now();
    this.wrong = this.wrong.filter((at) => at > now - 60_000);
    if (this.wrong.length >= MOST_WRONG) {
      return null;
    }
    const code = typed.toUpperCase().replace(/[^A-Z0-9]/g, '');
    const entry = code.length === LENGTH ? await this.ctx.storage.get<Entry>(code) : undefined;
    if (!entry || entry.expiresAt <= now) {
      this.wrong.push(now);
      return null;
    }
    await this.ctx.storage.delete(code);
    return entry.phone;
  }

  async dropFor(phone: string): Promise<void> {
    for (const [code, entry] of await this.ctx.storage.list<Entry>()) {
      if (entry.phone === phone) {
        await this.ctx.storage.delete(code);
      }
    }
  }

  async alarm(): Promise<void> {
    let next = Infinity;
    for (const [code, entry] of await this.ctx.storage.list<Entry>()) {
      if (entry.expiresAt <= Date.now()) {
        await this.ctx.storage.delete(code);
      } else {
        next = Math.min(next, entry.expiresAt);
      }
    }
    if (next < Infinity) {
      await this.ctx.storage.setAlarm(next + 1000);
    }
  }
}

interface Entry {
  phone: string;
  expiresAt: number;
}

function randomLetter(): string {
  const byte = new Uint8Array(1);
  // Bytes past the last full set of letters would make some letters likelier than others
  do {
    crypto.getRandomValues(byte);
  } while (byte[0] >= 256 - (256 % ALPHABET.length));
  return ALPHABET[byte[0] % ALPHABET.length];
}
