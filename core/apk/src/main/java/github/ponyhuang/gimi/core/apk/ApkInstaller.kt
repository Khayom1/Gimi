package github.ponyhuang.gimi.core.apk

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.SigningInfo
import android.provider.Settings
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import github.ponyhuang.gimi.core.storage.ShareableFileUriFactory
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject

/** APK 安装相关系统交互：未知来源权限、安装 Intent、签名比对。 */
class ApkInstaller @Inject constructor(
    @ApplicationContext private val context: Context,
    private val shareableFileUriFactory: ShareableFileUriFactory,
) {
    fun canRequestPackageInstalls(): Boolean = context.packageManager.canRequestPackageInstalls()

    /** 系统「允许安装未知来源」设置页。 */
    fun unknownSourcesSettingsIntent(): Intent = Intent(
        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        "package:${context.packageName}".toUri(),
    )

    /** 调起系统安装器。 */
    fun installIntent(apk: File): Intent {
        val uri = shareableFileUriFactory.uriFor(apk)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** 「应用详情」设置页，签名不匹配时引导用户卸载。 */
    fun appDetailsSettingsIntent(): Intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        "package:${context.packageName}".toUri(),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * 检查下载的 APK 是否能按 Android 的签名谱系规则更新当前安装。
     * 允许候选 APK 的前向密钥轮换谱系包含当前安装签名；多签名应用必须保持完整签名集合。
     * 任一侧的签名元数据缺失或无法解析时失败关闭，最终安装仍由 PackageInstaller 决定。
     */
    fun hasSameSignature(apk: File): Boolean {
        val installed = signingSnapshot(context.packageName, sourceDir = null) ?: return false
        val candidate = signingSnapshot(context.packageName, sourceDir = apk.absolutePath) ?: return false
        return hasCompatibleSigningLineage(installed, candidate)
    }

    private fun signingSnapshot(packageName: String, sourceDir: String?): ApkSigningSnapshot? {
        val packageInfo = if (sourceDir == null) {
            context.packageManager.getPackageInfo(
                packageName,
                PackageManager.GET_SIGNING_CERTIFICATES,
            )
        } else {
            context.packageManager.getPackageArchiveInfo(
                sourceDir,
                PackageManager.GET_SIGNING_CERTIFICATES,
            )
        } ?: return null
        val signingInfo: SigningInfo = packageInfo.signingInfo ?: return null
        val currentSigners = signingInfo.apkContentsSigners
            .orEmpty()
            .map { certificateFingerprint(it.toByteArray()) }
            .toSet()
        if (currentSigners.isEmpty()) return null
        val signingHistory = signingInfo.signingCertificateHistory
            .orEmpty()
            .map { certificateFingerprint(it.toByteArray()) }
            .toSet()
        return ApkSigningSnapshot(
            currentSigners = currentSigners,
            signingHistory = signingHistory,
            hasMultipleSigners = signingInfo.hasMultipleSigners(),
        )
    }

    private fun certificateFingerprint(certificate: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(certificate)
            .joinToString(separator = "") { byte ->
                "%02x".format(byte.toInt() and 0xff)
            }
}

/**
 * Snapshot of the active APK signers and the certificate lineage carried by its signing block.
 *
 * @property currentSigners SHA-256 fingerprints of all certificates signing the current APK.
 * @property signingHistory fingerprints in the APK's signing-certificate rotation lineage.
 * @property hasMultipleSigners whether the APK uses multiple simultaneous signers.
 */
internal data class ApkSigningSnapshot(
    val currentSigners: Set<String>,
    val signingHistory: Set<String>,
    val hasMultipleSigners: Boolean,
)

/**
 * Returns whether a candidate APK can update the installed package without changing signer identity.
 *
 * Single-signer updates may rotate forward only when the candidate's lineage contains the
 * installed current signer. Multi-signer packages require an exact set match because their
 * certificates do not use the single-signer rotation lineage.
 */
internal fun hasCompatibleSigningLineage(
    installed: ApkSigningSnapshot?,
    candidate: ApkSigningSnapshot?,
): Boolean {
    if (installed == null || candidate == null) return false
    if (installed.currentSigners.isEmpty() || candidate.currentSigners.isEmpty()) return false

    if (installed.hasMultipleSigners || candidate.hasMultipleSigners) {
        return installed.hasMultipleSigners &&
            candidate.hasMultipleSigners &&
            installed.currentSigners == candidate.currentSigners
    }

    val installedSigner = installed.currentSigners.singleOrNull() ?: return false
    if (candidate.currentSigners.size != 1) return false
    val candidateHistory = candidate.signingHistory.ifEmpty { candidate.currentSigners }
    return installedSigner in candidateHistory
}
