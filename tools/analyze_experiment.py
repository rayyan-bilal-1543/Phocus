"""
Analyse the automated experiment exported from Phocus (phocus_experiment_results.csv).

Usage:
    python tools/analyze_experiment.py path/to/phocus_experiment_results.csv

Run the experiment once per mode (no_filter, baseline_dns, resolver_intercept, full_ip_guided).
If a mode was run several times, all runs are pooled.

Tables and figures (saved next to the CSV):
    fig_block_rate.png     - % of blocked-service tests that were blocked, per scenario and mode
    fig_false_positive.png - % of ordinary sites that were wrongly blocked, per mode
    fig_dns_overhead.png   - median DNS latency per mode (uncached lookups)
Scenarios: S1 system DNS (browser), S2 hard-coded resolver, S3 cached/hard-coded IP.

Fair comparison: a target that is unreachable even with NO filter (for example a host that does not
accept connections on port 443 from your network) is left out of the block-rate numbers, because it
would count as "blocked" in every mode.
"""
import csv
import statistics
import sys
from pathlib import Path

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt

MODE_ORDER = ["no_filter", "baseline_dns", "resolver_intercept", "full_ip_guided"]
MODE_LABEL = {"no_filter": "No filter", "baseline_dns": "Baseline (DNS)",
              "resolver_intercept": "+ Resolver", "full_ip_guided": "Full (+ IP blocking)"}
SCENARIOS = ["S1_system_dns", "S2_hardcoded_resolver", "S3_cached_ip"]
SCEN_LABEL = {"S1_system_dns": "S1 system DNS", "S2_hardcoded_resolver": "S2 hard-coded resolver",
              "S3_cached_ip": "S3 cached IP"}
OVERHEAD = ["S0_system_dns_uncached", "S0_direct_8888"]
OVERHEAD_LABEL = {"S0_system_dns_uncached": "Via phone DNS", "S0_direct_8888": "Direct to 8.8.8.8"}
COLORS = {"no_filter": "#95a5a6", "baseline_dns": "#e67e22",
          "resolver_intercept": "#2980b9", "full_ip_guided": "#27ae60"}


def pct(part, whole):
    return 100.0 * part / whole if whole else 0.0


def label_bars(bars, fmt):
    for b in bars:
        plt.text(b.get_x() + b.get_width() / 2, b.get_height(), fmt(b.get_height()),
                 ha="center", va="bottom", fontsize=7)


