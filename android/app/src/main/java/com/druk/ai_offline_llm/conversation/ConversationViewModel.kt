package com.druk.ai_offline_llm.conversation

import com.druk.ai_offline_llm.music.MusicRepository

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.text.format.Formatter
import androidx.annotation.MainThread
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.Observer
import androidx.lifecycle.switchMap
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import com.druk.ai_offline_llm.App
import com.druk.ai_offline_llm.cartridge.CartridgeManager
import com.druk.ai_offline_llm.data.ChatSessionEntity
import com.druk.ai_offline_llm.data.ConversationMetadata
import com.druk.ai_offline_llm.data.RagDocumentEntity
import com.druk.ai_offline_llm.data.SystemPromptEntity
import com.druk.ai_offline_llm.dictation.DictationController
import com.druk.ai_offline_llm.download.DownloadRepository
import com.druk.ai_offline_llm.inference.ModelRuntime
import com.druk.ai_offline_llm.models.DeviceCapability
import com.druk.ai_offline_llm.models.ModelInfo
import com.druk.ai_offline_llm.models.ModelInfoProvider
import com.druk.ai_offline_llm.models.ModelWithStatus
import com.druk.ai_offline_llm.models.ThinkingMode
import com.druk.ai_offline_llm.models.resolveCapabilities
import com.druk.ai_offline_llm.rag.DocumentTextExtractor
import com.druk.ai_offline_llm.rag.DocumentTextExtractors
import com.druk.ai_offline_llm.rag.RagPromptBuilder
import com.druk.ai_offline_llm.rag.RagRepository
import com.druk.ai_offline_llm.storage.StoragePreferences
import com.druk.ai_offline_llm.storage.StorageRepository
import com.druk.ai_offline_llm.tools.BuiltInOfflineTools
import com.druk.ai_offline_llm.tools.createDefault
import com.druk.llamacpp.InferenceLimits
import com.druk.llamacpp.InferenceState
import com.druk.llamacpp.LlamaCpp
import com.druk.llamacpp.tools.ToolRegistry
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

class ConversationViewModel(val app: Application) : AndroidViewModel(app) {

    private val llamaCpp: LlamaCpp? = (app as? App)?.llamaCpp

    private val imageStore = ChatImageStore(app)
    private val preambleCache = PreambleCacheManager(app.filesDir)
    private val notifications = InferenceNotificationUpdater(app, llamaCpp)

    private val _isGenerating = MutableLiveData(false)
    private val _isModelReady = MutableLiveData(false)
    private val _modelLoadingProgress = MutableLiveData(0f)
    private val _loadedModel = MutableLiveData<ModelInfo?>(null)
    private val _onlineModeEnabled = MutableLiveData(OnlineApiPrefsStore.isOnlineModeEnabled(app))
    val onlineModeEnabled: LiveData<Boolean> = _onlineModeEnabled
    private val _activeOnlineProvider = MutableLiveData(OnlineApiPrefsStore.getActiveProvider(app))
    val activeOnlineProvider: LiveData<OnlineProvider> = _activeOnlineProvider
    private val _onlineWebSearchEnabled = MutableLiveData(OnlineApiPrefsStore.isWebSearchEnabled(app))
    val onlineWebSearchEnabled: LiveData<Boolean> = _onlineWebSearchEnabled
    private val _onlinePromptCacheEnabled = MutableLiveData(OnlineApiPrefsStore.isPromptCacheEnabled(app))
    val onlinePromptCacheEnabled: LiveData<Boolean> = _onlinePromptCacheEnabled
    private val _onlineAttachedFiles = MutableLiveData<List<OnlineAttachedFile>>(emptyList())
    val onlineAttachedFiles: LiveData<List<OnlineAttachedFile>> = _onlineAttachedFiles
    private val _onlineCacheStats = MutableLiveData(OnlinePromptCache.getStats())
    val onlineCacheStats: LiveData<OnlinePromptCache.CacheStats> = _onlineCacheStats
    @Volatile
    private var bypassNextOnlineCache: Boolean = false
    private val _loadedModelStatus = MutableLiveData<String?>(null)

    private val _models = MutableLiveData<List<ModelWithStatus>>(emptyList())
    private val _supportsThinking = MutableLiveData(false)
    private val _thinkingEnabled = MutableLiveData(false)
    // Distinct from supportsThinking: a model can think (so the budget applies)
    // while the on/off switch is meaningless because it always reasons.
    private val _thinkingToggleable = MutableLiveData(false)
    private val _generationParams = MutableLiveData(GenerationParams())
    private val _maxContextSize = MutableLiveData(4096)
    private val _sessionModelHint = MutableLiveData<Pair<String, String>?>(null) // (modelName, modelFilename)
    // Set when a vision-capable model loads without its image module (mmproj),
    // offering a one-time download. Carries the model so the tap can fetch it.
    private val _visionModuleHint = MutableLiveData<ModelInfo?>(null)
    private val _supportsVision = MutableLiveData(false)
    private val _supportsToolCalling = MutableLiveData(false)
    private val _toolEnabledStates = MutableLiveData<Map<String, Boolean>>(emptyMap())
    val toolRegistry = ToolRegistry.createDefault(app)
    val toolEnabledStates: LiveData<Map<String, Boolean>> = _toolEnabledStates
    private val _systemPrompt = MutableLiveData("")
    private val _systemPromptId = MutableLiveData<String?>(null)

    /**
     * One-shot user-facing error messages (e.g. "message too long").
     * The UI shows a Toast and resets to null via [consumeUserError].
     */
    private val _userError = MutableLiveData<String?>(null)

    /** One-shot informational message (e.g. "Branched into a new chat"). */
    private val _notice = MutableLiveData<String?>(null)
    val notice: LiveData<String?> = _notice

    @MainThread
    fun consumeNotice() {
        _notice.value = null
    }

    /**
     * Set when [loadModel] hits the RAM-fit gate. The UI surfaces a
     * confirmation dialog so the user can override and load anyway.
     * Carries the (modelInfo, neededRam, totalRam) tuple so the dialog
     * can show concrete numbers without re-querying.
     */
    private val _pendingRamWarning = MutableLiveData<RamWarning?>(null)

    /**
     * Set when the native loader returns null — the GGUF is corrupt,
     * unreadable, or uses an architecture this build of llama.cpp
     * doesn't recognize. The UI surfaces a one-shot AlertDialog and
     * resets to null via [consumeModelLoadError].
     */
    private val _modelLoadError = MutableLiveData<String?>(null)

    private val storagePreferences = StoragePreferences(app)
    val storageRepository = StorageRepository(app, storagePreferences)

