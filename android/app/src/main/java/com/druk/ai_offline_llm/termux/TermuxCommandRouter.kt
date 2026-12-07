package com.druk.ai_offline_llm.termux

object TermuxCommandRouter {

    private val exactTriggers = setOf(
        "termux",
        "เปิด termux",
        "open termux",
        "เปิดเทอร์มักซ์",
        "เทอร์มักซ์",
        "/termux",
    )

    private val prefixTriggers = listOf(
        "เปิด termux ",
        "open termux ",
        "termux ",
        "/termux ",
    )

    fun isOpenTermuxCommand(rawInput: String): Boolean {
        val normalized = rawInput.trim().lowercase()
        if (normalized.isEmpty()) return false
        if (normalized in exactTriggers) return true
        return prefixTriggers.any { normalized.startsWith(it) }
    }

    fun extractInlineCommand(rawInput: String): String? {
        val trimmed = rawInput.trim()
        val lower = trimmed.lowercase()
        for (prefix in prefixTriggers) {
            if (lower.startsWith(prefix)) {
                val cmd = trimmed.substring(prefix.length).trim()
                return cmd.ifEmpty { null }
            }
        }
        return null
    }
}
