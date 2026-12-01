package com.druk.ai_offline_llm.tts

/**
 * Rule-based Thai Grapheme-to-Phoneme (G2P) converter producing IPA strings
 * compatible with F5-TTS Thai ONNX vocab.json.
 */
object ThaiG2P {

    private enum class ConsClass { HIGH, MID, LOW }

    private data class InitialInfo(val ipa: String, val cls: ConsClass)

    private val INITIALS = mapOf(
        'ก' to InitialInfo("k", ConsClass.MID),
        'ข' to InitialInfo("kʰ", ConsClass.HIGH),
        'ฃ' to InitialInfo("kʰ", ConsClass.HIGH),
        'ค' to InitialInfo("kʰ", ConsClass.LOW),
        'ฅ' to InitialInfo("kʰ", ConsClass.LOW),
        'ฆ' to InitialInfo("kʰ", ConsClass.LOW),
        'ง' to InitialInfo("ŋ", ConsClass.LOW),
        'จ' to InitialInfo("c", ConsClass.MID),
        'ฉ' to InitialInfo("ɕʰ", ConsClass.HIGH),
        'ช' to InitialInfo("ɕʰ", ConsClass.LOW),
        'ฌ' to InitialInfo("ɕʰ", ConsClass.LOW),
        'ซ' to InitialInfo("s", ConsClass.LOW),
        'ศ' to InitialInfo("s", ConsClass.HIGH),
        'ษ' to InitialInfo("s", ConsClass.HIGH),
        'ส' to InitialInfo("s", ConsClass.HIGH),
        'ญ' to InitialInfo("j", ConsClass.LOW),
        'ย' to InitialInfo("j", ConsClass.LOW),
        'ฎ' to InitialInfo("d", ConsClass.MID),
        'ด' to InitialInfo("d", ConsClass.MID),
        'ฏ' to InitialInfo("t", ConsClass.MID),
        'ต' to InitialInfo("t", ConsClass.MID),
        'ฐ' to InitialInfo("tʰ", ConsClass.HIGH),
        'ฑ' to InitialInfo("tʰ", ConsClass.LOW),
        'ฒ' to InitialInfo("tʰ", ConsClass.LOW),
        'ถ' to InitialInfo("tʰ", ConsClass.HIGH),
        'ท' to InitialInfo("tʰ", ConsClass.LOW),
        'ธ' to InitialInfo("tʰ", ConsClass.LOW),
        'ณ' to InitialInfo("n", ConsClass.LOW),
        'น' to InitialInfo("n", ConsClass.LOW),
        'บ' to InitialInfo("b", ConsClass.MID),
        'ป' to InitialInfo("p", ConsClass.MID),
        'ผ' to InitialInfo("pʰ", ConsClass.HIGH),
        'พ' to InitialInfo("pʰ", ConsClass.LOW),
        'ภ' to InitialInfo("pʰ", ConsClass.LOW),
        'ฝ' to InitialInfo("f", ConsClass.HIGH),
        'ฟ' to InitialInfo("f", ConsClass.LOW),
        'ม' to InitialInfo("m", ConsClass.LOW),
        'ร' to InitialInfo("r", ConsClass.LOW),
        'ล' to InitialInfo("l", ConsClass.LOW),
        'ฬ' to InitialInfo("l", ConsClass.LOW),
        'ว' to InitialInfo("w", ConsClass.LOW),
        'ห' to InitialInfo("h", ConsClass.HIGH),
        'ฮ' to InitialInfo("h", ConsClass.LOW),
        'อ' to InitialInfo("ʔ", ConsClass.MID)
    )

    private val FINALS = mapOf(
        'ก' to "k", 'ข' to "k", 'ค' to "k", 'ฆ' to "k",
        'จ' to "t", 'ช' to "t", 'ซ' to "t", 'ฌ' to "t",
        'ฎ' to "t", 'ฏ' to "t", 'ฐ' to "t", 'ฑ' to "t", 'ฒ' to "t",
        'ด' to "t", 'ต' to "t", 'ถ' to "t", 'ท' to "t", 'ธ' to "t",
        'ศ' to "t", 'ษ' to "t", 'ส' to "t",
        'บ' to "p", 'ป' to "p", 'พ' to "p", 'ฟ' to "p", 'ภ' to "p",
        'ง' to "ŋ",
        'น' to "n", 'ณ' to "n", 'ญ' to "n", 'ร' to "n", 'ล' to "n", 'ฬ' to "n",
        'ม' to "m",
        'ย' to "j",
        'ว' to "w"
    )

