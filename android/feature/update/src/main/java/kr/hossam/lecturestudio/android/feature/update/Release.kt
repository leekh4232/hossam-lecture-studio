package kr.hossam.lecturestudio.android.feature.update

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import java.io.IOException
import java.net.URI
import java.net.URISyntaxException

/** 판 번호 「0.2.0」 */
data class Version(
    val major: Int,
    val minor: Int,
    val patch: Int,
) : Comparable<Version> {
    override fun compareTo(other: Version) = compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch })

    override fun toString() = "$major.$minor.$patch"

    companion object {
        private val FORM = Regex("""(\d{1,6})\.(\d{1,6})\.(\d{1,6})""")

        /** 숫자 셋이 아니면 null */
        fun of(text: String): Version? {
            val (major, minor, patch) = FORM.matchEntire(text.trim())?.destructured ?: return null
            return Version(major.toInt(), minor.toInt(), patch.toInt())
        }
    }
}

/** GitHub 릴리스 하나와 그 안의 APK */
data class Release(
    val version: Version,
    /** 바뀐 것. 릴리스에 적은 글 그대로 */
    val notes: String,
    val url: URI,
    val size: Long,
    /** 소문자 16진수 */
    val sha256: String,
)

enum class UpdateProblem {
    /** 확인하다가 연결이 되지 않음 */
    CONNECT,

    /** GitHub가 거절함. 잠시 뒤에 다시 하면 됨 */
    SERVER,

    /** 릴리스에 받을 수 있는 APK가 없거나, 알 수 없는 답이 옴 */
    RELEASE,

    /** 받다가 끊겼거나 저장 공간이 모자람 */
    DOWNLOAD,

    /** 크기나 sha256이 릴리스와 다름 */
    DAMAGED,

    /** 이 앱의 새 판이 아님(앱 ID, versionCode, 서명) */
    NOT_OURS,
    INSTALL,
}

internal class UpdateException(
    val problem: UpdateProblem,
) : IOException(problem.name)

/**
 * 릴리스 목록에서 Android판의 가장 새 릴리스를 읽음. 없으면 null. PC판, 미리 보기 판, 판 번호가 아닌 태그는 건너뜀.
 * 고른 릴리스에 APK가 하나가 아니거나 `digest`가 없으면 [UpdateProblem.RELEASE]
 */
internal fun readLatest(json: String): Release? {
    val releases =
        try {
            Json.parseToJsonElement(json) as? JsonArray
        } catch (_: IllegalArgumentException) {
            null
        } ?: throw UpdateException(UpdateProblem.RELEASE)
    return releases
        .filterIsInstance<JsonObject>()
        .filter { it.text("prerelease") != "true" }
        .mapNotNull { release -> release.text("tag_name")?.let(::versionOfTag)?.let { it to release } }
        .maxByOrNull { (version) -> version }
        ?.let { (version, release) -> readRelease(version, release) }
}

/** Android판의 태그 「android-v0.2.0」의 판 번호. 다른 태그는 null */
private fun versionOfTag(tag: String): Version? = if (tag.startsWith(TAG)) Version.of(tag.removePrefix(TAG)) else null

private const val TAG = "android-v"

private fun readRelease(
    version: Version,
    release: JsonObject,
): Release {
    val apk =
        (release["assets"] as? JsonArray)
            ?.filterIsInstance<JsonObject>()
            ?.singleOrNull { it.text("name")?.endsWith(".apk") == true }
    val url = apk?.text("browser_download_url")?.let(::uriOf)?.takeIf(::isAllowed)
    val size = (apk?.get("size") as? JsonPrimitive)?.longOrNull?.takeIf { it in 1..MAX_APK }
    val sha256 = apk?.text("digest")?.let { SHA256.matchEntire(it) }?.run { groupValues[1].lowercase() }
    if (url == null || size == null || sha256 == null) throw UpdateException(UpdateProblem.RELEASE)
    return Release(version, release.text("body").orEmpty().trim(), url, size, sha256)
}

private fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull

internal fun uriOf(text: String): URI? =
    try {
        URI(text)
    } catch (_: URISyntaxException) {
        null
    }

/** 앱이 스스로 연결해도 되는 주소인지. 넘겨진 주소도 하나하나 봄 */
internal fun isAllowed(uri: URI): Boolean =
    uri.scheme == "https" && uri.host in HOSTS && uri.port in setOf(-1, 443) && uri.rawUserInfo == null

private val HOSTS =
    setOf(
        "api.github.com",
        "github.com",
        // GitHub가 릴리스 파일을 내려 주는 곳
        "release-assets.githubusercontent.com",
        "objects.githubusercontent.com",
    )
private val SHA256 = Regex("sha256:([0-9a-fA-F]{64})")
private const val MAX_APK = 500L * 1024 * 1024

/** 켤 때의 확인은 하루 한 번까지. 시계를 뒤로 돌렸으면 다시 확인함 */
internal fun isCheckDue(
    checkedAt: Long,
    now: Long,
): Boolean = now - checkedAt !in 0 until DAY_MS

private const val DAY_MS = 24 * 60 * 60 * 1000L
