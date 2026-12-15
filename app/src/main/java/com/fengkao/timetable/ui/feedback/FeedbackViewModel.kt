package com.fengkao.timetable.ui.feedback

import android.app.Application
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fengkao.timetable.BuildConfig
import com.fengkao.timetable.TimetableApp
import com.fengkao.timetable.data.feedback.FeedbackPayload
import com.fengkao.timetable.data.feedback.FeedbackReceipt
import com.fengkao.timetable.data.feedback.FeedbackSubmitResult
import com.fengkao.timetable.data.feedback.FeedbackType
import com.fengkao.timetable.data.feedback.FeedbackValidator
import com.fengkao.timetable.data.feedback.FrozenFeedbackSubmission
import com.fengkao.timetable.data.feedback.StageImageOutcome
import com.fengkao.timetable.data.feedback.StagedFeedbackImage
import com.fengkao.timetable.data.update.AppBackendConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FeedbackUiState(
    val type: FeedbackType = FeedbackType.OTHER,
    val content: String = "",
    val contact: String = "",
    val includeDiagnostics: Boolean = true,
    val attachments: List<StagedFeedbackImage> = emptyList(),
    val stagingImages: Boolean = false,
    val submitting: Boolean = false,
    /** 非空表示上次提交遇到可重试错误，点击「重试提交」时复用同一 requestId、请求体与冻结附件。 */
    val frozenSubmission: FrozenFeedbackSubmission? = null,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val receipt: FeedbackReceipt? = null,
    val deviceModelPreview: String = buildDeviceModelPreview(),
    val androidVersionPreview: String = "Android ${Build.VERSION.RELEASE}",
) {
    val contentCodePoints: Int get() = FeedbackValidator.trimmedCodePointCount(content)
    val totalAttachmentsBytes: Long get() = attachments.sumOf { it.sizeBytes }
    val canRetryFrozen: Boolean get() = frozenSubmission != null && !submitting
}

private fun buildDeviceModelPreview(): String {
    val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
    val model = Build.MODEL?.trim().orEmpty()
    return when {
        manufacturer.isBlank() -> model
        model.startsWith(manufacturer, ignoreCase = true) -> model
        else -> "$manufacturer $model".trim()
    }.ifBlank { "Android 设备" }
}

class FeedbackViewModel(app: Application) : AndroidViewModel(app) {

    private val container get() = (getApplication() as TimetableApp).container

    private val _state = MutableStateFlow(FeedbackUiState())
    val state: StateFlow<FeedbackUiState> = _state.asStateFlow()

    fun setType(type: FeedbackType) {
        if (_state.value.submitting || _state.value.type == type) return
        _state.update { it.copy(type = type, frozenSubmission = null, errorMessage = null) }
    }

    fun setContent(value: String) {
        if (_state.value.submitting) return
        _state.update { it.copy(content = value, frozenSubmission = null, errorMessage = null) }
    }

    fun setContact(value: String) {
        if (_state.value.submitting) return
        val capped = if (value.codePointCount(0, value.length) > FeedbackValidator.MAX_CONTACT_LENGTH) {
            value.take(FeedbackValidator.MAX_CONTACT_LENGTH)
        } else value
        _state.update { it.copy(contact = capped, frozenSubmission = null, errorMessage = null) }
    }

    fun setIncludeDiagnostics(enabled: Boolean) {
        if (_state.value.submitting || _state.value.includeDiagnostics == enabled) return
        _state.update { it.copy(includeDiagnostics = enabled, frozenSubmission = null, errorMessage = null) }
    }

    fun addImages(uris: List<Uri>) {
        if (uris.isEmpty() || _state.value.submitting || _state.value.stagingImages) return
        val existingCount = _state.value.attachments.size
        val remainingSlots = (FeedbackValidator.MAX_ATTACHMENTS - existingCount).coerceAtLeast(0)
        if (remainingSlots == 0) {
            _state.update { it.copy(errorMessage = "最多只能上传 ${FeedbackValidator.MAX_ATTACHMENTS} 张图片") }
            return
        }
        val toProcess = uris.take(remainingSlots)
        val truncatedCount = uris.size - toProcess.size

        _state.update { it.copy(stagingImages = true, errorMessage = null, infoMessage = null) }
        viewModelScope.launch {
            val added = mutableListOf<StagedFeedbackImage>()
            var runningTotal = _state.value.totalAttachmentsBytes
            var compressedCount = 0
            val rejectedReasons = mutableListOf<String>()

            for (uri in toProcess) {
                when (val outcome = container.feedbackImageStager.stageFromUri(uri, runningTotal)) {
                    is StageImageOutcome.Staged -> {
                        added += outcome.image
                        runningTotal += outcome.image.sizeBytes
                        if (outcome.image.wasCompressedOrConverted) compressedCount++
                    }
                    is StageImageOutcome.Rejected -> {
                        rejectedReasons += outcome.reason
                    }
                }
            }

            val notes = buildList {
                if (compressedCount > 0) add("已自动优化 $compressedCount 张图片以满足大小与格式要求")
                if (truncatedCount > 0) add("最多支持 5 张图片，已忽略超出部分")
            }.joinToString("；").takeIf { it.isNotBlank() }

            _state.update { st ->
                st.copy(
                    attachments = st.attachments + added,
                    stagingImages = false,
                    frozenSubmission = if (added.isNotEmpty()) null else st.frozenSubmission,
                    infoMessage = notes,
                    errorMessage = rejectedReasons.firstOrNull(),
                )
            }
        }
    }

