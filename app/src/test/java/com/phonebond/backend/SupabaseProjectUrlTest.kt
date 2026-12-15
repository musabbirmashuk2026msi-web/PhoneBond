package com.phonebond.backend

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SupabaseProjectUrlTest {
    @Test
    fun acceptsOnlyHttpsSupabaseProjectUrls() {
        assertTrue(isValidSupabaseProjectUrl("https://abcdefghijklmnopqrst.supabase.co"))
        assertTrue(isValidSupabaseProjectUrl("https://abcdefghijklmnopqrst.supabase.co/"))

        assertFalse(isValidSupabaseProjectUrl(""))
        assertFalse(isValidSupabaseProjectUrl("http://abcdefghijklmnopqrst.supabase.co"))
        assertFalse(isValidSupabaseProjectUrl("https://example.com"))
        assertFalse(isValidSupabaseProjectUrl("https://user@abcdefghijklmnopqrst.supabase.co"))
        assertFalse(isValidSupabaseProjectUrl("https://abcdefghijklmnopqrst.supabase.co:8443"))
        assertFalse(isValidSupabaseProjectUrl("https://abcdefghijklmnopqrst.supabase.co/path"))
        assertFalse(isValidSupabaseProjectUrl("https://abcdefghijklmnopqrst.supabase.co?key=value"))
    }
}
