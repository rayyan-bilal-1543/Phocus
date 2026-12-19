package com.focusnet.app.dns

/**
 * Host names resolved at start-up in FULL mode so their real IPs are routed (and dropped)
 * even for apps that never ask DNS again. The list comes from the domains observed in the
 * Stage 2 query log (Instagram, Facebook/Meta and TikTok apps), plus the blocklist entries.
 */
object SeedHosts {
    val HOSTS = listOf(
        "instagram.com", "www.instagram.com", "i.instagram.com", "graph.instagram.com",
        "test-gateway.instagram.com", "scontent.cdninstagram.com", "static.cdninstagram.com",
        "facebook.com", "www.facebook.com", "web.facebook.com", "graph.facebook.com",
        "b-graph.facebook.com", "edge-mqtt.facebook.com", "gateway.facebook.com",
        "z-m-gateway.facebook.com", "chat-e2ee-mini.facebook.com", "payments-graph.facebook.com",
        "tiktok.com", "www.tiktok.com", "api16-normal-c-alisg.tiktokv.com",
        "api22-normal-c-alisg.tiktokv.com", "log16-normal-alisg.tiktokv.com",
        "mon16-normal-alisg.tiktokv.com", "webcast16-normal-c-alisg.tiktokv.com",
        "p16-sg.tiktokcdn.com", "sf16-ies-music-sg.tiktokcdn.com",
        "snapchat.com", "www.snapchat.com"
    )
}