    private val STOP_FINALS = setOf("k", "t", "p")
    private val LEAD_VOWELS = setOf('เ', 'แ', 'โ', 'ใ', 'ไ')
    private val TONE_MARKS = mapOf('่' to 1, '้' to 2, '๊' to 3, '๋' to 4)
    private val CLUSTER_SECONDS = setOf('ร', 'ล', 'ว')
    private val CLUSTER_FIRSTS = setOf('ก', 'ข', 'ค', 'ต', 'ป', 'ผ', 'พ')
    private val HO_NAM_TARGETS = setOf('ง', 'ญ', 'น', 'ม', 'ย', 'ร', 'ล', 'ว')

    private val THAI_DIGITS = mapOf(
        '0' to "ศูนย์", '1' to "หนึ่ง", '2' to "สอง", '3' to "สาม", '4' to "สี่",
        '5' to "ห้า", '6' to "หก", '7' to "เจ็ด", '8' to "แปด", '9' to "เก้า",
        '๐' to "ศูนย์", '๑' to "หนึ่ง", '๒' to "สอง", '๓' to "สาม", '๔' to "สี่",
        '๕' to "ห้า", '๖' to "หก", '๗' to "เจ็ด", '๘' to "แปด", '๙' to "เก้า"
    )

    private val COMMON_WORDS = mapOf(
        "ครับ" to "kʰráp",
        "ค่ะ" to "kʰâ",
        "คะ" to "kʰá",
        "นะ" to "ná",
        "นะคะ" to "ná kʰá",
        "นะครับ" to "ná kʰráp",
        "สวัสดี" to "sà wàt diː",
        "ขอบคุณ" to "kʰɔ̀ːp kʰun",
        "ขอโทษ" to "kʰɔ̌ː tʰôːt",
        "ได้" to "dâːj",
        "ไม่" to "mâj",
        "ใช่" to "ɕʰâj",
        "หรือ" to "rɯ̌ː",
        "และ" to "lɛ́ʔ",
        "ที่" to "tʰîː",
        "ใน" to "naj",
        "ของ" to "kʰɔ̌ːŋ",
        "เป็น" to "pen",
        "มี" to "miː",
        "จะ" to "càʔ",
        "แล้ว" to "lɛ́ːw",
        "อยู่" to "jùː",
        "ให้" to "hâj",
        "กับ" to "kàp",
        "จาก" to "càːk",
        "ไป" to "paj",
        "มา" to "maː",
        "ดี" to "diː",
        "มาก" to "mâːk",
        "น้อย" to "nɔ́ːj",
        "อะไร" to "ʔàʔ raj",
        "ทำไม" to "tʰam maj",
        "อย่างไร" to "jàːŋ raj",
        "ยังไง" to "jaŋ ŋaj",
        "ระบบ" to "ráʔ bòp",
        "ผู้ช่วย" to "pʰûː ɕʰûaj",
        "อัจฉริยะ" to "ʔàt ɕʰáʔ ríʔ jáʔ"
    )

    fun textToIpa(rawText: String, allowedVocab: Set<String>): String {
        val expanded = buildString {
            for (ch in rawText) {
                val digitWord = THAI_DIGITS[ch]
                if (digitWord != null) {
                    append(' ').append(digitWord).append(' ')
                } else if (ch == 'ๆ') {
                    append(' ')
                } else {
                    append(ch)
                }
            }
        }

        val tokens = Regex("[\\u0E00-\\u0E7F]+|[A-Za-z]+|[,.?-]").findAll(expanded)
        val out = StringBuilder()

        for (match in tokens) {
            val tok = match.value
            if (tok.isEmpty()) continue
            val first = tok[0]
            if (first in '\u0E00'..'\u0E7F') {
                val ipa = convertThaiRun(tok)
                if (ipa.isNotBlank()) {
                    if (out.isNotEmpty() && out.last() != ' ') out.append(' ')
                    out.append(ipa)
                }
            } else if (first in 'A'..'Z' || first in 'a'..'z') {
                if (out.isNotEmpty() && out.last() != ' ') out.append(' ')
                out.append(tok.lowercase())
            } else {
                out.append(tok).append(' ')
            }
        }

        val filtered = StringBuilder()
        for (ch in out.toString()) {
            val s = ch.toString()
            if (s in allowedVocab || ch == ' ') {
                filtered.append(ch)
            }
        }
        return filtered.toString().replace(Regex("\\s+"), " ").trim()
    }

