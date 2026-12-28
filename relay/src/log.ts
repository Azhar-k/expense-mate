/** Ids, timings and codes only: nothing a person wrote, no amounts, no tokens and no link codes. */
export function log(event: string, details: { phone?: string; request?: string; tool?: string; ms?: number; code?: string } = {}) {
  console.log(JSON.stringify({ event, ...details }));
}
