# Networking and the offline queue

How Navic Wave talks to the music server, and how changes made offline reach it.
Read this before you change anything in `util/network`, `database/queue` or `domain/sync`.

## HTTP clients

`AppHttp` owns every HTTP client in the app. Do not create an `OkHttpClient` or a Ktor
`HttpClient` anywhere else: take one from `AppHttp`, so the user's settings always apply.

| Client | Use for | Proxy | Custom headers, "Ignore SSL", alternate addresses |
|---|---|---|---|
| `publicClient()` / `publicKtor()` | other services (ListenBrainz, image hosts) | yes | never |
| `serverClient()` / `serverKtor()` | the music server | yes | only for the server's own hosts |

- Ask for the client on each use, and do not keep it. A settings change makes a new one.
- `ServerAccount.hosts` lists the hosts the server-only settings cover. Custom headers can hold
  secrets, so they are added in a *network* interceptor, which also checks redirect targets.
- `buildKtorEngine` must set `preconfigured` directly on the engine config. Ktor reads it before
  it runs a `config { }` block; set inside that block, the client is silently ignored.

## Alternate addresses

`ServerRoute` rewrites a request for the main address to the first alternate that answers.

- The choice belongs to one network and one account. A change of either starts a new probe.
  With a VPN, Android reports the same network on Wi-Fi and on mobile data, so the connection
  type is part of the key.
- One probe runs at a time. All requests share it and wait at most 5 seconds.
- A found address is used for 5 minutes, "none found" for 30 seconds.
- An `IOException` on an alternate drops the choice. A cancelled request does not.
- The probe pings without credentials first, and then with them. The second ping must succeed,
  so another person's music server at the same private address is not used.

## Navidrome's own API

`NavidromeSession` is for features the Subsonic API does not have (ListenBrainz link, playlist
images). An OkHttp interceptor adds the login token, and an `Authenticator` signs in again once
after a 401.

- Redirects are off, because they could carry the token to another host.
- Plain http is allowed only on a direct connection to a local or private address.
- A request body must be repeatable (bytes, not a stream), or it cannot be sent again after a 401.

## The offline queue

Stars, ratings, playlist deletes and scrobbles go through a queue in its own database,
`queue.db`. `cache.db` can be rebuilt from the server at any time; the queue cannot, so
`QueueDatabase` has no destructive fallback. **Each schema change there needs a migration.**

```
user action ─► SyncManager.enqueueAction ─► queue.db ─► SyncActionWorker
                        │                                     │
                        ▼                                     ▼
                local write (cache.db)          SyncActionProcessor.drain ─► server
```

Rules that keep the user's changes safe:

1. **Queue first, then write locally.** A library pull that runs in between then still sees the change.
2. **Store server rows only inside `DbRepository.writeServerRows(readStart)`.** It writes the rows and
   lays the queued changes over them in one transaction. Take `readStart` *before* the request.
3. **One slot per item.** A new star replaces an older star or unstar of the same item (unique
   index on account, item and slot). Scrobbles have no slot and never replace each other.
4. **A sent change stays as "acknowledged"** until a full library pull that started later is stored.
   It covers only server data that was requested before the change was confirmed.
5. **Rows belong to one sign-in** (`SessionManager.accountId`). A logout deletes them. A sign-out
   forced by a changed password keeps them for the same user on the same host.

What `drain` does when a change cannot be sent:

| Result | Action |
|---|---|
| The server does not answer a ping | stop; nothing is counted |
| The server refuses it for good (not found, not allowed, bad request) | drop it and tell the user |
| Any other error | count an attempt, and go on with the next change |
| 10 attempts and 7 days old | drop it and tell the user |

The queue is sent after each change, after sign-in, at each library sync, and as soon as
`ReachabilityFlow` reports that the server answers again.

`SyncActionEntity` is the queue table of older versions. `SyncActionProcessor` moves its rows to
`queue.db` once and nothing writes to it. Remove it when no installs older than schema 28 are left.

## Tests

- `ServerRouteTest`: probe sharing, network change, time limit, expiry, eviction, host scoping.
- `SyncRulesTest`: rejected and given-up changes, slots, import of the old queue.
- `NetworkRulesTest`: address parsing and rewriting.

Not covered by unit tests, so check on a device: rate and star offline, restart the app, then go
online (also with a VPN such as Tailscale on), and see that the queue empties by itself.
