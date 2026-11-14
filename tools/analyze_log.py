"""
Analyse a DNS log exported from the Phocus app (dns_log.csv).

Usage:
    python tools/analyze_log.py path/to/dns_log.csv

Prints a summary table and saves three figures next to the CSV:
    fig_actions.png   - number of BLOCKED / ALLOWED / TIMEOUT queries
    fig_latency.png   - latency distribution of blocked vs allowed queries
    fig_top_blocked.png - most frequently blocked domains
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
    print(f"{len(rows)} queries, filter mode(s): {', '.join(modes)}\n")

    actions = Counter(r["action"] for r in rows)
    lat = {a: [float(r["latency_ms"]) for r in rows if r["action"] == a] for a in actions}

    print(f"{'action':<10}{'count':>8}{'mean ms':>10}{'median':>10}{'p95':>10}")
    for a in ("BLOCKED", "ALLOWED", "TIMEOUT"):
        if a in actions:
            v = lat[a]
            print(f"{a:<10}{len(v):>8}{statistics.mean(v):>10.2f}"
                  f"{statistics.median(v):>10.2f}{percentile(v, 95):>10.2f}")

    # Figure 1: action counts
    plt.figure(figsize=(5, 3.5))
    names = [a for a in ("BLOCKED", "ALLOWED", "TIMEOUT") if a in actions]
    plt.bar(names, [actions[a] for a in names], color=["#c0392b", "#27ae60", "#7f8c8d"][: len(names)])
    plt.ylabel("DNS queries")
    plt.title("DNS decisions (baseline)")
    plt.tight_layout()
    plt.savefig(out_dir / "fig_actions.png", dpi=150)
    plt.close()

    # Figure 2: latency distributions
    plt.figure(figsize=(5.5, 3.5))
    data = [lat[a] for a in ("BLOCKED", "ALLOWED") if a in lat and lat[a]]
    labels = [a for a in ("BLOCKED", "ALLOWED") if a in lat and lat[a]]
    if data:
        plt.boxplot(data, showfliers=False)
        plt.xticks(range(1, len(labels) + 1), labels)
        plt.ylabel("Latency (ms)")
        plt.title("Query latency: blocked vs forwarded")
        plt.tight_layout()
        plt.savefig(out_dir / "fig_latency.png", dpi=150)
    plt.close()

    # Figure 3: top blocked domains
    blocked = Counter(r["domain"] for r in rows if r["action"] == "BLOCKED").most_common(10)
    if blocked:
        plt.figure(figsize=(6, 3.8))
        plt.barh([d for d, _ in blocked][::-1], [c for _, c in blocked][::-1], color="#c0392b")
        plt.xlabel("Blocked queries")
        plt.title("Top blocked domains")
        plt.tight_layout()
        plt.savefig(out_dir / "fig_top_blocked.png", dpi=150)
        plt.close()
    print(f"\nFigures saved in {out_dir}")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    main(sys.argv[1])
