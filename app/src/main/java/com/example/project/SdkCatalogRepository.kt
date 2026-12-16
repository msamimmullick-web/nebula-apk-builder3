package com.example.project

import com.example.network.NetworkHealthHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader

data class AndroidSdkPlatform(
  val apiLevel: Int,
  val versionName: String,
  val codename: String,
  val isRecommended: Boolean = false,
  val isPreinstalledOnCloudRunner: Boolean = false,
  val isInstalledLocally: Boolean = false,
  val availableInGoogleRepo: Boolean = true,
  val buildToolsVersion: String = "35.0.0",
) {
  val statusLabel: String
    get() =
      when {
        isInstalledLocally -> "Installed Locally"
        isPreinstalledOnCloudRunner -> "Cloud Preinstalled (Auto-Ready)"
        else -> "Not Installed (Auto-Install in Actions)"
      }
}

data class SdkValidationMessage(
  val message: String,
  val isError: Boolean,
)

class SdkCatalogRepository(
  private val httpClient: OkHttpClient =
    NetworkHealthHelper.buildResilientOkHttpClient(
      connectTimeoutSeconds = 20L,
      readTimeoutSeconds = 30L,
      writeTimeoutSeconds = 20L,
      callTimeoutSeconds = 45L,
    ),
  private val repositoryXmlUrl: String = GOOGLE_SDK_REPO_URL,
) {

  suspend fun fetchAvailableSdkCatalog(): Result<List<AndroidSdkPlatform>> =
    withContext(Dispatchers.IO) {
      try {
        val request = Request.Builder().url(repositoryXmlUrl).get().build()
        NetworkHealthHelper.executeWithTransientRetry(httpClient, request).use { response ->
          if (!response.isSuccessful) {
            return@withContext Result.failure(
              IllegalStateException("SDK repository HTTP ${response.code}; using offline catalog."),
            )
          }
          val xml = response.body?.string().orEmpty()
          val parsed = parseSdkRepositoryXml(xml)
          if (parsed.isEmpty()) {
            Result.success(baselineSdkCatalog())
          } else {
            Result.success(parsed)
          }
        }
      } catch (e: Exception) {
        Result.failure(e)
      }
    }

  companion object {
    const val GOOGLE_SDK_REPO_URL = "https://dl.google.com/android/repository/repository2-1.xml"

    fun parseSdkRepositoryXml(xml: String): List<AndroidSdkPlatform> {
      if (xml.isBlank()) return emptyList()
      val discoveredApis = mutableSetOf<Int>()
      val discoveredBuildTools = mutableListOf<String>()
      try {
        val factory = XmlPullParserFactory.newInstance()
        val parser = factory.newPullParser()
        parser.setInput(StringReader(xml))
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
          if (event == XmlPullParser.START_TAG && parser.name == "remotePackage") {
            val pathAttr = parser.getAttributeValue(null, "path").orEmpty()
            if (pathAttr.startsWith("platforms;android-")) {
              val api = pathAttr.removePrefix("platforms;android-").toIntOrNull()
              if (api != null && api >= 21) {
                discoveredApis.add(api)
              }
            } else if (pathAttr.startsWith("build-tools;")) {
              val bt = pathAttr.removePrefix("build-tools;")
              if (!bt.contains("rc", ignoreCase = true)) {
                discoveredBuildTools.add(bt)
              }
            }
          }
          event = parser.next()
        }
      } catch (_: Exception) {
        return emptyList()
      }

      if (discoveredApis.isEmpty()) return emptyList()
      val latestBuildTools = discoveredBuildTools.maxOrNull() ?: "36.0.0"
      val maxApi = discoveredApis.maxOrNull() ?: 36
      return discoveredApis
        .sortedDescending()
        .map { api ->
          val base = versionInfoForApi(api)
          AndroidSdkPlatform(
            apiLevel = api,
            versionName = base.first,
            codename = base.second,
            isRecommended = api == maxApi || api == maxApi - 1,
            isPreinstalledOnCloudRunner = api in 33..36,
            isInstalledLocally = false,
            availableInGoogleRepo = true,
            buildToolsVersion =
              discoveredBuildTools.firstOrNull { it.startsWith("$api.") } ?: latestBuildTools,
          )
        }
    }

    fun baselineSdkCatalog(): List<AndroidSdkPlatform> =
      (37 downTo 21).map { api ->
        val (ver, code) = versionInfoForApi(api)
        AndroidSdkPlatform(
          apiLevel = api,
          versionName = ver,
          codename = code,
          isRecommended = api == 36 || api == 35,
          isPreinstalledOnCloudRunner = api in 33..36,
          isInstalledLocally = false,
          availableInGoogleRepo = true,
          buildToolsVersion = if (api >= 35) "35.0.0" else "$api.0.0",
        )
      }

    fun validateSdkCombination(
      minSdk: Int,
      compileSdk: Int,
      targetSdk: Int,
    ): List<SdkValidationMessage> {
      val messages = mutableListOf<SdkValidationMessage>()
      if (minSdk < 21) {
        messages.add(
          SdkValidationMessage(
            "Min SDK below API 21 is deprecated and unsupported by modern AndroidX/Material libraries.",
            isError = true,
          ),
        )
      }
      if (compileSdk < 21) {
        messages.add(
          SdkValidationMessage("Compile SDK must be API 21 or higher.", isError = true),
        )
      }
      if (targetSdk < 21) {
        messages.add(
          SdkValidationMessage("Target SDK must be API 21 or higher.", isError = true),
        )
      }
      if (targetSdk < minSdk) {
        messages.add(
          SdkValidationMessage(
            "Target SDK ($targetSdk) cannot be lower than Min SDK ($minSdk).",
            isError = true,
          ),
        )
      }
      if (compileSdk < targetSdk) {
        messages.add(
          SdkValidationMessage(
            "Compile SDK ($compileSdk) should be >= Target SDK ($targetSdk) to compile new APIs.",
            isError = true,
          ),
        )
      }
      if (compileSdk < minSdk) {
        messages.add(
          SdkValidationMessage(
            "Compile SDK ($compileSdk) cannot be lower than Min SDK ($minSdk).",
            isError = true,
          ),
        )
      }
      if (targetSdk in 21..33) {
        messages.add(
          SdkValidationMessage(
            "Google Play requires Target SDK 34+ for new app releases (GitHub Actions will build API $targetSdk normally).",
            isError = false,
          ),
        )
      }
      if (compileSdk !in 33..36) {
        messages.add(
          SdkValidationMessage(
            "API $compileSdk may not be pre-installed on cloud runners; GitHub Actions will auto-install platforms;android-$compileSdk.",
            isError = false,
          ),
        )
      }
      return messages
    }

    fun versionInfoForApi(api: Int): Pair<String, String> =
      when (api) {
        38 -> "Android 18" to "Next"
        37 -> "Android 17" to "Cinnamon"
        36 -> "Android 16" to "Baklava"
        35 -> "Android 15" to "Vanilla Ice Cream"
        34 -> "Android 14" to "Upside Down Cake"
        33 -> "Android 13" to "Tiramisu"
        32 -> "Android 12L" to "Sv2"
        31 -> "Android 12" to "Snow Cone"
        30 -> "Android 11" to "Red Velvet Cake"
        29 -> "Android 10" to "Quince Tart"
        28 -> "Android 9" to "Pie"
        27 -> "Android 8.1" to "Oreo"
        26 -> "Android 8.0" to "Oreo"
        25 -> "Android 7.1" to "Nougat"
        24 -> "Android 7.0" to "Nougat"
        23 -> "Android 6.0" to "Marshmallow"
        22 -> "Android 5.1" to "Lollipop"
        21 -> "Android 5.0" to "Lollipop"
        else -> "Android API $api" to "API $api"
      }
  }
}
