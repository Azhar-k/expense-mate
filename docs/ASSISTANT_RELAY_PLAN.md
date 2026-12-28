# Plan: manage Expense Mate from Claude through a relay

Status: phase 1 is built and works on an emulator with a stand-in for Claude and for the push. It still has to be
tried with real pushes, Claude and a phone; see [the relay](../relay/README.md). Written 2026-12-28.

## Goal

A user with Claude on their phone can ask it to read and record things in Expense Mate. The data stays in the
app's database on the phone. A small server passes requests through and stores no financial data.

Not in this plan: syncing between devices, using it while the phone is off, or an assistant inside the app.

## How a request travels

```
Claude app -> Anthropic cloud -> Relay (MCP server) -> push "request waiting" -> Expense Mate
                                      ^                                              |
                                      |------ app fetches request, posts result -----|
```

1. Claude calls a tool. The relay checks its access token and finds the linked phone.
2. The relay holds the request in memory and sends a high-priority push containing only a request id.
3. The app starts an expedited WorkManager job, fetches the request over HTTPS, runs it through `Services`,
   and posts the result.
4. The relay returns the result to Claude and forgets both.

No socket stays open, so an idle phone uses no extra battery.

**Privacy limit to be honest about:** requests and results are encrypted in transit but not end to end. The
relay sees them in memory while passing them on, and Anthropic receives them.

## Decisions

| Topic | Choice | Why |
|---|---|---|
| Hosting | Cloudflare Worker plus one Durable Object per phone | Has a free plan; the object can hold a request while the phone answers |
| Sign-in | OAuth, with Cloudflare's `workers-oauth-provider` | Claude supports OAuth; avoids writing our own |
| User accounts | None; the user links a phone with a code | No email or password to store |
| Wake-up | Firebase Cloud Messaging | The standard way to wake an Android app |
| Code location | `relay/` in this repository, outside the Gradle build | Tool definitions change together with the app |

## Rules that must hold

1. **Off by default.** The user turns it on in Settings after a clear explanation.
2. **No message text leaves the phone.** `SmsTransactionHandler` stores the full SMS as a captured transaction's
   *description*, so leaving out `smsBody` is not enough. Tools never return `smsBody`, `smsSender`, or any
   dedup, match, reference or card key, and they return a description only for transactions entered by hand.
   Account numbers are left out too.
3. **Each request runs at most once.** The phone claims a request id before running it, and an expired request
   cannot be claimed. If a write was claimed but no result came back, Claude is told the outcome is unknown and
   to check the list before trying again.
4. **Every write is labelled.** Change history shows it came from the assistant.
5. **The user can see it.** Each request shows a notification, such as "Claude added ₹450 to Food". Firebase can
   lower the priority of pushes that show nothing, so this also keeps wake-ups fast. Turning on the feature
   therefore requires notification permission.
6. **The phone has the final say.** It checks every request itself and does not trust the relay to have done so.
7. **Logs hold no content.** The relay logs ids, timings and error codes only.

## Linking a phone

1. In Settings > Claude access, the user turns it on. The app registers with the relay and receives a device
   secret, kept encrypted with an Android Keystore key.
2. The app shows the connector URL and a one-time code (8 characters, valid for 5 minutes).
3. The user adds the URL as a custom connector in Claude. The relay's sign-in page asks for the code.
4. The app asks "Link Claude to this phone?" and access is granted only after the user approves it there.
5. Unlink, in the same screen, revokes the tokens and deletes the device record.

Limit code attempts per code and per IP address. The approval step guards against a guessed code.

## Tools

| Tool | Phase | Notes |
|---|---|---|
| `list_transactions` | 1 | Date range, search, category, account; at most 50 rows per page |
| `get_spending_summary` | 1 | Totals and category breakdown, one currency at a time |
| `add_transaction` | 1 | Amount, type, date, category, counterparty, note |
| `list_accounts`, `list_categories`, `list_budgets`, `list_bills` | 3 | Read only |
| `update_transaction`, `set_category`, `add_transfer` | 3 | By transaction id |
| `mark_bill_paid` | 3 | Records it only; the app never moves money |
| `delete_transaction` | 3 | Needs a tap on the phone's notification |

Never offered: restore, delete all data, backup, message patterns, app lock and Claude access settings.

Read and write tools are annotated as such so Claude can ask for approval appropriately.

