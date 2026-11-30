package com.jimboyo.localbeat.tv.core

import java.net.URI
import java.util.Locale

/**
 * Home-network-only guard: the TV app talks only to the music server at a
 * private LAN address (RFC 1918, loopback, IPv6 ULA/link-local, or `.local` /
 * bare LAN hostname). Public domains and public IPs are refused.
 */
object LanAddress {
    /** Normalizes "192.168.50.143:4533/" -> "http://192.168.50.143:4533" and verifies it is private. */
    fun requirePrivate(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        require(trimmed.isNotEmpty()) { "Server address is empty" }
        val withScheme = if (trimmed.contains("://")) trimmed else "http://$trimmed"
        val uri = try {
            URI(withScheme)
        } catch (e: Exception) {
            throw IllegalArgumentException("Invalid server address: $raw", e)
        }
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        require(scheme == "http" || scheme == "https") { "Only http:// or https:// addresses are allowed" }
        val host = uri.host?.lowercase(Locale.ROOT)?.trim('[', ']')
            ?: throw IllegalArgumentException("Server address has no host: $raw")
        require(isPrivateHost(host)) { "Refusing non-home-network address: $host" }
        return withScheme
    }

    fun isPrivateHost(host: String): Boolean {
        val h = host.trim().lowercase(Locale.ROOT).trim('[', ']')
        if (h.isEmpty()) return false
        if (h == "localhost" || h == "::1" || h.endsWith(".local")) return true

        // IPv4 literal?
        val ipv4 = parseIpv4(h)
        if (ipv4 != null) {
            val (a, b) = ipv4[0] to ipv4[1]
            return a == 10 ||
                (a == 172 && b in 16..31) ||
                (a == 192 && b == 168) ||
                a == 127 ||
                (a == 169 && b == 254)
        }

        // IPv6 literal? (ULA fc00::/7 or link-local fe80::/10)
        if (h.contains(':')) {
            val first = h.substringBefore(':')
            val v = first.toIntOrNull(16) ?: return false
            return (v and 0xFE00) == 0xFC00 || (v and 0xFFC0) == 0xFE80
        }

        // Bare single-label LAN hostname (e.g. "music-server") is allowed; multi-label public domains are refused.
        return !h.contains('.')
    }

    private fun parseIpv4(host: String): IntArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val out = IntArray(4)
        for (i in 0..3) {
            val v = parts[i].toIntOrNull() ?: return null
            if (v !in 0..255) return null
            out[i] = v
        }
        return out
    }
}
