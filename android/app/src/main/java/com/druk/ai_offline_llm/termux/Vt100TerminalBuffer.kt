package com.druk.ai_offline_llm.termux

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import kotlin.math.max
import kotlin.math.min

data class TerminalSnapshot(
    val lines: List<AnnotatedString> = emptyList(),
    val cursorRow: Int = 0,
    val cursorCol: Int = 0,
    val cols: Int = 80,
    val rows: Int = 24,
    val revision: Long = 0L,
)

class Vt100TerminalBuffer(
    initialCols: Int = 60,
    initialRows: Int = 30,
) {
    private data class Cell(
        var ch: Char = ' ',
        var fg: Color = DEFAULT_FG,
        var bg: Color = Color.Transparent,
        var bold: Boolean = false,
        var inverse: Boolean = false,
    )

    private enum class ParseState {
        NORMAL,
        ESC,
        CSI,
        OSC,
        OSC_ESC,
        CHARSET,
    }

    private var cols = initialCols.coerceIn(20, 240)
    private var rows = initialRows.coerceIn(10, 120)

    private var mainGrid = createGrid(rows, cols)
    private var altGrid = createGrid(rows, cols)
    private var useAltScreen = false
    private val scrollback = ArrayDeque<Array<Cell>>(MAX_SCROLLBACK)

    private var cursorRow = 0
    private var cursorCol = 0
    private var savedMainCursor = 0 to 0
    private var savedAltCursor = 0 to 0

    private var scrollTop = 0
    private var scrollBottom = rows - 1

    private var curFg = DEFAULT_FG
    private var curBg = Color.Transparent
    private var curBold = false
    private var curInverse = false

    private var parseState = ParseState.NORMAL
    private val escBuf = StringBuilder()
    private var revision = 0L

    private fun activeGrid(): Array<Array<Cell>> = if (useAltScreen) altGrid else mainGrid

    private fun createGrid(r: Int, c: Int): Array<Array<Cell>> =
        Array(r) { Array(c) { Cell() } }

    @Synchronized
    fun resize(newCols: Int, newRows: Int) {
        val c = newCols.coerceIn(20, 240)
        val r = newRows.coerceIn(10, 120)
        if (c == cols && r == rows) return

        mainGrid = resizeGrid(mainGrid, r, c)
        altGrid = resizeGrid(altGrid, r, c)
        cols = c
        rows = r
        scrollTop = 0
        scrollBottom = rows - 1
        cursorRow = cursorRow.coerceIn(0, rows - 1)
        cursorCol = cursorCol.coerceIn(0, cols - 1)
        revision++
    }

    private fun resizeGrid(old: Array<Array<Cell>>, newRows: Int, newCols: Int): Array<Array<Cell>> {
        val out = createGrid(newRows, newCols)
        val copyRows = min(old.size, newRows)
        for (r in 0 until copyRows) {
            val copyCols = min(old[r].size, newCols)
            for (c in 0 until copyCols) {
                out[r][c] = old[r][c].copy()
            }
        }
        return out
    }

    @Synchronized
    fun clear() {
        mainGrid = createGrid(rows, cols)
        altGrid = createGrid(rows, cols)
        scrollback.clear()
        cursorRow = 0
        cursorCol = 0
        revision++
    }

    @Synchronized
    fun feed(text: String) {
        for (ch in text) {
            processChar(ch)
        }
        revision++
    }

    private fun processChar(ch: Char) {
        when (parseState) {
            ParseState.NORMAL -> when (ch) {
                '\u001B' -> {
                    parseState = ParseState.ESC
                    escBuf.clear()
                }
                '\r' -> cursorCol = 0
                '\n', '\u000B', '\u000C' -> lineFeed()
                '\b' -> if (cursorCol > 0) cursorCol--
                '\t' -> {
                    val nextTab = ((cursorCol / 8) + 1) * 8
                    cursorCol = min(nextTab, cols - 1)
                }
                '\u0007' -> Unit // Bell
                else -> if (ch.code >= 32) writeChar(ch)
            }

            ParseState.ESC -> when (ch) {
                '[' -> {
                    parseState = ParseState.CSI
                    escBuf.clear()
                }
                ']' -> {
                    parseState = ParseState.OSC
                    escBuf.clear()
                }
                '(', ')', '*', '+' -> parseState = ParseState.CHARSET
                '7' -> {
                    if (useAltScreen) savedAltCursor = cursorRow to cursorCol
                    else savedMainCursor = cursorRow to cursorCol
                    parseState = ParseState.NORMAL
                }
                '8' -> {
                    val (r, c) = if (useAltScreen) savedAltCursor else savedMainCursor
                    cursorRow = r.coerceIn(0, rows - 1)
                    cursorCol = c.coerceIn(0, cols - 1)
                    parseState = ParseState.NORMAL
                }
                'D' -> {
                    lineFeed()
                    parseState = ParseState.NORMAL
                }
                'M' -> {
                    reverseLineFeed()
                    parseState = ParseState.NORMAL
                }
                'E' -> {
                    cursorCol = 0
                    lineFeed()
                    parseState = ParseState.NORMAL
                }
                'c' -> {
                    resetAttributes()
                    clear()
                    parseState = ParseState.NORMAL
                }
                else -> parseState = ParseState.NORMAL
            }

            ParseState.CHARSET -> {
                parseState = ParseState.NORMAL
            }

            ParseState.OSC -> when (ch) {
                '\u0007' -> parseState = ParseState.NORMAL
                '\u001B' -> parseState = ParseState.OSC_ESC
                else -> Unit
            }

            ParseState.OSC_ESC -> {
                parseState = if (ch == '\\') ParseState.NORMAL else ParseState.OSC
            }

            ParseState.CSI -> {
                if (ch.code in 0x40..0x7E) {
                    handleCsi(ch, escBuf.toString())
                    parseState = ParseState.NORMAL
                } else {
                    escBuf.append(ch)
                }
            }
        }
    }

    private fun writeChar(ch: Char) {
        if (cursorCol >= cols) {
            cursorCol = 0
            lineFeed()
        }
        val cell = activeGrid()[cursorRow][cursorCol]
        cell.ch = ch
        cell.fg = curFg
        cell.bg = curBg
        cell.bold = curBold
        cell.inverse = curInverse
        cursorCol++
    }

    private fun lineFeed() {
        if (cursorRow == scrollBottom) {
            scrollUp(scrollTop, scrollBottom, 1)
        } else if (cursorRow < rows - 1) {
            cursorRow++
        }
    }

    private fun reverseLineFeed() {
        if (cursorRow == scrollTop) {
            scrollDown(scrollTop, scrollBottom, 1)
        } else if (cursorRow > 0) {
            cursorRow--
        }
    }

    private fun scrollUp(top: Int, bottom: Int, count: Int) {
        val grid = activeGrid()
        repeat(count) {
            if (!useAltScreen && top == 0) {
                if (scrollback.size >= MAX_SCROLLBACK) scrollback.removeFirst()
                scrollback.addLast(Array(cols) { c -> grid[0][c].copy() })
            }
            for (r in top until bottom) {
                grid[r] = grid[r + 1]
            }
            grid[bottom] = Array(cols) { Cell() }
        }
    }

    private fun scrollDown(top: Int, bottom: Int, count: Int) {
        val grid = activeGrid()
        repeat(count) {
            for (r in bottom downTo top + 1) {
                grid[r] = grid[r - 1]
            }
            grid[top] = Array(cols) { Cell() }
        }
    }

    private fun handleCsi(cmd: Char, rawParams: String) {
        val isPrivate = rawParams.startsWith("?")
        val clean = rawParams.removePrefix("?").removePrefix(">")
        val params = if (clean.isEmpty()) emptyList() else clean.split(";").map { it.toIntOrNull() ?: 0 }
        fun p(idx: Int, default: Int = 1): Int = params.getOrNull(idx)?.takeIf { it > 0 } ?: default
        fun p0(idx: Int, default: Int = 0): Int = params.getOrNull(idx) ?: default

        val grid = activeGrid()

        when (cmd) {
            'A' -> cursorRow = max(scrollTop, cursorRow - p(0))
            'B' -> cursorRow = min(scrollBottom, cursorRow + p(0))
            'C' -> cursorCol = min(cols - 1, cursorCol + p(0))
            'D' -> cursorCol = max(0, cursorCol - p(0))
            'E' -> {
                cursorRow = min(scrollBottom, cursorRow + p(0))
                cursorCol = 0
            }
            'F' -> {
                cursorRow = max(scrollTop, cursorRow - p(0))
                cursorCol = 0
            }
            'G' -> cursorCol = (p(0) - 1).coerceIn(0, cols - 1)
            'd' -> cursorRow = (p(0) - 1).coerceIn(0, rows - 1)
            'H', 'f' -> {
                cursorRow = (p(0) - 1).coerceIn(0, rows - 1)
                cursorCol = (p(1) - 1).coerceIn(0, cols - 1)
            }
            'J' -> when (p0(0)) {
                0 -> {
                    for (c in cursorCol until cols) grid[cursorRow][c] = Cell()
                    for (r in cursorRow + 1 until rows) grid[r] = Array(cols) { Cell() }
                }
                1 -> {
                    for (r in 0 until cursorRow) grid[r] = Array(cols) { Cell() }
                    for (c in 0..min(cursorCol, cols - 1)) grid[cursorRow][c] = Cell()
                }
                2, 3 -> {
                    for (r in 0 until rows) grid[r] = Array(cols) { Cell() }
                }
            }
            'K' -> when (p0(0)) {
                0 -> for (c in cursorCol until cols) grid[cursorRow][c] = Cell()
                1 -> for (c in 0..min(cursorCol, cols - 1)) grid[cursorRow][c] = Cell()
                2 -> grid[cursorRow] = Array(cols) { Cell() }
            }
            'X' -> {
                val n = p(0)
                for (c in cursorCol until min(cols, cursorCol + n)) {
                    grid[cursorRow][c] = Cell()
                }
            }
            'L' -> scrollDown(cursorRow, scrollBottom, p(0))
            'M' -> scrollUp(cursorRow, scrollBottom, p(0))
            'P' -> {
                val n = p(0)
                val row = grid[cursorRow]
                for (c in cursorCol until cols) {
                    row[c] = if (c + n < cols) row[c + n].copy() else Cell()
                }
            }
            '@' -> {
                val n = p(0)
                val row = grid[cursorRow]
                for (c in cols - 1 downTo cursorCol) {
                    row[c] = if (c - n >= cursorCol) row[c - n].copy() else Cell()
                }
            }
            'S' -> scrollUp(scrollTop, scrollBottom, p(0))
            'T' -> scrollDown(scrollTop, scrollBottom, p(0))
            'r' -> {
                val top = (p(0, 1) - 1).coerceIn(0, rows - 1)
                val bottom = (p(1, rows) - 1).coerceIn(top, rows - 1)
                scrollTop = top
                scrollBottom = bottom
                cursorRow = 0
                cursorCol = 0
            }
            's' -> {
                if (useAltScreen) savedAltCursor = cursorRow to cursorCol
                else savedMainCursor = cursorRow to cursorCol
            }
            'u' -> {
                val (r, c) = if (useAltScreen) savedAltCursor else savedMainCursor
                cursorRow = r.coerceIn(0, rows - 1)
                cursorCol = c.coerceIn(0, cols - 1)
            }
            'm' -> handleSgr(if (params.isEmpty()) listOf(0) else params)
            'h' -> if (isPrivate) {
                for (mode in params) {
                    if (mode == 1049 || mode == 47 || mode == 1047) {
                        if (mode == 1049) savedMainCursor = cursorRow to cursorCol
                        useAltScreen = true
                        altGrid = createGrid(rows, cols)
                        cursorRow = 0
                        cursorCol = 0
                    }
                }
            }
            'l' -> if (isPrivate) {
                for (mode in params) {
                    if (mode == 1049 || mode == 47 || mode == 1047) {
                        useAltScreen = false
                        if (mode == 1049) {
                            cursorRow = savedMainCursor.first.coerceIn(0, rows - 1)
                            cursorCol = savedMainCursor.second.coerceIn(0, cols - 1)
                        }
                    }
                }
            }
        }
    }

    private fun resetAttributes() {
        curFg = DEFAULT_FG
        curBg = Color.Transparent
        curBold = false
        curInverse = false
    }

    private fun handleSgr(params: List<Int>) {
        var i = 0
        while (i < params.size) {
            when (val code = params[i]) {
                0 -> resetAttributes()
                1 -> curBold = true
                22 -> curBold = false
                7 -> curInverse = true
                27 -> curInverse = false
                in 30..37 -> curFg = ANSI_COLORS[code - 30]
                39 -> curFg = DEFAULT_FG
                in 40..47 -> curBg = ANSI_COLORS[code - 40]
                49 -> curBg = Color.Transparent
                in 90..97 -> curFg = ANSI_BRIGHT_COLORS[code - 90]
                in 100..107 -> curBg = ANSI_BRIGHT_COLORS[code - 100]
                38, 48 -> {
                    val isFg = code == 38
                    val mode = params.getOrNull(i + 1)
                    if (mode == 5 && i + 2 < params.size) {
                        val color = xterm256Color(params[i + 2])
                        if (isFg) curFg = color else curBg = color
                        i += 2
                    } else if (mode == 2 && i + 4 < params.size) {
                        val r = params[i + 2].coerceIn(0, 255)
                        val g = params[i + 3].coerceIn(0, 255)
                        val b = params[i + 4].coerceIn(0, 255)
                        val color = Color(r, g, b)
                        if (isFg) curFg = color else curBg = color
                        i += 4
                    }
                }
            }
            i++
        }
    }

    @Synchronized
    fun snapshot(): TerminalSnapshot {
        val grid = activeGrid()
        val allRows = mutableListOf<AnnotatedString>()

        if (!useAltScreen) {
            for (sbRow in scrollback) {
                allRows.add(renderRow(sbRow, -1))
            }
        }

        val cRow = cursorRow.coerceIn(0, rows - 1)
        val cCol = cursorCol.coerceIn(0, cols - 1)
        for (r in 0 until rows) {
            allRows.add(renderRow(grid[r], if (r == cRow) cCol else -1))
        }

        return TerminalSnapshot(
            lines = allRows,
            cursorRow = if (useAltScreen) cRow else scrollback.size + cRow,
            cursorCol = cCol,
            cols = cols,
            rows = rows,
            revision = revision,
        )
    }

    private fun renderRow(row: Array<Cell>, cursorAtCol: Int): AnnotatedString {
        return buildAnnotatedString {
            var lastStyledCol = -1
            for (c in row.indices.reversed()) {
                val cell = row[c]
                if (cell.ch != ' ' || cell.bg != Color.Transparent || cell.inverse || c == cursorAtCol) {
                    lastStyledCol = c
                    break
                }
            }
            val endCol = max(lastStyledCol, if (cursorAtCol >= 0) cursorAtCol else -1)
            for (c in 0..endCol) {
                val cell = row[c]
                val isCursor = c == cursorAtCol
                val fg = when {
                    isCursor -> Color.Black
                    cell.inverse -> if (cell.bg == Color.Transparent) Color.Black else cell.bg
                    else -> cell.fg
                }
                val bg = when {
                    isCursor -> Color.White
                    cell.inverse -> cell.fg
                    else -> cell.bg
                }
                val style = SpanStyle(
                    color = fg,
                    background = bg,
                    fontWeight = if (cell.bold) FontWeight.Bold else FontWeight.Normal,
                )
                pushStyle(style)
                append(cell.ch)
                pop()
            }
        }
    }

    companion object {
        private const val MAX_SCROLLBACK = 300
        private val DEFAULT_FG = Color(0xFFE6EDF3)

        private val ANSI_COLORS = listOf(
            Color(0xFF000000), // Black
            Color(0xFFEF4444), // Red
            Color(0xFF22C55E), // Green
            Color(0xFFEAB308), // Yellow
            Color(0xFF3B82F6), // Blue
            Color(0xFFA855F7), // Magenta
            Color(0xFF06B6D4), // Cyan
            Color(0xFFE5E7EB), // White
        )

        private val ANSI_BRIGHT_COLORS = listOf(
            Color(0xFF6B7280),
            Color(0xFFF87171),
            Color(0xFF4ADE80),
            Color(0xFFFACC15),
            Color(0xFF60A5FA),
            Color(0xFFC084FC),
            Color(0xFF22D3EE),
            Color(0xFFFFFFFF),
        )

        private fun xterm256Color(idx: Int): Color {
            return when {
                idx < 8 -> ANSI_COLORS[idx]
                idx < 16 -> ANSI_BRIGHT_COLORS[idx - 8]
                idx < 232 -> {
                    val v = idx - 16
                    val r = (v / 36) * 51
                    val g = ((v % 36) / 6) * 51
                    val b = (v % 6) * 51
                    Color(r, g, b)
                }
                else -> {
                    val gray = 8 + (idx - 232) * 10
                    Color(gray, gray, gray)
                }
            }
        }
    }
}