    private fun convertThaiRun(run: String): String {
        COMMON_WORDS[run]?.let { return it }
        val syllables = mutableListOf<String>()
        var i = 0
        val n = run.length

        while (i < n) {
            if (run[i] == '์') {
                i++
                continue
            }
            val start = i
            if (run[i] in LEAD_VOWELS) i++
            if (i < n && run[i] in INITIALS) {
                val c1 = run[i]
                i++
                if (i < n && ((c1 == 'ห' && run[i] in HO_NAM_TARGETS) ||
                            (c1 == 'อ' && run[i] == 'ย') ||
                            (c1 in CLUSTER_FIRSTS && run[i] in CLUSTER_SECONDS))
                ) {
                    if (i + 1 >= n || run[i + 1] != '์') {
                        i++
                    }
                }
            } else if (i == start) {
                i++
                continue
            }

            while (i < n && (run[i] in "ัิีึืุู็ำาๅฤฦ" || run[i] in TONE_MARKS)) {
                i++
            }

            if (i < n && run[i] in FINALS) {
                val nextIsVowel = (i + 1 < n && (run[i + 1] in "ะัาิีึืุูเแโใไำ" || run[i + 1] in TONE_MARKS))
                val nextIsCluster = (i + 2 < n && run[i] in CLUSTER_FIRSTS && run[i + 1] in CLUSTER_SECONDS &&
                        run[i + 2] in "ะัาิีึืุูเแโใไำ")
                val nextIsSilent = (i + 1 < n && run[i + 1] == '์')
                if (!nextIsVowel && !nextIsCluster && !nextIsSilent) {
                    i++
                    if (i < n && run[i] == '์') i++
                }
            }
            if (i < n && run[i] == 'ะ') i++

            val syl = run.substring(start, i)
            val converted = convertSyllable(syl)
            if (converted.isNotBlank()) syllables.add(converted)
        }
        return syllables.joinToString(" ")
    }

    private fun convertSyllable(syl: String): String {
        COMMON_WORDS[syl]?.let { return it }
        var idx = 0
        val lead = if (idx < syl.length && syl[idx] in LEAD_VOWELS) syl[idx++] else null

        if (idx >= syl.length || syl[idx] !in INITIALS) return ""
        val c1 = syl[idx++]
        var c1Info = INITIALS[c1]!!
        var initialIpa = c1Info.ipa
        var cls = c1Info.cls

        if (idx < syl.length && syl[idx] in INITIALS) {
            val c2 = syl[idx]
            val isVowelCharAhead = false
            if (!isVowelCharAhead) {
                if (c1 == 'ห' && c2 in HO_NAM_TARGETS) {
                    val c2Info = INITIALS[c2]!!
                    initialIpa = c2Info.ipa
                    cls = ConsClass.HIGH
                    idx++
                } else if (c1 == 'อ' && c2 == 'ย') {
                    initialIpa = "j"
                    cls = ConsClass.MID
                    idx++
                } else if (c1 in CLUSTER_FIRSTS && c2 in CLUSTER_SECONDS) {
                    val c2Info = INITIALS[c2]!!
                    initialIpa += c2Info.ipa
                    idx++
                }
            }
        }

        var toneMark = 0
        val vowelChars = StringBuilder()
        while (idx < syl.length) {
            val ch = syl[idx]
            if (ch in TONE_MARKS) {
                toneMark = TONE_MARKS[ch] ?: 0
                idx++
            } else if (ch in "ะัาิีึืุู็ำๅฤฦ") {
                vowelChars.append(ch)
                idx++
            } else {
                break
            }
        }

        var finalIpa = ""
        if (idx < syl.length && syl[idx] in FINALS) {
            val fChar = syl[idx++]
            if (idx >= syl.length || syl[idx] != '์') {
                finalIpa = FINALS[fChar] ?: ""
            }
        }

        val vStr = vowelChars.toString()
        val (vowelIpa, isLong, extraFinal) = resolveVowel(lead, vStr, finalIpa.isNotEmpty())
        if (extraFinal.isNotEmpty() && finalIpa.isEmpty()) {
            finalIpa = extraFinal
        }

        val isDead = finalIpa in STOP_FINALS || (finalIpa.isEmpty() && !isLong)
        val tone = resolveTone(cls, isDead, isLong, toneMark)
        val toneDiacritic = when (tone) {
            1 -> "\u0300"
            2 -> "\u0302"
            3 -> "\u0301"
            4 -> "\u030C"
            else -> ""
        }

        val tonedVowel = applyToneToVowel(vowelIpa, toneDiacritic)
        return initialIpa + tonedVowel + finalIpa
    }

