# Phocus: focus app with network-level blocking (Android)

EE-353 Computer Networks project. During a focus session Phocus locks or slows down distracting apps and
blocks distracting websites. The networking part is a local VPN (no server; nothing leaves the phone except
normal DNS forwarding) with three filter engines that are compared experimentally.

## Using the app
1. **Setup** (Home > Continue setup, or Settings > Permissions): *Usage access* and *Display over other apps*
   (needed to lock apps), *Notifications* (Android 13+), and *Keep running* (battery).
2. **Apps tab**: tap an app, choose *Cooldown* (countdown screen with a prompt) or *Blocked* (blocked screen,
   and its network domains are blocked too). Suggested apps are listed first.
3. **Home tab**: *Start focus session*, choose a duration, accept the VPN prompt. *End session* stops everything.
4. **Settings**: cooldown length, grace period, network engine, blocked websites, protected apps.
5. **Activity tab**: live network numbers and events, CSV export.

Set Private DNS to Off and turn Chrome Secure DNS off while testing the network filter.

## Banking apps stay untouched
- No Accessibility service is used. App detection uses Android's usage-events log (package name only).
- Banking, payment and wallet apps are detected automatically (and can be changed in Protected apps). They are
  never locked and are excluded from the VPN completely, so they see a normal network.
- Notification silencing is optional, off by default and needs notification access; some banking apps dislike it.

## Network engines
| Engine | What it does |
|---|---|
| **Basic** (`baseline_dns`) | Only DNS to the fake DNS server is seen; blocked names get a sinkhole answer. |
| **Enhanced** (`resolver_intercept`) | + routes 8 public resolver IPs into the tunnel: DNS sent to them is filtered, DoH/DoT is dropped, DoH hosts are sinkholed. |
| **Maximum** (`full_ip_guided`) | + learns the real IPs of blocked domains (from the phone's DNS, 8.8.8.8 and 1.1.1.1, sampled repeatedly), routes them into the tunnel and drops their packets. |

Allowed lookups go to the phone's own DNS servers (fast), with 8.8.8.8 only as a fallback.
Domains on shared hosting (Google front-ends, CDNs) are blocked by DNS only.

## Code map
| Path | Purpose |
|---|---|
| `ui/` | Home, Apps, Activity, Settings, Setup, Protected apps |
| `focus/FocusMonitorService.kt` | Foreground service: foreground-app detection (usage events), session expiry |
| `focus/OverlayController.kt` | Block and cooldown screens (overlay window) |
| `focus/PhocusNotificationListener.kt` | Optional notification silencing (component disabled by default) |
| `vpn/DnsVpnService.kt` | VPN per engine, packet loop, DNS handling, dropping, IP learning, tunnel rebuild |
| `vpn/PacketUtils.kt`, `dns/*` | Packet and DNS parsing, blocklist rule, resolver lists |
| `data/*` | Focus state, app policies, protected apps, blocklists, stats, logging |
| `ExperimentRunner.kt` | Automated experiment (Settings > Experiments) |
| `tools/*.py` | Tables and graphs from the exported CSV files |

## Experiment (results for the report)
1. Focus OFF: Settings > Experiments > **Capture real IPs** (once).
2. For no filter, then each engine: choose the engine in Settings, Home > Start focus session (Until I stop it;
   wait 20 s for Maximum), Settings > Experiments > **Run experiment**.
3. **Export results**, then `python tools/analyze_experiment.py phocus_experiment_results.csv`.

## Known limitations
IPv4 only; DNS over TCP not handled; strict Private DNS and custom Chrome Secure DNS stop working in
Enhanced/Maximum by design; SNI inspection was not implemented (needs a user-space TCP stack); a Play Store
release needs a policy review of the VpnService, usage-access and overlay declarations.
