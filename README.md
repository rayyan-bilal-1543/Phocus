# Phocus (Stage 2 baseline): DNS filtering VPN for Android

EE-353 Computer Networks project. Stage 2 contains the **baseline**: a local VPN that
intercepts DNS lookups on the phone and sinkholes (blocks) domains on a blocklist.
Nothing leaves the phone except normal DNS forwarding to the upstream resolver.

## How it works
1. `DnsVpnService` creates a VPN whose only route is a fake DNS server (10.111.222.2),
   so only DNS packets enter the tunnel; all other traffic is untouched.
2. Each UDP/53 query is parsed (`DnsMessage`). If the name matches the blocklist
   (`DomainFilter`, suffix match on label boundaries) the app answers 0.0.0.0 / ::.
   Otherwise the query is forwarded to 8.8.8.8 over a protected socket and the reply is relayed.
3. Every decision and its latency is stored in `QueryLog` (screen + `dns_log.csv`).

## Files
| Path | Purpose |
|---|---|
| `vpn/DnsVpnService.kt` | VPN setup, packet loop, forwarding |
| `vpn/PacketUtils.kt` | IPv4/UDP parsing and building, checksum |
| `dns/DnsMessage.kt` | DNS question parsing, sinkhole reply |
| `dns/DomainFilter.kt` | **Baseline blocking rule** (Stage 3 improvement goes next to it) |
| `data/BlocklistStore.kt` | Saved blocklist |
| `data/QueryLog.kt` | Counters, recent queries, CSV log |
| `MainActivity.kt` | UI |
| `tools/analyze_log.py` | Summary table + graphs from the exported CSV |

## Build and run
1. Install Android Studio and open this folder (File > Open). Accept SDK/Gradle downloads (needs internet).
2. On the phone: Settings > About phone > tap Build number 7 times, then enable Developer options > USB debugging.
3. Connect by USB, choose the phone in the device list, press Run.
4. Tap **Start filter** and accept the Android VPN prompt (the key icon appears in the status bar).

If Gradle sync complains about the wrapper: create a new "Empty Views Activity" project
(package `com.focusnet.app`, min SDK 26, Kotlin), then copy `app/src/main/*` and
`app/build.gradle.kts` from this project over it.

## Before testing
- Settings > Network > Private DNS: **Off** (or Automatic). Chrome: turn off Secure DNS.
  Otherwise those lookups bypass the filter (this is a baseline limitation you will test later).
- Tecno/HiOS: Settings > Apps > Phocus > Battery > No restrictions, and lock the app in Recents,
  or the system may kill the VPN in the background.
- The first lookups after starting can be slow while Android decides how to use the new DNS server.

## Stage 2 tests to run and save
1. Open instagram.com / tiktok.com in a browser and in their apps: expect BLOCKED entries and failure to load.
2. Open 10 normal sites (control list): expect ALLOWED and normal loading (check false positives).
3. Browse for a few minutes, then **Export CSV** and run `python tools/analyze_log.py dns_log.csv`.
4. Use the figures and the summary table in your milestone report. Take screenshots of the app too.

## Known baseline limitations (document these)
DNS over TCP, DNS-over-HTTPS/TLS, apps with their own resolvers, hard-coded IPs, and IPv6-only
DNS are not seen by this filter. These are what the Stage 3 improvement targets.
