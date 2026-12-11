package com.tiptv.app.data

import java.security.MessageDigest

/**
 * Stable 16-hex-digit id for [s] (SHA-1 based). Unlike String.hashCode() it doesn't collide in
 * practice, and it's the same on every device and every run, so favorites and progress keyed by it
 * survive reloads, re-indexing and sync.
 */
fun stableId(s: String): String =
    MessageDigest.getInstance("SHA-1").digest(s.toByteArray(Charsets.UTF_8))
        .take(8).joinToString("") { "%02x".format(it) }