    /**
     * Translates engine lifecycle events into this ViewModel's LiveData.
     * Callbacks arrive from background dispatchers — postValue only.
     */
    private val runtimeListener = object : ModelRuntime.Listener {
        override fun onLoadProgress(progress: Float) {
            _modelLoadingProgress.postValue(progress)
        }

        override fun onLoadStatus(status: String?) {
            _loadedModelStatus.postValue(status)
        }

        override fun onModelResolved(model: ModelInfo) {
            _loadedModel.postValue(model)
            _thinkingEnabled.postValue(false)
            _supportsThinking.postValue(false)
            _thinkingToggleable.postValue(false)
            _supportsVision.postValue(false)
        }

        override fun onVisionModuleHint(model: ModelInfo?) {
            _visionModuleHint.postValue(model)
        }

        override fun onMaxContextSize(maxContextSize: Int) {
            _maxContextSize.postValue(maxContextSize)
        }

        override fun onGenerationParams(params: GenerationParams) {
            _generationParams.postValue(params)
        }

        override fun onSystemPromptReset() {
            _systemPrompt.postValue("")
            _systemPromptId.postValue(null)
        }

        override fun onSystemPromptResolved(promptId: String?, text: String) {
            _systemPromptId.postValue(promptId)
            _systemPrompt.postValue(text)
        }

        override fun onCapabilities(
            model: ModelInfo,
            thinking: Boolean,
            vision: Boolean,
            toolCalling: Boolean,
        ) {
            // The template's flag is the fallback; measured behaviour wins where
            // we have it. Without this the toggle appears for models that never
            // think, and offers "off" to models that always do.
            val mode = model.thinkingMode
            val canThink = when (mode) {
                ThinkingMode.NONE -> false
                ThinkingMode.OPTIONAL, ThinkingMode.ALWAYS -> true
                ThinkingMode.UNKNOWN -> thinking
            }
            _supportsThinking.postValue(canThink)
            // Only offer the switch when turning it off actually does something.
            _thinkingToggleable.postValue(canThink && mode != ThinkingMode.ALWAYS)
            // A model that always reasons is shown as thinking, not as "off".
            if (mode == ThinkingMode.ALWAYS) _thinkingEnabled.postValue(true)
            _supportsVision.postValue(vision)
            _supportsToolCalling.postValue(toolCalling)
            if (toolCalling) {
                val states = mutableMapOf<String, Boolean>()
                for (tool in toolRegistry.getAllTools()) {
                    // Per-model override wins, else the global default.
                    val enabled = storagePreferences.isModelToolEnabled(
                        model.filename,
                        tool.name,
                    )
                    toolRegistry.setToolEnabled(tool.name, enabled)
                    states[tool.name] = enabled
                }
                _toolEnabledStates.postValue(states)
            } else {
                _toolEnabledStates.postValue(emptyMap())
            }
            _sessionModelHint.postValue(null)
        }

        override fun onModelReady(model: ModelInfo) {
            _isModelReady.postValue(true)
            // Update session model info if we have an active session
            val sessionId = _currentSessionId.value
            if (sessionId != null) {
                viewModelScope.launch {
                    sessionStore.updateSessionModel(sessionId, model.filename, model.name)
                }
            }
        }

        override fun onModelLoadFailed(modelName: String) {
            _modelLoadError.postValue(
                app.getString(
                    com.druk.ai_offline_llm.R.string.model_load_failed_message,
                    modelName,
                )
            )
        }

        override fun onUserError(message: String) {
            _userError.postValue(message)
        }
    }
    private val runtime = ModelRuntime(
        app,
        llamaCpp,
        (app as? App)?.inferenceClient,
        storageRepository,
        storagePreferences,
        notifications,
        runtimeListener,
    )

    /** Voice dictation via Android SpeechRecognizer. */
    val dictation = DictationController(
        app,
        viewModelScope,
    )

    /**
     * Translates generation-turn events into uiState mutations and
     * persistence. Streaming callbacks arrive from background threads.
     */
    private val generationListener = object : GenerationCoordinator.Listener {
        override fun onToolStatesHydrated(states: Map<String, Boolean>) {
            _toolEnabledStates.postValue(states)
        }

        override fun onAssistantDelta(
            text: String,
            thinkingTokens: Int,
            responseTokens: Int,
            thinkingJustStarted: Boolean,
        ) {
            Snapshot.withMutableSnapshot {
                if (thinkingJustStarted) {
                    uiState.markThinkingStarted()
                }
                uiState.updateLastMessage(
                    text,
                    thinkingTokens = thinkingTokens,
                    responseTokens = responseTokens,
                )
            }
        }

        override fun onToolCalls(infos: List<ToolCallInfo>) {
            Snapshot.withMutableSnapshot {
                uiState.addToolCallsToLastMessage(infos)
            }
        }

        override fun onThinkingRestarted() {
            Snapshot.withMutableSnapshot {
                uiState.markThinkingStarted()
            }
        }

        override fun onTurnAborted(messageId: Long) {
            Snapshot.withMutableSnapshot {
                // Drop the empty assistant placeholder so the chat
                // doesn't sit forever on a half-blank bubble.
                if (uiState.messages.lastOrNull()?.id == messageId) {
                    uiState.removeLastMessage()
                }
            }
            _isGenerating.postValue(false)
        }

        override fun onUserError(message: String) {
            _userError.postValue(message)
        }

        override suspend fun onTurnFinished(
            ourJob: Job?,
            messageId: Long,
            sessionId: String,
            totalTokens: Int,
        ) {
            val supersededByNewer = runtime.generatingJob !== ourJob
            val last = uiState.messages.lastOrNull()
            val stillOurMessage = last != null &&
                last.author == "Assistant" &&
                last.id == messageId
            if (supersededByNewer || !stillOurMessage) {
                return
            }

            Snapshot.withMutableSnapshot {
                uiState.finalizeLastMessage()
            }
            _isGenerating.postValue(false)
            val readyBody = (uiState.messages.lastOrNull()
                ?.takeIf { it.author == "Assistant" }
                ?.content
                ?.let { stripThinkTags(it) })
                ?.takeIf { it.isNotBlank() }
            notifications.update(
                com.druk.ai_offline_llm.R.string.inference_notification_ready_title,
                notifications.tokensLine(totalTokens),
                actionBody = readyBody,
            )

            if (storagePreferences.soundOnCompletion &&
                readyBody != null &&
                (app as? App)?.isAppInForeground == false
            ) {
                com.druk.ai_offline_llm.inference.ResponseSound.playIfAudible(app)
            }

            val assistantMessage = uiState.messages.lastOrNull()
            if (assistantMessage != null && assistantMessage.author == "Assistant") {
                val lastUser = uiState.messages.lastOrNull { it.author.equals("User", true) }?.content
                maybeAttachZipFromAssistant(sessionId, assistantMessage.id, lastUser)
                val toSave = uiState.messages.lastOrNull() ?: assistantMessage
                try {
                    sessionStore.persistMessage(sessionId, toSave, toSave.attachmentPath ?: toSave.imagePath)
                    sessionStore.touchSessionTimestamp(sessionId)
                    persistConversationMetadata(sessionId)
                } catch (_: Throwable) {
                    // best-effort
                }
            }
        }
    }

    private val generation = GenerationCoordinator(
        app,
        runtime,
        toolRegistry,
        storagePreferences,
        notifications,
        imageStore,
        preambleCache,
        generationListener,
    )

    val isGenerating: LiveData<Boolean> = _isGenerating
    val isModelReady: LiveData<Boolean> = _isModelReady
    val modelLoadingProgress: LiveData<Float> = _modelLoadingProgress
    val loadedModel: LiveData<ModelInfo?> = _loadedModel
    val loadedModelStatus: LiveData<String?> = _loadedModelStatus
    val models: LiveData<List<ModelWithStatus>> = _models
    val supportsThinking: LiveData<Boolean> = _supportsThinking
    val thinkingEnabled: LiveData<Boolean> = _thinkingEnabled
    val thinkingToggleable: LiveData<Boolean> = _thinkingToggleable
    val generationParams: LiveData<GenerationParams> = _generationParams
    val maxContextSize: LiveData<Int> = _maxContextSize
    val sessionModelHint: LiveData<Pair<String, String>?> = _sessionModelHint
    val visionModuleHint: LiveData<ModelInfo?> = _visionModuleHint
    val supportsVision: LiveData<Boolean> = _supportsVision
    val supportsToolCalling: LiveData<Boolean> = _supportsToolCalling
    val systemPrompt: LiveData<String> = _systemPrompt
    val systemPromptId: LiveData<String?> = _systemPromptId
    val userError: LiveData<String?> = _userError
    val pendingRamWarning: LiveData<RamWarning?> = _pendingRamWarning
    val modelLoadError: LiveData<String?> = _modelLoadError

    @MainThread
    fun consumeUserError() {
        _userError.value = null
    }

    @MainThread
    fun consumeModelLoadError() {
        _modelLoadError.value = null
    }

    @MainThread
    fun dismissRamWarning() {
        _pendingRamWarning.value = null
    }

    @MainThread
    fun confirmLoadDespiteRamWarning() {
        val pending = _pendingRamWarning.value ?: return
        _pendingRamWarning.value = null
        loadModel(pending.modelInfo, forceLoad = true)
    }

    val uiState = ConversationUiState(
        initialMessages = emptyList()
    )

    // Session persistence
    private val sessionStore = ChatSessionStore(
        (app as? App)?.chatRepository,
        (app as? App)?.systemPromptRepository,
        imageStore,
    )
    private val _currentSessionId = MutableLiveData<String?>(null)
    val currentSessionId: LiveData<String?> = _currentSessionId
    val sessions: LiveData<List<ChatSessionEntity>> = sessionStore.allSessions()