    fun removeImage(id: String) {
        if (_state.value.submitting) return
        val target = _state.value.attachments.firstOrNull { it.id == id } ?: return
        container.feedbackImageStager.deleteImage(target)
        _state.update { st ->
            st.copy(
                attachments = st.attachments.filterNot { it.id == id },
                frozenSubmission = null,
                errorMessage = null,
            )
        }
    }

    fun submit() {
        val current = _state.value
        if (current.submitting || current.stagingImages) return

        val frozen = current.frozenSubmission ?: run {
            val validationError = FeedbackValidator.validateDraft(
                content = current.content,
                contact = current.contact,
                attachments = current.attachments,
            )
            if (validationError != null) {
                _state.update { it.copy(errorMessage = validationError) }
                return
            }

            val trimmedContent = current.content.trim()
            val trimmedContact = current.contact.trim().takeIf { it.isNotBlank() }
            val requestId = FeedbackValidator.newRequestId()
            val payload = FeedbackPayload(
                requestId = requestId,
                content = trimmedContent,
                type = current.type,
                contact = trimmedContact,
                appVersionCode = BuildConfig.VERSION_CODE,
                appVersionName = BuildConfig.VERSION_NAME,
                channel = AppBackendConfig.channel(),
                androidVersion = if (current.includeDiagnostics) Build.VERSION.RELEASE else null,
                deviceModel = if (current.includeDiagnostics) current.deviceModelPreview else null,
                installationId = if (current.includeDiagnostics) container.installationIdStore.getOrCreate() else null,
            )
            FrozenFeedbackSubmission(
                requestId = requestId,
                payloadJson = payload.toJsonString(),
                attachments = current.attachments.toList(),
            )
        }

        _state.update {
            it.copy(
                submitting = true,
                frozenSubmission = frozen,
                errorMessage = null,
                infoMessage = null,
            )
        }

        viewModelScope.launch {
            val settings = container.settings.first()
            val apiBase = AppBackendConfig.resolveApiBase(settings.debugApiBaseOverride)
            val result = container.feedbackApiClient.submit(apiBase, frozen)
            when (result) {
                is FeedbackSubmitResult.Success -> {
                    container.feedbackImageStager.clearAll()
                    _state.update {
                        it.copy(
                            submitting = false,
                            frozenSubmission = null,
                            content = "",
                            contact = "",
                            attachments = emptyList(),
                            errorMessage = null,
                            infoMessage = null,
                            receipt = result.receipt,
                        )
                    }
                }
                is FeedbackSubmitResult.Conflict409 -> {
                    _state.update {
                        it.copy(
                            submitting = false,
                            frozenSubmission = null,
                            errorMessage = formatErrorWithTrace(result.message, result.traceId),
                        )
                    }
                }
                is FeedbackSubmitResult.ValidationError -> {
                    _state.update {
                        it.copy(
                            submitting = false,
                            frozenSubmission = null,
                            errorMessage = result.message,
                        )
                    }
                }
                is FeedbackSubmitResult.Failed -> {
                    _state.update {
                        it.copy(
                            submitting = false,
                            frozenSubmission = if (result.retryable) frozen else null,
                            errorMessage = formatErrorWithTrace(result.message, result.traceId),
                        )
                    }
                }
            }
        }
    }

    fun startAnotherFeedback() {
        _state.update {
            it.copy(
                receipt = null,
                errorMessage = null,
                infoMessage = null,
                frozenSubmission = null,
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        container.feedbackImageStager.clearAll()
    }

    private fun formatErrorWithTrace(message: String, traceId: String?): String =
        if (traceId.isNullOrBlank()) message else "$message（追踪标识：$traceId）"
}