def main(path):
    rows = list(csv.DictReader(open(path, newline="")))
    if not rows:
        sys.exit("No rows in the file.")
    out = Path(path).resolve().parent
    modes = [m for m in MODE_ORDER if any(r["mode"] == m for r in rows)]

    # targets that work without any filter
    reach = None
    if "no_filter" in modes:
        reach = {(r["scenario"], r["domain"]) for r in rows
                 if r["mode"] == "no_filter" and r["group"] == "target" and r["verdict"] == "REACHABLE"}

    # ---- block rate on targets
    block, counts = {}, {}
    print("Block rate on target services (% BLOCKED; higher is better)")
    print(f"{'mode':<22}" + "".join(f"{SCEN_LABEL[s]:>28}" for s in SCENARIOS))
    for m in modes:
        line = f"{MODE_LABEL[m]:<22}"
        for s in SCENARIOS:
            sel = [r for r in rows if r["mode"] == m and r["group"] == "target" and r["scenario"] == s]
            if reach is not None and m != "no_filter":
                sel = [r for r in sel if (s, r["domain"]) in reach]
            b = sum(1 for r in sel if r["verdict"] == "BLOCKED")
            block[(m, s)] = pct(b, len(sel))
            counts[(m, s)] = (b, len(sel))
            line += (f"{block[(m, s)]:.1f}% ({b}/{len(sel)})" if sel else "n/a").rjust(28)
        print(line)
    if reach is not None:
        print("(targets unreachable with no filter are excluded from the filtered modes)")

    # ---- false positives on controls
    fp = {}
    print("\nFalse positives on ordinary sites (% wrongly BLOCKED; lower is better)")
    for m in modes:
        sel = [r for r in rows if r["mode"] == m and r["group"] == "control"]
        bad = [r["domain"] for r in sel if r["verdict"] == "BLOCKED"]
        fp[m] = pct(len(bad), len(sel))
        extra = f"  -> {', '.join(sorted(set(bad)))}" if bad else ""
        print(f"{MODE_LABEL[m]:<22}{fp[m]:>6.1f}% ({len(bad)}/{len(sel)}){extra}")

    # ---- DNS latency
    lat = {}
    have_probe = any(r["group"] == "overhead" for r in rows)
    print("\nMedian DNS latency (ms)" + ("" if have_probe else " [fallback: ordinary sites, may be cached]"))
    if have_probe:
        print(f"{'mode':<22}" + "".join(f"{OVERHEAD_LABEL[s]:>22}" for s in OVERHEAD))
        for m in modes:
            line = f"{MODE_LABEL[m]:<22}"
            for s in OVERHEAD:
                v = [float(r["dns_ms"]) for r in rows
                     if r["mode"] == m and r["group"] == "overhead" and r["scenario"] == s]
                lat[(m, s)] = statistics.median(v) if v else 0.0
                line += (f"{lat[(m, s)]:.0f} (n={len(v)})" if v else "n/a").rjust(22)
            print(line)
    else:
        for m in modes:
            v = [float(r["dns_ms"]) for r in rows if r["mode"] == m and r["group"] == "control"
                 and r["dns_result"].startswith("OK")]
            lat[(m, OVERHEAD[0])] = statistics.median(v) if v else 0.0
            print(f"{MODE_LABEL[m]:<22}{lat[(m, OVERHEAD[0])]:>8.0f} ms (n={len(v)})")

    # ---- figures
    width = 0.8 / max(1, len(modes))
    plt.figure(figsize=(8.5, 4.2))
    for i, m in enumerate(modes):
        xs = [j + i * width for j in range(len(SCENARIOS))]
        bars = plt.bar(xs, [block[(m, s)] for s in SCENARIOS], width, label=MODE_LABEL[m], color=COLORS[m])
        label_bars(bars, lambda h: f"{h:.0f}")
    plt.xticks([j + width * (len(modes) - 1) / 2 for j in range(len(SCENARIOS))],
               [SCEN_LABEL[s] for s in SCENARIOS])
    plt.ylabel("Blocked (%)")
    plt.ylim(0, 112)
    plt.title("Block rate on target services")
    plt.legend(fontsize=8, loc="upper left", ncol=2)
    plt.tight_layout()
    plt.savefig(out / "fig_block_rate.png", dpi=150)
    plt.close()

    plt.figure(figsize=(5.8, 3.8))
    bars = plt.bar([MODE_LABEL[m] for m in modes], [fp[m] for m in modes], color=[COLORS[m] for m in modes])
    label_bars(bars, lambda h: f"{h:.0f}%")
    plt.ylabel("Wrongly blocked (%)")
    plt.ylim(0, max(10, max(fp.values()) + 5))
    plt.title("False positives on ordinary sites")
    plt.xticks(rotation=15, fontsize=8)
    plt.tight_layout()
    plt.savefig(out / "fig_false_positive.png", dpi=150)
    plt.close()

    plt.figure(figsize=(7.5, 4))
    series = OVERHEAD if have_probe else OVERHEAD[:1]
    w2 = 0.8 / max(1, len(modes))
    for i, m in enumerate(modes):
        xs = [j + i * w2 for j in range(len(series))]
        bars = plt.bar(xs, [lat[(m, s)] for s in series], w2, label=MODE_LABEL[m], color=COLORS[m])
        label_bars(bars, lambda h: f"{h:.0f}")
    plt.xticks([j + w2 * (len(modes) - 1) / 2 for j in range(len(series))], [OVERHEAD_LABEL[s] for s in series])
    plt.ylabel("Median DNS latency (ms)")
    plt.title("DNS resolution latency (uncached lookups)" if have_probe else "DNS latency (ordinary sites)")
    plt.legend(fontsize=8)
    plt.tight_layout()
    plt.savefig(out / "fig_dns_overhead.png", dpi=150)
    plt.close()
    print(f"\nFigures saved in {out}")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    main(sys.argv[1])