    val recentSystemPrompts: LiveData<List<SystemPromptEntity>> =
        _loadedModel.switchMap { model ->
            sessionStore.recentSystemPromptsForModel(model?.filename)
        }

    // ── Document (RAG) attachments ───────────────────────────────────────
    private val ragRepository: RagRepository? = (app as? App)?.ragRepository

    val sessionDocuments: LiveData<List<RagDocumentEntity>> =
        _currentSessionId.switchMap { id ->
            val rag = ragRepository
            if (id == null || rag == null) MutableLiveData(emptyList())
            else rag.observeDocuments(id)
        }

    data class PendingDocument(
        val uri: Uri,
        val displayName: String,
        val mimeType: String?,
        val sizeBytes: Long,
    )

    private val _embeddingModelPrompt = MutableLiveData<PendingDocument?>(null)
    val embeddingModelPrompt: LiveData<PendingDocument?> = _embeddingModelPrompt

    private var pendingDocument: PendingDocument? = null
    private var embeddingDownloadLiveData: LiveData<List<WorkInfo>>? = null
    private val embeddingDownloadObserver = Observer<List<WorkInfo>> { infos ->
        when (infos.firstOrNull()?.state) {
            WorkInfo.State.SUCCEEDED -> {
                stopObservingEmbeddingDownload()
                val doc = pendingDocument
                pendingDocument = null
                if (doc != null) {
                    viewModelScope.launch { startIndexing(doc) }
                }
            }
            WorkInfo.State.FAILED, WorkInfo.State.CANCELLED -> {
                stopObservingEmbeddingDownload()
                pendingDocument = null
                _userError.value =
                    app.getString(com.druk.ai_offline_llm.R.string.document_embedding_download_failed)
            }
            else -> {}
        }
    }

    private val sessionCreateMutex = Mutex()

    init {
        runtime.initialSystemPromptResolver = { resolveInitialSystemPrompt(it) }
        if (_onlineModeEnabled.value == true) {
            val cfg = OnlineApiPrefsStore.getActiveConfig(app)
            _activeOnlineProvider.value = cfg.provider
            _loadedModelStatus.value = if (cfg.isConfigured) {
                "Online: ${cfg.provider.displayName} (${cfg.model})"
            } else {
                "Online: ${cfg.provider.displayName} (ยังไม่ตั้งค่า API Key)"
            }
            _isModelReady.value = cfg.isConfigured
            _supportsVision.value = true
        }

        val client = (app as? App)?.inferenceClient
        if (client != null) {
            viewModelScope.launch {
                client.state.collect { s ->
                    if (s is InferenceState.Crashed) onInferenceCrashed()
                }
            }
        }

        ragRepository?.let { rag ->
            viewModelScope.launch {
                rag.indexingFailures.collect { failure ->
                    _userError.postValue(app.getString(documentErrorRes(failure.reasonCode)))
                }
            }
        }
    }

    private fun documentErrorRes(reasonCode: String): Int = when (reasonCode) {
        "ENCRYPTED" -> com.druk.ai_offline_llm.R.string.document_error_encrypted
        "NO_TEXT" -> com.druk.ai_offline_llm.R.string.document_error_no_text
        "TOO_LARGE" -> com.druk.ai_offline_llm.R.string.document_too_large
        "UNSUPPORTED" -> com.druk.ai_offline_llm.R.string.document_unsupported_format
        "PARSE_FAILED" -> com.druk.ai_offline_llm.R.string.document_error_parse_failed
        else -> com.druk.ai_offline_llm.R.string.document_error_embedding
    }

    private fun onInferenceCrashed() {
        _isModelReady.value = false
        _isGenerating.value = false

        val snapshot = runtime.crashSnapshot()

        viewModelScope.launch {
            if (!runtime.recoverFromCrash(snapshot)) {
                return@launch
            }

            _loadedModelStatus.value = app.getString(
                com.druk.ai_offline_llm.R.string.inference_engine_crashed,
            )
            Snapshot.withMutableSnapshot {
                val last = uiState.messages.lastOrNull()
                if (last != null && last.author == "Assistant" && last.responseStartTimeMs > 0) {
                    val suffix = "\n\n_${app.getString(com.druk.ai_offline_llm.R.string.inference_engine_crashed)}_"
                    uiState.updateLastMessage(
                        last.content + suffix,
                        thinkingTokens = last.thinkingTokens,
                        responseTokens = last.responseTokens,
                    )
                }
                uiState.finalizeLastMessage()
            }
        }
    }

    override fun onCleared() {
        stopObservingEmbeddingDownload()
        runtime.shutdown()
        super.onCleared()
    }