## App changes

- **`Origin.ASSISTANT`**, plus its label in `AuditText`. The column is text, so no migration is needed.
- **Passing the origin.** `Writer` currently assumes `USER`. Give it a default origin, and have `AppServices`
  build a second `LocalServices` for the assistant over the *same* stores and executor, so writes stay in one queue.
- **`assistant/AssistantTools`** turns a tool name and JSON into service calls. It depends only on `Services`,
  which satisfies `DataAccessRulesTest`.
- **Validation.** `TransactionService.add` does not check its input because the form does. The tool must check a
  positive amount, a known type, and that the category exists and fits the type. Unknown names return the valid
  choices, so Claude can correct itself.
- **One-time reads.** Most reads return `LiveData`. A small helper observes on the main thread, takes the first
  value, then stops observing, with a timeout.
- **`service/AssistantPushService`** and **`AssistantWorker`** receive the push and do the work.
- **Settings screen** for on/off, linking, last used and unlink. "Delete all data" also unlinks.
- **App lock.** Requests work while the app is locked, and the settings screen says so. An "ask me each time"
  option can follow if wanted.

## Phases

### Phase 1: prove it works
A relay on a free `workers.dev` address with OAuth and one-time link codes, the three phase 1 tools, and push delivery
in a debug build.

Continue only if, from Claude on a real phone:
- at least 19 of 20 calls succeed with Expense Mate in the background
- most replies arrive within 5 seconds, and none takes over 30
- results are acceptable on mobile data, with battery saver on, and after the app is swiped away
- a deliberately timed-out write is never recorded twice

If wake-ups are unreliable, stop here and reconsider the full backend.

### Phase 2: make it safe to use
Real linking, approval and unlinking; the settings screen; notifications; change-history label; rate limits.

### Phase 3: the rest of the tools
Including delete with confirmation on the phone.

### Phase 4: release
- Own domain, crash and uptime monitoring, and Play Integrity checks on registration
- Rewrite the privacy policy, which now says the app has no servers and sends nothing except backups
- Update Google Play's Data safety form, and review the SMS permission declaration
- Optionally, apply for Claude's connector directory

## Tests

- **App:** tool tests with the existing `TestServices`, covering validation, the assistant label and paging. One
  test captures a real-looking SMS and asserts that none of its text appears in any tool's output.
- **Relay:** expiry, single claim, a wrong device secret, revoked tokens, and one user never reaching another's phone.
- **End to end:** emulator with Google Play services first, then a real phone, since only that shows true wake-up
  behaviour.

## Risks

| Risk | Response |
|---|---|
| Some phone makers kill background apps | Test early in phase 1; explain the battery setting; give Claude a clear "phone did not answer" error |
| A force-stopped app receives no pushes | Cannot be fixed; the error asks the user to open the app |
| Text inside a transaction tries to instruct Claude | Leave out message text, mark results as data, confirm deletes on the phone |
| The relay is compromised | It stores no financial data, but an attacker could send requests to linked phones; hence phone-side checks, visible notifications and unlinking |
| Google Play objects to sharing data derived from SMS | Never send message text; get clear consent; review the policy before phase 4 |

## Limits checked

- Claude allows 240 seconds per tool call and connects to remote servers from mobile
  ([Claude docs](https://claude.com/docs/connectors/building.md)). The relay should give up after 30.
- Durable Objects' free plan allows 100,000 requests and 13,000 GB-s a day
  ([Cloudflare](https://developers.cloudflare.com/durable-objects/platform/pricing/)). At 128 MB and about 5 seconds
  a call, that is roughly 20,000 calls a day, before other limits.
- Firebase may deprioritize high-priority pushes that show no notification
  ([Firebase](https://firebase.google.com/docs/cloud-messaging/android-message-priority.md)).
- Google Play lists SMS-based money management as an allowed use, subject to review
  ([Google Play](https://support.google.com/googleplay/android-developer/answer/10208820?hl=en)).

Still to confirm in phase 1: that the OAuth library works with the authorization versions Claude supports, and
whether a connector can be added from Claude's mobile app or only on the web and desktop.

## What the owner needs to provide

- A Cloudflare account and a Firebase project (both have free plans)
- Node.js on the development computer, to build and deploy the relay; it was not found there
- A real Android phone for the phase 1 test
