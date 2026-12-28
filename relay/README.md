# Expense Mate relay

Lets Claude reach Expense Mate on a phone. It is an MCP server that wakes the phone, hands it the request, and passes
the answer back. It stores a phone's id, a hash of its secret and its push token, plus Claude's sign-in records.
A link
waiting for approval is kept for five minutes at most. Requests and results are only ever in memory. The design is in [the plan](../docs/ASSISTANT_RELAY_PLAN.md).

This is phase 1: the app's side is in debug builds only.

| File | What it does |
|---|---|
| `src/tools.ts` | The tools Claude sees. Keep in step with `AssistantTools.java` |
| `src/phone.ts` | One phone's waiting requests |
| `src/phone-api.ts` | What the app calls |
| `src/link-page.ts`, `src/link-codes.ts` | Linking Claude to a phone: a one-time code, then approval on the phone |
| `src/push.ts` | Waking the phone through Firebase |

## Run it here

Needs Node.js 24 or newer.

```bash
npm install
cp .dev.vars.example .dev.vars
npm run types && npm run check
npm test        # plays both Claude and the phone, about 10 seconds
npm run dev     # http://localhost:8787
```

Try the emulator without Claude or Firebase: install the debug app, open **Claude access (test)**, enter
`http://10.0.2.2:8787`, and get a code. Then:

```bash
node test/fake-claude.mjs link "ABCD EFGH"   # then allow it in the app
node test/fake-claude.mjs get_spending_summary &
adb -s emulator-5554 shell am broadcast -n com.example.expensemate/.assistant.WakeReceiver
```

The broadcast stands in for the push. **Check for requests now** in the app does the same.

## Set it up for a real phone

1. **Firebase.** Create a project and add an Android app with the package `com.example.expensemate`. Save its
   `google-services.json` as `app/google-services.json`. Under Project settings > Service accounts, generate a private
   key and keep the file outside this repository.
2. **Cloudflare.** Run `npx wrangler login`. Set `PUBLIC_URL` in `wrangler.jsonc` to
   `https://expense-mate-relay.<your-subdomain>.workers.dev`, with no slash at the end.
3. **Deploy.** Run `npm run deploy` and check it with `npm run live -- <address>`. Then run `npx wrangler secret put FCM_SERVICE_ACCOUNT` and paste the whole key file.
4. **App.** Optionally add `relay.url=https://...` to `local.properties` to fill in the address. Build the debug app
   and install it on the phone.
5. **Link.** Open **Claude access (test)** and get a code. In Claude, add a custom connector with the address shown,
   and enter the code on the page that opens. Go back to the app and allow the link if both show the same number.

`google-services.json`, `.dev.vars` and `local.properties` are ignored by git. Keep the private key out too.

## Phase 1 test

From Claude on the phone, with Expense Mate in the background, make 20 calls. `npx wrangler tail` shows the time and
outcome of each. Repeat on mobile data, with battery saver on, and after swiping the app away. The plan says what
counts as good enough.

## Not done yet

- Encrypting the relay credential on the phone. For now it is in the app's private storage
- A place in Settings, and unlinking as part of Delete all data. Turn access off first; otherwise the relay keeps the
  phone's record, though nothing can answer for it