    private data class VowelResult(val ipa: String, val isLong: Boolean, val extraFinal: String = "")

    private fun resolveVowel(lead: Char?, v: String, hasFinal: Boolean): VowelResult {
        return when (lead) {
            'เ' -> when {
                v == "า" -> VowelResult("a", false, "w")
                v == "าะ" -> VowelResult("ɔ", false)
                v == "ีย" -> VowelResult("ia", true)
                v == "ียะ" -> VowelResult("ia", false)
                v == "ือ" -> VowelResult("ɯa", true)
                v == "ือะ" -> VowelResult("ɯa", false)
                v == "อ" -> VowelResult("əː", true)
                v == "อะ" -> VowelResult("ə", false)
                v.contains('ิ') -> VowelResult("əː", true)
                v.contains('ะ') || v.contains('็') -> VowelResult("e", false)
                else -> VowelResult("eː", true)
            }
            'แ' -> when {
                v.contains('ะ') || v.contains('็') -> VowelResult("ɛ", false)
                else -> VowelResult("ɛː", true)
            }
            'โ' -> when {
                v.contains('ะ') -> VowelResult("o", false)
                else -> VowelResult("oː", true)
            }
            'ใ', 'ไ' -> VowelResult("a", false, "j")
            else -> when {
                v == "ำ" -> VowelResult("a", false, "m")
                v == "า" -> VowelResult("aː", true)
                v == "ะ" || v == "ั" -> VowelResult("a", false)
                v == "ิ" -> VowelResult("i", false)
                v == "ี" -> VowelResult("iː", true)
                v == "ึ" -> VowelResult("ɯ", false)
                v == "ื" || v == "ือ" -> VowelResult("ɯː", true)
                v == "ุ" -> VowelResult("u", false)
                v == "ู" -> VowelResult("uː", true)
                v == "ัว" -> VowelResult("ua", true)
                v == "ัวะ" -> VowelResult("ua", false)
                v == "อ" -> VowelResult("ɔː", true)
                v == "ฤ" -> VowelResult("rɯ", false)
                v.isEmpty() -> if (hasFinal) VowelResult("o", false) else VowelResult("a", false)
                else -> VowelResult("a", false)
            }
        }
    }

    private fun resolveTone(cls: ConsClass, isDead: Boolean, isLong: Boolean, mark: Int): Int {
        return when (cls) {
            ConsClass.MID -> when (mark) {
                1 -> 1
                2 -> 2
                3 -> 3
                4 -> 4
                else -> if (isDead) 1 else 0
            }
            ConsClass.HIGH -> when (mark) {
                1 -> 1
                2 -> 2
                else -> if (isDead) 1 else 4
            }
            ConsClass.LOW -> when (mark) {
                1 -> 2
                2 -> 3
                else -> if (!isDead) 0 else if (isLong) 2 else 3
            }
        }
    }

    private fun applyToneToVowel(vowelIpa: String, tone: String): String {
        if (tone.isEmpty() || vowelIpa.isEmpty()) return vowelIpa
        val idx = vowelIpa.indexOfFirst { it in "aeiouɛɔəɯ" }
        if (idx < 0) return vowelIpa + tone
        return vowelIpa.substring(0, idx + 1) + tone + vowelIpa.substring(idx + 1)
    }
}
