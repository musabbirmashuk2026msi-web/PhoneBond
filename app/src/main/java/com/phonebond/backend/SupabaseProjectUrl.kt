package com.phonebond.backend

import java.net.URI

internal fun isValidSupabaseProjectUrl(value: String): Boolean {
    val uri = runCatching { URI(value) }.getOrNull() ?: return false
    return uri.scheme == "https" &&
        uri.userInfo == null &&
        uri.port == -1 &&
        uri.path.orEmpty() in setOf("", "/") &&
        uri.query == null &&
        uri.fragment == null &&
        uri.host?.lowercase()?.matches(Regex("[a-z0-9]{20}\\.supabase\\.co")) == true
}
