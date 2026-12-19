# Phocus: focus app with network-level blocking (Android)

EE-353 Computer Networks project. Phocus helps you stay focused: during a focus session it blocks or slows
down distracting apps and websites. App control uses Android's Accessibility service; the networking part is a
local VPN (no server, nothing leaves the phone except normal DNS forwarding) with three filter engines that are
compared experimentally.

## Using the app
1. **Apps tab**: tap an app and choose *Cooldown* (a countdown screen with a prompt before it opens) or *Blocked*
   (blocked screen, plus its network domains are blocked).
2. **Settings tab**: grant *Accessibility* (to detect the open app; the app shows a disclosure first) and *Notification
   access* (to silence notifications). Choose the cooldown length, the grace period, and the **network engine**.
3. **Home tab**: *Start focus*, pick a duration, accept the VPN prompt. *End focus* stops everything.
4. **Settings > Blocked websites**: websites blocked for every app and browser during focus.
5. **Activity tab**: live network numbers and events, export the log as CSV.

Set Private DNS to Off and turn Chrome Secure DNS off while testing the network filter.

## Network engines (Settings > Network protection)
| Engine | What it does | Addresses the limitation |
|---|---|---|
| **Basic** (`baseline_dns`) | Only DNS to the app's fake DNS server is seen. Blocked names get a sinkhole answer. | (reference) |
| **Enhanced** (`resolver_intercept`) | Also routes 8 public resolver IPs into the tunnel: DNS sent to them is filtered, DoH/DoT packets to them are dropped, DoH host names are sinkholed. | Apps with a hard-coded resolver or DoH |
| **Maximum** (`full_ip_guided`) | Also learns the real IPv4 addresses of blocked domains, routes them into the tunnel and drops their packets (the tunnel is rebuilt when new IPs are learned). | Cached IPs, long-lived connections, fallback IPs |

Domains on shared hosting (Google front-ends, CDNs) are blocked by DNS only; their IPs are never dropped.

## Code map
| Path | Purpose |
|---|---|
| `ui/` | Home, Apps, Activity, Settings tabs; permission helper |
| `focus/PhocusAccessibilityService.kt` | Foreground-app detection and the block / cooldown screen (overlay) |
| `focus/PhocusNotificationListener.kt` | Silences notifications of restricted apps |
| `vpn/DnsVpnService.kt` | VPN per engine, packet loop, DNS handling, dropping, IP learning, tunnel rebuild |
| `vpn/PacketUtils.kt`, `dns/*` | Packet and DNS parsing/building, blocklist rule, resolver lists |
| `data/*` | Focus state, per-app policies, blocklists, stats, logging, learned IPs |
| `ExperimentRunner.kt`, `ExperimentActivity.kt` | Automated experiment (Settings > Experiments) |
| `tools/analyze_experiment.py`, `tools/analyze_log.py` | Tables and graphs from the exported CSV files |

## Build and run
Open the folder in Android Studio, let Gradle sync, connect the phone (USB debugging), press Run.

## Experiment (results for the report)
1. Focus OFF: Settings > Experiments > **Capture real IPs** (once).
2. For each of: focus off (`no_filter`), then each engine: choose the engine in Settings, Home > Start focus
   (*Until I stop it*; wait 20 s for Maximum), Settings > Experiments > **Run experiment**.
3. **Export results**, then `python tools/analyze_experiment.py phocus_experiment_results.csv`.
Scenarios: S1 phone DNS + connect, S2 query 8.8.8.8 directly + connect, S3 connect to a saved IP with no DNS.
Controls: 10 ordinary sites (false positives). Overhead: 15 uncached lookups through the phone DNS and 15 direct to 8.8.8.8.

## Known limitations
- IPv4 only; DNS over TCP not handled.
- IP blocking works per learned address; unknown shared addresses could cause false positives (measured by the controls).
- Strict Private DNS / custom Chrome Secure DNS stop working in Enhanced/Maximum by design.
- SNI inspection was not implemented (it needs a user-space TCP stack).
- Play Store release needs a policy review of the VpnService and Accessibility declarations (see the report).
