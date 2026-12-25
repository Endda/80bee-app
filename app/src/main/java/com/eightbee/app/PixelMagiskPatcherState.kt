package com.eightbee.app

import androidx.annotation.StringRes
import java.io.File

data class MagiskDeviceData(
    val codename: String,
    val buildId: String,
    val apiLevel: Int,
    val previewSdk: Int,
    val isBeta: Boolean,
    val abi: String,
    val oemAllowed: Boolean,
    val currentSlot: String,
    val isUnlocked: Boolean,
    val targetPartition: String
)

enum class LogLevel { INFO, SUCCESS, ERROR, PROMPT, WARNING }

data class LogEntry(
    val level: LogLevel,
    val message: String
)

sealed interface ReconPhase {
    object Idle : ReconPhase
    object InProgress : ReconPhase
    object Succeeded : ReconPhase
    data class Failed(val message: String) : ReconPhase
}

/** What is happening to the firmware file the user picked. */
enum class FirmwareStage(@param:StringRes val labelRes: Int) {
    READING_FILE(R.string.patcher_firmware_status_reading),
    SCANNING_ZIP(R.string.patcher_firmware_status_scanning),
    OPENING_INNER_ZIP(R.string.patcher_firmware_status_opening_inner),
    EXTRACTING_IMAGE(R.string.patcher_firmware_status_extracting)
}

sealed interface FirmwarePhase {
    object Idle : FirmwarePhase
    data class InProgress(val stage: FirmwareStage, val progress: Float) : FirmwarePhase
    object Loaded : FirmwarePhase
    data class Failed(val message: String) : FirmwarePhase
}

sealed interface MagiskExtractPhase {
    object Idle : MagiskExtractPhase
    data class InProgress(val progress: Float) : MagiskExtractPhase
    object Ready : MagiskExtractPhase
    data class Failed(val message: String) : MagiskExtractPhase
}

/** What the patching step is doing. [detailLabelRes] is the label once there is a file size or file name to show. */
enum class PatchStage(@param:StringRes val labelRes: Int, @param:StringRes val detailLabelRes: Int? = null) {
    STARTING(R.string.patcher_patch_stage_starting),
    UPLOADING_IMAGE(R.string.patcher_patch_stage_uploading, R.string.patcher_patch_stage_uploading_format),
    PUSHING_FILES(R.string.patcher_patch_stage_pushing, R.string.patcher_patch_stage_pushed_format),
    SETTING_PERMISSIONS(R.string.patcher_patch_stage_permissions),
    PATCHING(R.string.patcher_patch_stage_patching),
    LOCATING_IMAGE(R.string.patcher_patch_stage_locating),
    PULLING_IMAGE(R.string.patcher_patch_stage_pulling, R.string.patcher_patch_stage_pulling_format),
    CLEANING_UP(R.string.patcher_patch_stage_cleaning)
}

sealed interface PatchPhase {
    object Idle : PatchPhase
    data class InProgress(val progress: Float, val stage: PatchStage, val detail: String? = null) : PatchPhase
    object Succeeded : PatchPhase
    data class Failed(val message: String) : PatchPhase
}

sealed interface FlashPhase {
    object AwaitingHandshake : FlashPhase
    object RebootSent : FlashPhase
    object FastbootReady : FlashPhase
    object Flashing : FlashPhase
    object Succeeded : FlashPhase
    data class Failed(val message: String) : FlashPhase
}

data class PixelMagiskPatcherState(
    val isActive: Boolean = false,
    val currentStep: Int = 1,
    val reconPhase: ReconPhase = ReconPhase.Idle,
    val deviceData: MagiskDeviceData? = null,

    // Phase 2
    val bootFile: File? = null,
    val bootFileName: String = "",
    val bootFileSize: String = "",
    val firmwarePhase: FirmwarePhase = FirmwarePhase.Idle,
    val imageWarning: String? = null,

    // Phase 3
    val magiskApkFile: File? = null,
    val magiskExtractPhase: MagiskExtractPhase = MagiskExtractPhase.Idle,
    val extractLogs: List<LogEntry> = emptyList(),

    // Phase 4
    val patchPhase: PatchPhase = PatchPhase.Idle,
    val patchLogs: List<LogEntry> = emptyList(),
    val patchedFile: File? = null,

    // Phase 5
    val flashPhase: FlashPhase = FlashPhase.AwaitingHandshake,
    val isFastbootConnected: Boolean = false,
    val showUnlockWarning: Boolean = false,

    // Phase 6
    val finalApkInstalled: Boolean = false
)
