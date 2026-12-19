"""
Analyse a filter log exported from the Phocus app (phocus_dns_log.csv).

Usage:
    python tools/analyze_log.py path/to/phocus_dns_log.csv

Prints a summary table and saves figures next to the CSV:
    fig_actions.png      - number of events per action (BLOCKED, ALLOWED, TIMEOUT, IP_DROP, DOH_DROP)
    fig_latency.png      - latency of blocked vs forwarded DNS queries
    fig_top_blocked.png  - most frequently sinkholed domains
    fig_top_dropped.png  - domains whose learned IPs were dropped (FULL mode), if any
Requires: matplotlib (pip install matplotlib). No pandas needed.
"""
import csv
import statistics
import sys
from collections import Counter
from pathlib import Path

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt

ORDER = ["BLOCKED", "ALLOWED", "TIMEOUT", "IP_DROP", "DOH_DROP"]
COLORS = {"BLOCKED": "#c0392b", "ALLOWED": "#27ae60", "TIMEOUT": "#7f8c8d",
          "IP_DROP": "#8e44ad", "DOH_DROP": "#2980b9"}


def percentile(values, p):
    if not values:
        return 0.0
    s = sorted(values)
    return s[min(len(s) - 1, int(round(p / 100 * (len(s) - 1))))]


def main(path):
    rows = list(csv.DictReader(open(path, newline="")))
    if not rows:
        sys.exit("The log is empty.")
    out_dir = Path(path).resolve().parent
    modes = sorted({r["filter_mode"] for r in rows})
    print(f"{len(rows)} events, filter mode(s): {', '.join(modes)}\n")

    actions = Counter(r["action"] for r in rows)
    lat = {a: [float(r["latency_ms"]) for r in rows if r["action"] == a] for a in actions}

    print(f"{'action':<10}{'events':>8}{'mean ms':>10}{'median':>10}{'p95':>10}")
    for a in ORDER:
        if a in actions:
            v = lat[a]
            print(f"{a:<10}{len(v):>8}{statistics.mean(v):>10.2f}"
                  f"{statistics.median(v):>10.2f}{percentile(v, 95):>10.2f}")

    names = [a for a in ORDER if a in actions]
    plt.figure(figsize=(6, 3.5))
    plt.bar(names, [actions[a] for a in names], color=[COLORS[a] for a in names])
    plt.ylabel("Logged events")
    plt.title("Filter decisions")
    plt.tight_layout()
    plt.savefig(out_dir / "fig_actions.png", dpi=150)
    plt.close()

    data = [lat[a] for a in ("BLOCKED", "ALLOWED") if a in lat and lat[a]]
    labels = [a for a in ("BLOCKED", "ALLOWED") if a in lat and lat[a]]
    if data:
        plt.figure(figsize=(5.5, 3.5))
        plt.boxplot(data, showfliers=False)
        plt.xticks(range(1, len(labels) + 1), labels)
        plt.ylabel("Latency (ms)")
        plt.title("DNS latency: blocked vs forwarded")
        plt.tight_layout()
        plt.savefig(out_dir / "fig_latency.png", dpi=150)
        plt.close()

    for action, fname, title in (("BLOCKED", "fig_top_blocked.png", "Top sinkholed domains"),
                                 ("IP_DROP", "fig_top_dropped.png", "Top domains with dropped IPs")):
        top = Counter(r["domain"] for r in rows if r["action"] == action).most_common(10)
        if top:
            plt.figure(figsize=(6.5, 3.8))
            plt.barh([d for d, _ in top][::-1], [c for _, c in top][::-1], color=COLORS[action])
            plt.xlabel("Events")
            plt.title(title)
            plt.tight_layout()
            plt.savefig(out_dir / fname, dpi=150)
            plt.close()

    apps = Counter()
    for r in rows:
        d = r.get("detail", "") or ""
        if "app=" in d:
            apps[d.split("app=")[1].split()[0]] += 1
    if apps:
        print("\nApps that owned dropped connections:")
        for a, c in apps.most_common():
            print(f"  {a}: {c}")
    print(f"\nFigures saved in {out_dir}")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    main(sys.argv[1])