    @MainThread
    fun loadModelList() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val modelFiles = storageRepository.getModelFiles()
                val downloadedFilenames = modelFiles.map { it.name }.toSet()
                val customModels = modelFiles
                    .filter { it.name !in ModelInfoProvider.knownFilenames }
                    .mapNotNull { file ->
                        val cached = storagePreferences.getCustomModelMetadata(file.name)
                            ?: return@mapNotNull null
                        if (!cached.second) return@mapNotNull null
                        ModelInfoProvider.createCustomModelInfo(file.name, cached.first, file.sizeBytes)
                    }
                _models.postValue(
                    ModelInfoProvider.getModelsWithStatus(downloadedFilenames, customModels)
                        .map { it.copy(model = it.model.resolveCapabilities(storagePreferences)) }
                )
            }
        }
    }

    @MainThread
    fun loadModel(modelInfo: ModelInfo, forceLoad: Boolean = false) {
        if (llamaCpp == null) return

        _visionModuleHint.value = null

        viewModelScope.launch {
            val repackEnabled = storagePreferences.repackEnabled
            val modelFiles = withContext(Dispatchers.IO) { storageRepository.getModelFiles() }
            val fileSizeBytes = modelFiles.find { it.name == modelInfo.filename }?.sizeBytes ?: 0L
            val model = ModelInfoProvider.resolveMmproj(
                modelInfo,
                modelFiles.map { it.name }.toSet(),
            )
            val totalRamBytes = DeviceCapability.totalRamBytes(app)
            val exceedsRam = DeviceCapability.exceedsRamBudget(fileSizeBytes, totalRamBytes)
            if (!forceLoad && exceedsRam && repackEnabled) {
                _pendingRamWarning.value = RamWarning(
                    modelInfo = modelInfo,
                    neededRam = Formatter.formatFileSize(app, fileSizeBytes),
                    totalRam = Formatter.formatFileSize(app, totalRamBytes),
                )
                return@launch
            }

            cancelAndJoinActiveGeneration()
            _isGenerating.postValue(false)
            _models.postValue(emptyList())
            _isModelReady.postValue(false)

            runtime.loadModel(model, disableRepack = !repackEnabled) { uiState.messages.toList() }
        }
    }

    private suspend fun cancelAndJoinActiveGeneration() {
        OnlineChatClient.cancelActiveRequest()
        runtime.cancelAndJoinGeneration()
    }

    private fun validateReplaySize(systemPrompt: String, messages: List<Message>): Boolean {
        return when (val result = HistoryReplay.validateReplaySize(systemPrompt, messages)) {
            HistoryReplay.ValidationResult.Ok -> true
            is HistoryReplay.ValidationResult.SystemPromptTooLarge -> {
                _userError.postValue(
                    app.getString(
                        com.druk.ai_offline_llm.R.string.system_prompt_too_large,
                        result.promptBytes / 1024,
                        result.maxBytes / 1024,
                    )
                )
                false
            }
            HistoryReplay.ValidationResult.MessageTooLarge -> {
                _userError.postValue(
                    app.getString(com.druk.ai_offline_llm.R.string.history_message_too_large)
                )
                false
            }
        }
    }

    @MainThread
    fun toggleThinking() {
        _thinkingEnabled.value = _thinkingEnabled.value != true
    }

    @MainThread
    fun updateGenerationParams(params: GenerationParams) {
        val oldParams = _generationParams.value ?: GenerationParams()
        val systemPrompt = _systemPrompt.value.orEmpty()

        val messagesToReplay = if (oldParams.contextSize != params.contextSize) {
            emptyList()
        } else {
            uiState.messages.toList()
        }
        if (runtime.model != null && !validateReplaySize(systemPrompt, messagesToReplay)) return

        _generationParams.value = params

        val modelFilename = _loadedModel.value?.filename
        if (modelFilename != null) {
            storagePreferences.setModelGenerationParams(modelFilename, params.toMap())
        }

        val sessionId = _currentSessionId.value
        if (sessionId != null) {
            viewModelScope.launch {
                sessionStore.updateSessionParams(sessionId, params)
            }
        }

        if (oldParams.contextSize != params.contextSize) {
            if (runtime.model == null) return
            viewModelScope.launch {
                cancelAndJoinActiveGeneration()
                _isGenerating.value = false

                _currentSessionId.value = null
                uiState.resetMessages()

                runtime.resetSessionForContextChange(params, systemPrompt)
            }
        } else {
            if (runtime.model == null) return
            viewModelScope.launch {
                cancelAndJoinActiveGeneration()
                _isGenerating.value = false
                val latestMessages = uiState.messages.toList()
                if (validateReplaySize(systemPrompt, latestMessages)) {
                    runtime.recreateSessionWithReplay(params, systemPrompt, latestMessages)
                }
            }
        }
    }
    @MainThread
    fun addMessage(message: Message, imageUri: Uri? = null) {
        if (_isGenerating.value == true) return
        val persistedImageFile = imageUri?.let { imageStore.persistImageFile(it) }
        startTurn(message, persistedImageFile)
    }

    @MainThread
    private fun startTurn(message: Message, persistedImageFile: File?) {
        val userMessage = if (persistedImageFile != null) {
            message.copy(
                imageUri = imageStore.imageContentUri(persistedImageFile),
                imagePath = persistedImageFile.absolutePath,
            )
        } else {
            message.copy(imageUri = null, imagePath = null)
        }

        val enableThinking = _thinkingEnabled.value == true && _onlineModeEnabled.value != true

        val sizeBytes = message.content.length * 2
        if (sizeBytes > InferenceLimits.MAX_PAYLOAD_BYTES) {
            _userError.postValue(
                app.getString(
                    com.druk.ai_offline_llm.R.string.message_too_large,
                    sizeBytes / 1024,
                    InferenceLimits.MAX_PAYLOAD_BYTES / 1024,
                )
            )
            return
        }

        Snapshot.withMutableSnapshot {
            uiState.addMessage(userMessage)
            val now = System.currentTimeMillis()
            uiState.addMessage(
                Message(
                    "Assistant",
                    "",
                    thinkingStartTimeMs = if (enableThinking) now else 0L,
                    responseStartTimeMs = now,
                )
            )
        }

        _isGenerating.postValue(true)
        val ourMessageId = uiState.messages.lastOrNull()?.id ?: -1L
        runtime.generatingJob = viewModelScope.launch {
            val ourJob = coroutineContext[Job]

            val sessionId = ensureSession(message)
            sessionStore.persistMessage(sessionId, userMessage, persistedImageFile?.absolutePath)

            if (_onlineModeEnabled.value == true) {
                val bypass = bypassNextOnlineCache
                bypassNextOnlineCache = false
                runOnlineChatTurn(
                    userText = message.content,
                    persistedImageFile = persistedImageFile,
                    messageId = ourMessageId,
                    sessionId = sessionId,
                    bypassCache = bypass,
                )
                return@launch
            }

            val hasDocs = try {
                ragRepository?.hasReadyDocuments(sessionId) == true
            } catch (_: Throwable) {
                false
            }

            val musicIntent = MusicRepository.parseMusicIntent(message.content)
            var effectiveSystemPrompt = _systemPrompt.value.orEmpty()

            if (musicIntent != null) {
                if (!MusicRepository.hasAudioPermission(app)) {
                    uiState.updateMessageContent(
                        ourMessageId,
                        "กรุณากดอนุญาตการเข้าถึงไฟล์เสียงด้านล่าง เพื่อเช็กจำนวนและรายชื่อเพลงในเครื่องครับ\n" +
                            MusicRepository.buildMarker(musicIntent.query),
                    )
                    uiState.finalizeLastMessage()
                    _isGenerating.postValue(false)
                    return@launch
                }

                val allTracks = MusicRepository.getAllTracks(app)
                val matchedTracks = if (musicIntent.query.isBlank()) {
                    allTracks
                } else {
                    MusicRepository.searchTracks(app, musicIntent.query)
                }

                if (runtime.session == null) {
                    val directReply = buildString {
                        if (!musicIntent.wantsTable) {
                            append("ในเครื่องมีเพลงทั้งหมด ${allTracks.size} เพลงครับ")
                        } else if (musicIntent.query.isBlank()) {
                            append("พบเพลงทั้งหมดในเครื่อง ${allTracks.size} เพลงครับ:\n")
                            append(MusicRepository.buildMarker(""))
                        } else {
                            append("พบเพลงที่ตรงกับ \"${musicIntent.query}\" ทั้งหมด ${matchedTracks.size} เพลง (จากทั้งหมด ${allTracks.size} เพลงในเครื่อง) ครับ:\n")
                            append(MusicRepository.buildMarker(musicIntent.query))
                        }
                    }
                    uiState.updateMessageContent(ourMessageId, directReply)
                    uiState.finalizeLastMessage()
                    _isGenerating.postValue(false)
                    return@launch
                }

                effectiveSystemPrompt = buildString {
                    if (effectiveSystemPrompt.isNotBlank()) {
                        append(effectiveSystemPrompt)
                        append("\n\n")
                    }
                    append("[ข้อมูลจริงจากเครื่องผู้ใช้ (MediaStore): ขณะนี้มีเพลงทั้งหมด ${allTracks.size} เพลง")
                    if (musicIntent.query.isNotBlank()) {
                        append(" และพบเพลงที่ตรงกับ \"${musicIntent.query}\" จำนวน ${matchedTracks.size} เพลง")
                    }
                    append(" จงตอบคำถามด้วยตัวเลขจริงนี้ให้กระชับเป็นภาษาไทย ห้ามคาดเดาตัวเลขเอง และห้ามพิมพ์รายชื่อเพลงเป็นตารางเอง]")
                }
            }

            generation.runTurn(
                content = buildWireContent(sessionId, message.content),
                enableThinking = enableThinking,
                persistedImageFile = persistedImageFile,
                modelFilename = _loadedModel.value?.filename,
                supportsToolCalling = _supportsToolCalling.value == true,
                supportsThinking = _supportsThinking.value == true,
                systemPrompt = effectiveSystemPrompt,
                messageId = ourMessageId,
                sessionId = sessionId,
                ourJob = ourJob,
                hasActiveDocuments = hasDocs,
            )

            if (musicIntent != null && musicIntent.wantsTable && ourJob?.isActive == true) {
                val currentContent = uiState.messages.lastOrNull { it.id == ourMessageId }?.content.orEmpty()
                if (MusicRepository.extractMarkerQuery(currentContent) == null) {
                    val marker = MusicRepository.buildMarker(musicIntent.query)
                    uiState.updateMessageContent(
                        ourMessageId,
                        if (currentContent.isBlank()) marker else "$currentContent\n$marker",
                    )
                }
            }
        }
    }

    @MainThread
    fun regenerate(assistantMessageId: Long) {
        val messages = uiState.messages.toList()
        val index = messages.indexOfFirst { it.id == assistantMessageId }
        ChatRewind.regenerate(messages, index)?.let { rewindAndResend(it) }
    }

    @MainThread
    fun editMessage(userMessageId: Long, newText: String) {
        val messages = uiState.messages.toList()
        val index = messages.indexOfFirst { it.id == userMessageId }
        if (messages.getOrNull(index)?.content == newText.trim()) {
            val reply = messages.getOrNull(index + 1)
            if (reply?.author == "Assistant") return regenerate(reply.id)
        }
        ChatRewind.edit(messages, index, newText)?.let { rewindAndResend(it) }
    }

    private fun rewindAndResend(plan: ChatRewind.Plan) {
        val rewind = plan.rewind ?: return
        val resend = plan.resend ?: return
        if (_isGenerating.value == true || (runtime.model == null && _onlineModeEnabled.value != true)) return
        val sizeBytes = resend.content.length * 2
        if (sizeBytes > InferenceLimits.MAX_PAYLOAD_BYTES) {
            _userError.postValue(
                app.getString(
                    com.druk.ai_offline_llm.R.string.message_too_large,
                    sizeBytes / 1024,
                    InferenceLimits.MAX_PAYLOAD_BYTES / 1024,
                )
            )
            return
        }
        val systemPrompt = _systemPrompt.value.orEmpty()
        if (!validateReplaySize(systemPrompt, plan.kept)) return
        val params = _generationParams.value ?: GenerationParams()
        val sessionId = _currentSessionId.value
        _isGenerating.value = true
        viewModelScope.launch {
            if (_onlineModeEnabled.value != true) {
                val ok = runtime.rewindSession(
                    rewind.turnIndex,
                    rewind.anchorText,
                    params,
                    systemPrompt,
                    plan.kept,
                )
                if (!ok) {
                    _isGenerating.value = false
                    return@launch
                }
            }
            if (sessionId != null) {
                sessionStore.truncateMessages(sessionId, plan.dropped, setOfNotNull(resend.imagePath))
            }
            if (_onlineModeEnabled.value == true) {
                bypassNextOnlineCache = true
            }
            uiState.setMessages(plan.kept)
            startTurn(resend, resend.imagePath?.let { File(it) })
        }
    }

    @MainThread
    fun branchFrom(assistantMessageId: Long) {
        if (_isGenerating.value == true) return
        val sourceId = _currentSessionId.value ?: return
        val messages = uiState.messages.toList()
        val index = messages.indexOfFirst { it.id == assistantMessageId }
        val plan = ChatRewind.branch(messages, index) ?: return
        val systemPrompt = _systemPrompt.value.orEmpty()
        val params = _generationParams.value ?: GenerationParams()
        _isGenerating.value = true
        viewModelScope.launch {
            try {
                val (branchId, kept) = sessionStore.branchSession(sourceId, plan.kept) { rootTitle, number ->
                    if (number == 1) {
                        app.getString(com.druk.ai_offline_llm.R.string.branch_title, rootTitle)
                    } else {
                        app.getString(com.druk.ai_offline_llm.R.string.branch_title_numbered, rootTitle, number)
                    }
                } ?: return@launch
                val rewind = plan.rewind
                if (rewind != null && runtime.model != null) {
                    runtime.rewindSession(rewind.turnIndex, rewind.anchorText, params, systemPrompt, kept)
                }
                _currentSessionId.value = branchId
                uiState.setMessages(kept)
                _notice.value = app.getString(com.druk.ai_offline_llm.R.string.branch_created)
            } finally {
                _isGenerating.value = false
            }
        }
    }

    private suspend fun ensureSession(firstUserMessage: Message): String =
        ensureSessionId(firstUserMessage.content.take(50))

    private suspend fun ensureSessionId(title: String): String = sessionCreateMutex.withLock {
        val existing = _currentSessionId.value
        if (existing != null) return existing

        val id = sessionStore.createSession(
            title,
            _loadedModel.value,
            _generationParams.value ?: GenerationParams(),
            _systemPrompt.value.orEmpty(),
        )
        withContext(Dispatchers.Main.immediate) { _currentSessionId.value = id }
        return id
    }

    private suspend fun buildWireContent(sessionId: String, userText: String): String {
        val enrichedPrompt = BuiltInOfflineTools.buildEnrichedPrompt(userText)
        val contextSize = _generationParams.value?.contextSize ?: 4096
        val totalBudget = minOf(
            RagPromptBuilder.budgetChars(contextSize),
            InferenceLimits.MAX_PAYLOAD_BYTES / 2 - enrichedPrompt.length - 500,
        )
        val prevUserTurn = uiState.messages
            .dropLast(2)
            .lastOrNull { it.author == "User" }
            ?.content
            ?.trim()
            ?.take(160)
        val retrievalQuery = if (!prevUserTurn.isNullOrEmpty() && userText.length < 80) {
            "$prevUserTurn $userText"
        } else {
            userText
        }
        val cartridgeEntries = if (totalBudget > 200) {
            runCatching {
                CartridgeManager.retrieveKnowledgeHybrid(
                    context = app,
                    query = userText,
                    maxChars = totalBudget / 2,
                    modelFilename = _loadedModel.value?.filename,
                    searchQuery = retrievalQuery,
                )
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val docChunks = try {
            val rag = ragRepository
            if (totalBudget > 200 && rag != null && rag.hasReadyDocuments(sessionId)) {
                rag.retrieve(sessionId, retrievalQuery)
            } else {
                emptyList()
            }
        } catch (_: Throwable) {
            emptyList()
        }
        if (cartridgeEntries.isEmpty() && docChunks.isEmpty()) return enrichedPrompt
        if (cartridgeEntries.isEmpty()) return RagPromptBuilder.build(enrichedPrompt, docChunks, totalBudget)

        val sb = StringBuilder(
            "Use the following reference knowledge to answer accurately. If not covered, say so clearly.\n\n"
        )
        for ((cartName, entry) in cartridgeEntries) {
            sb.append("[Knowledge Cartridge: ")
                .append(cartName)
                .append(" — ")
                .append(entry.topic)
                .append("]\n")
                .append(entry.content)
                .append("\n\n")
        }
        val rem = totalBudget - sb.length
        if (docChunks.isNotEmpty() && rem > 200) {
            sb.append(RagPromptBuilder.build(enrichedPrompt, docChunks, rem))
        } else {
            sb.append(enrichedPrompt)
        }
        return sb.toString()
    }

    private suspend fun persistConversationMetadata(sessionId: String) {
        sessionStore.persistWebLinks(sessionId, toolRegistry.webLinkStore.snapshot())
    }

    @MainThread
    fun loadSession(sessionId: String) {
        viewModelScope.launch {
            val uiMessages = sessionStore.loadSessionMessages(sessionId) ?: return@launch
            val sessionEntity = sessionStore.getSession(sessionId)

            val newSystemPrompt = sessionEntity?.systemPrompt ?: ""
            if (!validateReplaySize(newSystemPrompt, uiMessages)) {
                return@launch
            }

            cancelAndJoinActiveGeneration()
            _isGenerating.value = false

            _currentSessionId.value = sessionId

            toolRegistry.webLinkStore.clear()

            if (sessionEntity != null) {
                val params = GenerationParams(
                    contextSize = sessionEntity.contextSize,
                    temperature = sessionEntity.temperature,
                    topP = sessionEntity.topP,
                    repetitionPenalty = sessionEntity.repetitionPenalty,
                    topK = sessionEntity.topK,
                    minP = sessionEntity.minP,
                    seed = sessionEntity.seed,
                    thinkingBudget = sessionEntity.thinkingBudget,
                )
                _generationParams.value = params
                _systemPrompt.value = sessionEntity.systemPrompt
                val stored = sessionEntity.systemPrompt
                if (stored.isEmpty()) {
                    _systemPromptId.value = null
                } else {
                    val entity = sessionStore.findSystemPromptByText(stored)
                    _systemPromptId.value = entity?.id
                }

                toolRegistry.webLinkStore.restore(
                    ConversationMetadata.parse(sessionEntity.metadata)
                        .getStringMap(ConversationMetadata.KEY_WEB_LINKS)
                )
            }

            if (sessionEntity != null &&
                sessionEntity.modelFilename.isNotEmpty() &&
                sessionEntity.modelFilename != _loadedModel.value?.filename
            ) {
                _sessionModelHint.value = Pair(sessionEntity.modelName, sessionEntity.modelFilename)
            } else {
                _sessionModelHint.value = null
            }

            uiState.setMessages(uiMessages)

            if (runtime.model != null) {
                val systemPrompt = _systemPrompt.value.orEmpty()
                val params = _generationParams.value ?: GenerationParams()
                runtime.recreateSessionWithReplay(params, systemPrompt, uiMessages)
            }
        }
    }
    private suspend fun resetActiveChatState() {
        cancelAndJoinActiveGeneration()
        _isGenerating.value = false

        _currentSessionId.value = null
        _sessionModelHint.value = null
        _onlineAttachedFiles.value = emptyList()
        uiState.resetMessages()
        toolRegistry.webLinkStore.clear()

        runtime.resetSessionDestroyFirst(
            _generationParams.value ?: GenerationParams(),
            _systemPrompt.value.orEmpty(),
        )
    }

    @MainThread
    fun newConversation() {
        viewModelScope.launch {
            resetActiveChatState()
        }
    }

    @MainThread
    fun applySystemPrompt(promptId: String?, text: String) {
        val current = _systemPrompt.value.orEmpty()
        val currentId = _systemPromptId.value
        if (current == text && currentId == promptId) return

        val messages = uiState.messages.toList()
        if (!validateReplaySize(text, messages)) return

        _systemPrompt.value = text
        _systemPromptId.value = promptId
        _loadedModel.value?.filename?.let { fn ->
            storagePreferences.setModelSystemPromptId(fn, promptId)
            storagePreferences.setModelCustomPromptText(
                fn,
                if (promptId == null && text.isNotBlank()) text else null,
            )
        }

        val sessionId = _currentSessionId.value
        if (sessionId != null) {
            viewModelScope.launch {
                sessionStore.updateSessionSystemPrompt(sessionId, text)
            }
        }

        if (promptId != null) {
            val modelFilename = _loadedModel.value?.filename
            if (!modelFilename.isNullOrEmpty()) {
                viewModelScope.launch {
                    sessionStore.touchSystemPromptUsage(promptId, modelFilename)
                }
            }
        }

        if (runtime.model == null) return
        val params = _generationParams.value ?: GenerationParams()
        viewModelScope.launch {
            cancelAndJoinActiveGeneration()
            _isGenerating.value = false
            val latestMessages = uiState.messages.toList()
            if (validateReplaySize(text, latestMessages)) {
                runtime.recreateSessionWithReplay(
                    params,
                    text,
                    latestMessages,
                    catchPayloadTooLargeOnCreate = true,
                )
            }
        }
    }

    @MainThread
    fun clearSystemPrompt() = applySystemPrompt(null, "")

    @MainThread
    fun updateLinkedSystemPrompt(text: String) {
        val trimmed = text.trim()
        val id = _systemPromptId.value
        if (id == null || !sessionStore.systemPromptsAvailable) {
            applySystemPrompt(null, trimmed)
            return
        }
        viewModelScope.launch {
            if (!sessionStore.updateSystemPromptText(id, trimmed)) return@launch
            applySystemPrompt(id, trimmed)
        }
    }

    @MainThread
    fun createAndApplySystemPrompt(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        if (!sessionStore.systemPromptsAvailable) {
            applySystemPrompt(null, trimmed)
            return
        }
        viewModelScope.launch {
            val entity = sessionStore.createSystemPrompt(trimmed) ?: return@launch
            applySystemPrompt(entity.id, entity.text)
        }
    }

    @MainThread
    fun renameSession(sessionId: String, newTitle: String) {
        viewModelScope.launch {
            sessionStore.renameSession(sessionId, newTitle)
        }
    }

    @MainThread
    fun pinSession(sessionId: String, pinned: Boolean) {
        viewModelScope.launch {
            sessionStore.pinSession(sessionId, pinned)
        }
    }

    @MainThread
    fun deleteSession(sessionId: String) {
        viewModelScope.launch {
            val isDeletingCurrent = _currentSessionId.value == sessionId
            sessionStore.deleteSession(sessionId)
            if (isDeletingCurrent) {
                resetActiveChatState()
            }
        }
    }

    @MainThread
    fun cancelGeneration() {
        if (_onlineModeEnabled.value == true) {
            OnlineChatClient.cancelActiveRequest()
        }
        runtime.generatingJob?.cancel()
    }

    fun dismissSessionModelHint() {
        _sessionModelHint.value = null
    }

    fun dismissVisionModuleHint() {
        _visionModuleHint.value = null
    }

    @MainThread
    fun downloadVisionModule() {
        val model = _visionModuleHint.value ?: return
        _visionModuleHint.value = null
        val storageUri = storageRepository.getStorageUri()
        if (storageUri == null) {
            android.util.Log.w("ConversationViewModel", "downloadVisionModule: storage not configured")
            return
        }
        DownloadRepository(app).startMmprojDownload(model, storageUri)
    }

    fun attachDocument(uri: Uri) {
        if (_onlineModeEnabled.value == true) {
            viewModelScope.launch {
                val doc = withContext(Dispatchers.IO) {
                    try {
                        app.contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION,
                        )
                    } catch (_: SecurityException) {
                    }
                    resolveDocumentMeta(uri)
                }
                if (doc == null) {
                    _userError.value = app.getString(com.druk.ai_offline_llm.R.string.document_open_failed)
                    return@launch
                }
                val readResult = withContext(Dispatchers.IO) {
                    OnlineDocumentReader.readFromUri(app, uri, doc.displayName, doc.mimeType)
                }
                readResult.onSuccess { attached ->
                    val updated = _onlineAttachedFiles.value.orEmpty()
                        .filterNot { it.displayName == attached.displayName } + attached
                    _onlineAttachedFiles.value = updated
                    _notice.value = "แนบไฟล์: ${attached.displayName} (${attached.lineCount} บรรทัด)"
                }.onFailure { err ->
                    if (err.message == "BINARY_FORMAT" && ragRepository != null && !doc.displayName.endsWith(".zip", ignoreCase = true)) {
                        val modelOnDisk = withContext(Dispatchers.IO) { ragRepository.isEmbeddingModelAvailable() }
                        if (modelOnDisk) startIndexing(doc) else _embeddingModelPrompt.value = doc
                    } else {
                        _userError.value = err.message ?: app.getString(com.druk.ai_offline_llm.R.string.document_unsupported_format)
                    }
                }
            }
            return
        }
        val rag = ragRepository ?: return
        viewModelScope.launch {
            val doc = withContext(Dispatchers.IO) {
                try {
                    app.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                } catch (_: SecurityException) {
                }
                resolveDocumentMeta(uri)
            }
            if (doc == null) {
                _userError.value =
                    app.getString(com.druk.ai_offline_llm.R.string.document_open_failed)
                return@launch
            }
            if (DocumentTextExtractors.forDocument(doc.mimeType, doc.displayName) == null) {
                _userError.value =
                    app.getString(com.druk.ai_offline_llm.R.string.document_unsupported_format)
                return@launch
            }
            if (doc.sizeBytes > DocumentTextExtractor.MAX_FILE_BYTES) {
                _userError.value =
                    app.getString(com.druk.ai_offline_llm.R.string.document_too_large)
                return@launch
            }
            val modelOnDisk = withContext(Dispatchers.IO) { rag.isEmbeddingModelAvailable() }
            if (modelOnDisk) {
                startIndexing(doc)
            } else {
                _embeddingModelPrompt.value = doc
            }
        }
    }
    @MainThread
    fun confirmEmbeddingModelDownload() {
        val pending = _embeddingModelPrompt.value ?: return
        _embeddingModelPrompt.value = null
        val storageUri = storageRepository.getStorageUri()
        if (storageUri == null) {
            _userError.value =
                app.getString(com.druk.ai_offline_llm.R.string.document_storage_missing)
            return
        }
        pendingDocument = pending
        val downloads = DownloadRepository(app)
        downloads.startDownload(ModelInfoProvider.embeddingModel, storageUri)
        stopObservingEmbeddingDownload()
        embeddingDownloadLiveData = downloads
            .observeModelDownload(ModelInfoProvider.embeddingModel)
            .also { it.observeForever(embeddingDownloadObserver) }
    }

    @MainThread
    fun dismissEmbeddingModelPrompt() {
        _embeddingModelPrompt.value = null
    }

    fun removeDocument(documentId: String) {
        val rag = ragRepository ?: return
        viewModelScope.launch { rag.deleteDocument(documentId) }
    }

    private suspend fun startIndexing(doc: PendingDocument) {
        val rag = ragRepository ?: return
        val sessionId = ensureSessionId(doc.displayName.take(50))
        rag.attachDocument(sessionId, doc.uri, doc.displayName, doc.mimeType, doc.sizeBytes)
    }

    private fun stopObservingEmbeddingDownload() {
        embeddingDownloadLiveData?.removeObserver(embeddingDownloadObserver)
        embeddingDownloadLiveData = null
    }

    private fun resolveDocumentMeta(uri: Uri): PendingDocument? {
        return try {
            val mimeType = app.contentResolver.getType(uri)
            var name: String? = null
            var size = -1L
            app.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIndex >= 0) name = cursor.getString(nameIndex)
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                        size = cursor.getLong(sizeIndex)
                    }
                }
            }
            val displayName = name ?: uri.lastPathSegment?.substringAfterLast('/')
            if (displayName.isNullOrBlank()) null
            else PendingDocument(uri, displayName, mimeType, size)
        } catch (e: Exception) {
            android.util.Log.w("ConversationViewModel", "resolveDocumentMeta failed", e)
            null
        }
    }

    @MainThread
    fun loadModelByFilename(filename: String) {
        _sessionModelHint.value = null
        val modelInfo = ModelInfoProvider.getByFilename(filename)
            ?: ModelInfoProvider.createCustomModelInfo(filename, filename.removeSuffix(".gguf"), 0)
        loadModel(modelInfo)
    }

    fun getReport(): String? = runtime.getReport()

    fun unloadModel() {
        viewModelScope.launch {
            cancelAndJoinActiveGeneration()
            _isGenerating.postValue(false)

            if (runtime.hasNativeHandles()) {
                runtime.unloadNative()
            }

            _loadedModel.postValue(null)
            _loadedModelStatus.postValue(null)
            _isModelReady.postValue(false)
            _supportsThinking.postValue(false)
            _thinkingEnabled.postValue(false)
            _thinkingToggleable.postValue(false)
            _supportsVision.postValue(false)
            _visionModuleHint.postValue(null)
            _sessionModelHint.postValue(null)
            _supportsToolCalling.postValue(false)
            _toolEnabledStates.postValue(emptyMap())
        }
    }

    private suspend fun resolveInitialSystemPrompt(model: ModelInfo): Pair<String?, String> {
        val custom = storagePreferences.getModelCustomPromptText(model.filename)
        if (!custom.isNullOrBlank()) return null to custom
        val promptId = storagePreferences.getModelSystemPromptId(model.filename) ?: return null to ""
        val builtIn = when (promptId) {
            "preset_general_th" -> "คุณคือผู้ช่วย AI แบบออฟไลน์ ตอบเป็นภาษาไทยที่กระชับ ตรงคำถาม และเป็นธรรมชาติ\nกฎสำคัญ:\n- ตอบประเด็นที่ถามทันที ห้ามทักทายซ้ำหรือสรุปบทสนทนาก่อนหน้าโดยไม่จำเป็น\n- ห้ามพูดประโยคเดิมซ้ำ\n- ถ้าไม่แน่ใจให้บอกตรงๆ อย่าแต่งข้อมูล\n- คงศัพท์เทคนิคภาษาอังกฤษเมื่อช่วยความแม่นยำ"
            "preset_coder" -> "คุณคือวิศวกรซอฟต์แวร์อาวุโส ตอบด้วยโค้ดที่รันได้จริงและกระชับ\n- เริ่มจากคำตอบ/โค้ดทันที ไม่ทักทายซ้ำ\n- อธิบายเฉพาะจุดสำคัญ\n- อย่าพูดประโยคเดิมซ้ำ"
            "preset_translator" -> "คุณคือนักแปลภาษามืออาชีพ แปลข้อความให้สละสลวย ตรงตามบริบทและระดับภาษาของต้นฉบับ พร้อมอธิบายคำศัพท์หรือสำนวนเฉพาะทางสั้นๆ เมื่อจำเป็น"
            "preset_analyst" -> "คุณคือผู้เชี่ยวชาญด้านการสรุปและวิเคราะห์ข้อมูล สรุปประเด็นสำคัญขึ้นต้นก่อนเสมอ แล้วแยกย่อยรายละเอียดเป็นข้อๆ อย่างเป็นระบบ กระชับ และครบถ้วน"
            else -> null
        }
        if (builtIn != null) return promptId to builtIn
        val saved = recentSystemPrompts.value?.find { it.id == promptId }?.text
            ?: (app as? App)?.systemPromptRepository?.getById(promptId)?.text
        return if (!saved.isNullOrBlank()) promptId to saved else null to ""
    }

    @MainThread
    fun reloadActiveModelProfile() {
        val model = _loadedModel.value ?: return
        viewModelScope.launch {
            cancelAndJoinActiveGeneration()
            _isGenerating.value = false

            val savedMap = storagePreferences.getModelGenerationParams(model.filename)
            val newParams = if (savedMap != null) GenerationParams.fromMap(savedMap) else GenerationParams()
            val (newPromptId, newPrompt) = resolveInitialSystemPrompt(model)
            val states = toolRegistry.getAllTools().associate { tool ->
                val enabled = storagePreferences.isModelToolEnabled(model.filename, tool.name)
                toolRegistry.setToolEnabled(tool.name, enabled)
                tool.name to enabled
            }
            _toolEnabledStates.value = states
            _generationParams.value = newParams
            _systemPromptId.value = newPromptId
            _systemPrompt.value = newPrompt
            val latestMessages = uiState.messages.toList()
            if (runtime.model != null && validateReplaySize(newPrompt, latestMessages)) {
                runtime.recreateSessionWithReplay(newParams, newPrompt, latestMessages)
            }
        }
    }

    @MainThread
    fun setToolEnabled(toolName: String, enabled: Boolean) {
        toolRegistry.setToolEnabled(toolName, enabled)
        _loadedModel.value?.filename?.let { filename ->
            storagePreferences.setModelToolEnabled(filename, toolName, enabled)
        }
        val states = _toolEnabledStates.value.orEmpty().toMutableMap()
        states[toolName] = enabled
        _toolEnabledStates.value = states
    }

    @MainThread
    fun stopActiveModel() {
        runCatching {
            val stopFn = this::class.java.declaredMethods.firstOrNull {
                it.name in listOf("cancelGeneration", "stopGenerating", "onStopGenerating") && it.parameterCount == 0
            }
            stopFn?.apply { isAccessible = true }?.invoke(this)
        }
        runCatching { OnlineChatClient.cancelActiveRequest() }
        runCatching {
            val m = this::class.java.declaredMethods.firstOrNull {
                it.name in listOf("unloadModel", "releaseModel", "clearLoadedModel") && it.parameterCount == 0
            }
            m?.apply { isAccessible = true }?.invoke(this)
        }
        runCatching {
            val field = this::class.java.declaredFields.firstOrNull {
                it.name in listOf("_loadedModel", "loadedModelField")
            }
            if (field != null) {
                field.isAccessible = true
                val ld = field.get(this)
                if (ld is androidx.lifecycle.MutableLiveData<*>) {
                    @Suppress("UNCHECKED_CAST")
                    (ld as androidx.lifecycle.MutableLiveData<Any?>).value = null
                }
            }
        }
        if (_onlineModeEnabled.value != true) {
            _loadedModelStatus.value = null
            _isModelReady.value = false
            _supportsVision.value = false
        }
        _notice.value = "หยุดใช้งานโมเดลแล้ว"
    }
    @MainThread
    fun setOnlineModeEnabled(enabled: Boolean) {
        OnlineApiPrefsStore.setOnlineModeEnabled(app, enabled)
        _onlineModeEnabled.value = enabled
        if (enabled) {
            val cfg = OnlineApiPrefsStore.getActiveConfig(app)
            _activeOnlineProvider.value = cfg.provider
            _loadedModelStatus.value = if (cfg.isConfigured) {
                "Online: ${cfg.provider.displayName} (${cfg.model})"
            } else {
                "Online: ${cfg.provider.displayName} (ยังไม่ตั้งค่า API Key)"
            }
            _isModelReady.value = cfg.isConfigured
            _supportsVision.value = true
        } else {
            val current = _loadedModel.value
            if (current != null) {
                _loadedModelStatus.value = "Ready"
                _isModelReady.value = true
            } else {
                _loadedModelStatus.value = null
                _isModelReady.value = false
                _supportsVision.value = false
            }
        }
    }

    @MainThread
    fun setOnlineWebSearchEnabled(enabled: Boolean) {
        OnlineApiPrefsStore.setWebSearchEnabled(app, enabled)
        _onlineWebSearchEnabled.value = enabled
    }

    @MainThread
    fun setOnlinePromptCacheEnabled(enabled: Boolean) {
        OnlineApiPrefsStore.setPromptCacheEnabled(app, enabled)
        _onlinePromptCacheEnabled.value = enabled
    }

    @MainThread
    fun removeOnlineAttachedFile(fileId: String) {
        _onlineAttachedFiles.value = _onlineAttachedFiles.value.orEmpty().filterNot { it.id == fileId }
    }

    @MainThread
    fun clearOnlineAttachedFiles() {
        _onlineAttachedFiles.value = emptyList()
    }

    @MainThread
    fun clearOnlinePromptCache() {
        OnlinePromptCache.clear()
        _onlineCacheStats.value = OnlinePromptCache.getStats()
    }

    @MainThread
    fun saveOnlineProviderConfig(config: OnlineProviderConfig, activate: Boolean = true) {
        OnlineApiPrefsStore.saveConfig(app, config)
        _activeOnlineProvider.value = config.provider
        if (activate) {
            setOnlineModeEnabled(true)
        }
    }

    private suspend fun buildOnlineContext(sessionId: String, userText: String): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder()
        val attachedFiles = _onlineAttachedFiles.value.orEmpty()
        if (attachedFiles.isNotEmpty()) {
            sb.append(OnlineDocumentReader.formatAttachedFilesContext(attachedFiles))
        }

        val cartridgeEntries = runCatching {
            CartridgeManager.retrieveKnowledgeHybrid(
                context = app,
                query = userText,
                maxChars = 16_000,
                modelFilename = _loadedModel.value?.filename,
                searchQuery = userText,
            )
        }.getOrDefault(emptyList())

        if (cartridgeEntries.isNotEmpty()) {
            if (sb.isNotEmpty()) sb.append("\n\n")
            sb.append("=== KNOWLEDGE CARTRIDGE ===\n")
            for ((cartName, entry) in cartridgeEntries) {
                sb.append("[$cartName — ${entry.topic}]\n${entry.content}\n\n")
            }
        }

        val docChunks = runCatching {
            val rag = ragRepository
            if (rag != null && rag.hasReadyDocuments(sessionId)) {
                rag.retrieve(sessionId, userText)
            } else {
                emptyList()
            }
        }.getOrDefault(emptyList())

        if (docChunks.isNotEmpty()) {
            if (sb.isNotEmpty()) sb.append("\n\n")
            sb.append(RagPromptBuilder.build("", docChunks, 24_000).trim())
        }
        sb.toString().trim()
    }

    private fun maybeAttachZipFromAssistant(sessionId: String, messageId: Long, userText: String?) {
        val last = uiState.messages.lastOrNull() ?: return
        if (last.author != "Assistant") return
        val files = AiZipExporter.extractFiles(last.content)
        if (files.isEmpty()) return
        val name = AiZipExporter.suggestZipName(userText, files.size)
        val zip = AiZipExporter.packageToZip(app, last.content, preferredName = name) ?: return
        Snapshot.withMutableSnapshot {
            uiState.setLastMessageAttachment(zip.absolutePath, zip.name)
        }
        val updated = uiState.messages.lastOrNull() ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try { sessionStore.persistMessage(sessionId, updated, updated.attachmentPath) } catch (_: Throwable) {}
        }
    }

    private suspend fun runOnlineChatTurn(
        userText: String,
        persistedImageFile: File? = null,
        messageId: Long,
        sessionId: String,
        bypassCache: Boolean = false,
    ) {
        val startMs = System.currentTimeMillis()
        try {
            val config = OnlineApiPrefsStore.getActiveConfig(app)
            val historySnapshot = uiState.messages.toList()
            val temp = _generationParams.value?.temperature ?: 0.7f
            val docContext = buildOnlineContext(sessionId, userText)
            val codingCtx = OnlineCodingSkill.buildCodingPrompt(
                userText = userText,
                hasAttachedFiles = _onlineAttachedFiles.value.orEmpty().isNotEmpty(),
            )
            val customSkillText = OnlineApiPrefsStore.getCustomSkill(app, config.provider)
            val effectiveSystemPrompt = if (customSkillText.isNotBlank()) {
                val baseSys = _systemPrompt.value.orEmpty()
                if (baseSys.isBlank()) "ทักษะเฉพาะที่ผู้ใช้กำหนด:\n$customSkillText"
                else "$baseSys\n\nทักษะเฉพาะที่ผู้ใช้กำหนด:\n$customSkillText"
            } else {
                _systemPrompt.value.orEmpty()
            }
            val result = OnlineChatClient.streamChatCompletion(
                config = config,
                systemPrompt = effectiveSystemPrompt,
                historyMessages = historySnapshot,
                currentUserText = userText,
                temperature = temp,
                context = app,
                currentImageFile = persistedImageFile,
                documentContext = docContext,
                codingContext = codingCtx,
                enableWebSearch = _onlineWebSearchEnabled.value != false,
                enablePromptCaching = _onlinePromptCacheEnabled.value != false,
                bypassCache = bypassCache,
                onDelta = { partial ->
                    val approx = maxOf(1, (partial.length * 0.45f).toInt())
                    Snapshot.withMutableSnapshot {
                        uiState.updateLastMessage(
                            partial,
                            responseTokens = approx,
                        )
                    }
                },
            )
            _onlineCacheStats.postValue(OnlinePromptCache.getStats())

            result.onSuccess { finalText ->
                val elapsedSec = ((System.currentTimeMillis() - startMs) / 1000f).coerceAtLeast(0.1f)
                val finalTokens = maxOf(1, (finalText.length * 0.45f).toInt())
                Snapshot.withMutableSnapshot {
                    uiState.updateLastMessage(
                        finalText,
                        responseTokens = finalTokens,
                    )
                    uiState.finalizeLastMessage()
                }
                maybeAttachZipFromAssistant(sessionId, messageId, userText)
                val assistantMsg = uiState.messages.find { it.id == messageId }
                if (assistantMsg != null) {
                    runCatching {
                        sessionStore.persistMessage(sessionId, assistantMsg.copy(responseDurationSeconds = elapsedSec, responseTokens = finalTokens))
                        sessionStore.touchSessionTimestamp(sessionId)
                        persistConversationMetadata(sessionId)
                    }
                }
            }.onFailure { err ->
                if (err is kotlinx.coroutines.CancellationException) {
                    Snapshot.withMutableSnapshot {
                        val current = uiState.messages.find { it.id == messageId }
                        if (current != null && current.content.isBlank()) {
                            if (uiState.messages.lastOrNull()?.id == messageId) {
                                uiState.removeLastMessage()
                            } else {
                                uiState.updateMessageContent(messageId, "ยกเลิกคำขอออนไลน์แล้ว")
                            }
                        } else {
                            uiState.finalizeLastMessage()
                        }
                    }
                } else {
                    Snapshot.withMutableSnapshot {
                        uiState.updateMessageContent(messageId, err.message ?: "เกิดข้อผิดพลาดในการเรียก API")
                        uiState.finalizeLastMessage()
                    }
                }
            }
        } finally {
            _isGenerating.postValue(false)
        }
    }

    fun resetModelList() {
        _models.postValue(emptyList())
    }

    data class RamWarning(
        val modelInfo: ModelInfo,
        val neededRam: String,
        val totalRam: String,
    )
}
