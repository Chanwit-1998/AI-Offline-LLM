package com.druk.ai_offline_llm.termux

import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream
import java.util.Properties

object TermuxSshTester {
    suspend fun testConnection(
        host: String,
        port: Int,
        username: String,
        password: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        var session: Session? = null
        var channel: ChannelExec? = null
        try {
            val jsch = JSch()
            session = jsch.getSession(username.trim(), host.trim(), port).apply {
                if (password.isNotEmpty()) setPassword(password)
                setConfig(Properties().apply {
                    put("StrictHostKeyChecking", "no")
                    put("PreferredAuthentications", "password,keyboard-interactive,publickey")
                })
                timeout = 8000
                connect(8000)
            }
            channel = (session.openChannel("exec") as ChannelExec).apply {
                setCommand("whoami && uname -m")
                inputStream = null
                connect(5000)
            }
            val output = channel.inputStream.bufferedReader().readText().trim()
            Result.success(output.ifEmpty { "Connected to $username@$host:$port" })
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching { channel?.disconnect() }
            runCatching { session?.disconnect() }
        }
    }
}

class TermuxShellSession {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var session: Session? = null
    private var channel: ChannelShell? = null
    private var outputStream: OutputStream? = null
    private var readerJob: Job? = null

    private var ptyCols = 60
    private var ptyRows = 30
    private val terminalBuffer = Vt100TerminalBuffer(ptyCols, ptyRows)

    private val _snapshot = MutableStateFlow(terminalBuffer.snapshot())
    val snapshot: StateFlow<TerminalSnapshot> = _snapshot.asStateFlow()

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _isConnecting = MutableStateFlow(false)
    val isConnecting: StateFlow<Boolean> = _isConnecting.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    suspend fun connect(
        host: String,
        port: Int,
        username: String,
        password: String,
        initialCommand: String? = null,
    ) {
        if (_isConnecting.value) return
        disconnect()
        _isConnecting.value = true
        _errorMessage.value = null
        terminalBuffer.feed("[Connecting to $username@$host:$port...]\r\n")
        _snapshot.value = terminalBuffer.snapshot()

        withContext(Dispatchers.IO) {
            try {
                val jsch = JSch()
                val s = jsch.getSession(username.trim(), host.trim(), port).apply {
                    if (password.isNotEmpty()) setPassword(password)
                    setConfig(Properties().apply {
                        put("StrictHostKeyChecking", "no")
                        put("PreferredAuthentications", "password,keyboard-interactive,publickey")
                    })
                    timeout = 10000
                    connect(10000)
                }
                val ch = (s.openChannel("shell") as ChannelShell).apply {
                    setPtyType("xterm-256color")
                    setPtySize(ptyCols, ptyRows, 0, 0)
                    connect(5000)
                }
                session = s
                channel = ch
                outputStream = ch.outputStream
                _isConnected.value = true
                _isConnecting.value = false

                startReading(ch.inputStream)

                if (!initialCommand.isNullOrBlank()) {
                    sendCommand(initialCommand)
                }
            } catch (e: Exception) {
                _isConnected.value = false
                _isConnecting.value = false
                val msg = e.message ?: e.javaClass.simpleName
                _errorMessage.value = msg
                terminalBuffer.feed("\r\n[Connection failed: $msg]\r\n")
                _snapshot.value = terminalBuffer.snapshot()
            }
        }
    }

    private fun startReading(inputStream: InputStream) {
        readerJob?.cancel()
        readerJob = scope.launch {
            val buffer = ByteArray(8192)
            try {
                while (true) {
                    val bytesRead = inputStream.read(buffer)
                    if (bytesRead <= 0) break
                    val chunk = String(buffer, 0, bytesRead, Charsets.UTF_8)
                    terminalBuffer.feed(chunk)
                    _snapshot.value = terminalBuffer.snapshot()
                }
            } catch (_: Exception) {
                // Stream closed on disconnect
            } finally {
                _isConnected.value = false
            }
        }
    }

    fun resizePty(cols: Int, rows: Int) {
        val c = cols.coerceIn(20, 240)
        val r = rows.coerceIn(10, 120)
        if (c == ptyCols && r == ptyRows) return
        ptyCols = c
        ptyRows = r
        terminalBuffer.resize(c, r)
        _snapshot.value = terminalBuffer.snapshot()
        val ch = channel ?: return
        scope.launch {
            runCatching { ch.setPtySize(c, r, 0, 0) }
        }
    }

    fun sendRaw(text: String) {
        val os = outputStream ?: return
        scope.launch {
            runCatching {
                os.write(text.toByteArray(Charsets.UTF_8))
                os.flush()
            }.onFailure { e ->
                _errorMessage.value = e.message
                _isConnected.value = false
            }
        }
    }

    fun sendCommand(command: String) {
        sendRaw(command + "\r")
    }

    fun sendCtrlC() {
        sendRaw("\u0003")
    }

    fun clearOutput() {
        terminalBuffer.clear()
        _snapshot.value = terminalBuffer.snapshot()
    }

    fun disconnect() {
        readerJob?.cancel()
        readerJob = null
        runCatching { outputStream?.close() }
        runCatching { channel?.disconnect() }
        runCatching { session?.disconnect() }
        outputStream = null
        channel = null
        session = null
        _isConnected.value = false
        _isConnecting.value = false
    }
}
