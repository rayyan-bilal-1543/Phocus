package com.focusnet.app.data

/**
 * The three filter variants that are compared in the experiments.
 *  BASELINE : DNS-only sinkholing (Stage 2).
 *  RESOLVER : baseline + interception of DNS sent to hard-coded public resolvers,
 *             blocking of DoH/DoT resolver endpoints (name and IP).
 *  FULL     : RESOLVER + DNS-guided IP blocking (real IPs of blocked domains are learned
 *             and routed into the tunnel, where their packets are dropped).
 */
enum class FilterMode(val label: String, val logName: String) {
    BASELINE("Baseline: DNS only", "baseline_dns"),
    RESOLVER("+ Resolver interception", "resolver_intercept"),
    FULL("+ DNS-guided IP blocking (full)", "full_ip_guided")
}
