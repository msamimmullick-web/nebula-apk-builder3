package com.example.project

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.example.data.db.BuildPresetEntity
import com.example.data.db.CodeSnippetEntity
import java.io.File

data class ProjectDiagnosticItem(
  val filePath: String,
  val line: Int,
  val message: String,
  val severity: DiagnosticSeverity,
)

data class HealthCheckCriterion(
  val label: String,
  val passed: Boolean,
  val weight: Int,
  val detail: String,
)

data class ProjectHealthReport(
  val score: Int,
  val errorCount: Int,
  val warningCount: Int,
  val criteria: List<HealthCheckCriterion>,
)

data class GradleDependencyEntry(
  val configuration: String,
  val coordinate: String,
  val filePath: String,
  val line: Int,
)

data class ManifestPermissionEntry(
  val permissionName: String,
  val description: String,
  val protectionLevel: String,
)

data class ProjectSymbol(
  val name: String,
  val kind: String,
  val filePath: String,
  val line: Int,
)

data class ProjectSearchHit(
  val filePath: String,
  val line: Int,
  val lineText: String,
)

data class ApkArchiveDetails(
  val fileName: String,
  val fileSizeBytes: Long,
  val packageName: String,
  val versionName: String,
  val versionCode: Long,
  val minSdk: Int,
  val targetSdk: Int,
  val permissions: List<String>,
  val parseSucceeded: Boolean,
  val note: String = "",
)

object ProjectInsightsEngine {

  fun runLiveDiagnostics(project: AndroidProject): List<ProjectDiagnosticItem> {
    val items = mutableListOf<ProjectDiagnosticItem>()
    for (file in project.files) {
      if (file.isBinary) continue
      ProjectScaffolder.analyzeFile(file).forEach { diag ->
        items.add(
          ProjectDiagnosticItem(
            filePath = file.relativePath,
            line = diag.line,
            message = diag.message,
            severity = diag.severity,
          ),
        )
      }
    }
    SdkCatalogRepository.validateSdkCombination(
      project.minSdk,
      project.compileSdk,
      project.targetSdk,
    ).forEach { msg ->
      items.add(
        ProjectDiagnosticItem(
          filePath = "app/build.gradle",
          line = 1,
          message = msg.message,
          severity = if (msg.isError) DiagnosticSeverity.ERROR else DiagnosticSeverity.WARNING,
        ),
      )
    }
    return items
  }

  /**
   * Computes a deterministic 0-100 project health score from concrete static checks.
   */
  fun computeHealthReport(
    project: AndroidProject,
    precomputedDiagnostics: List<ProjectDiagnosticItem>? = null,
  ): ProjectHealthReport {
    val diagnostics = precomputedDiagnostics ?: runLiveDiagnostics(project)
    val errCount = diagnostics.count { it.severity == DiagnosticSeverity.ERROR }
    val warnCount = diagnostics.count { it.severity == DiagnosticSeverity.WARNING }

    val hasManifest = project.files.any { it.relativePath.endsWith("AndroidManifest.xml") }
    val hasGradle =
      project.files.any { it.relativePath == "app/build.gradle" || it.relativePath == "app/build.gradle.kts" }
    val hasSource =
      project.files.any { it.relativePath.endsWith(".java") || it.relativePath.endsWith(".kt") }
    val sdkErrors =
      SdkCatalogRepository.validateSdkCombination(project.minSdk, project.compileSdk, project.targetSdk)
        .any { it.isError }
    val hasLauncherIcon =
      project.files.any {
        it.relativePath.contains("ic_launcher") &&
          (it.relativePath.endsWith(".png") || it.relativePath.endsWith(".xml"))
      }
    val hasProguard = project.files.any { it.relativePath.endsWith("proguard-rules.pro") }

    val criteria =
      listOf(
        HealthCheckCriterion(
          label = "AndroidManifest Present",
          passed = hasManifest,
          weight = 20,
          detail = if (hasManifest) "Manifest located" else "Missing AndroidManifest.xml",
        ),
        HealthCheckCriterion(
          label = "Gradle Build Script",
          passed = hasGradle,
          weight = 20,
          detail = if (hasGradle) "app/build.gradle configured" else "Missing app/build.gradle",
        ),
        HealthCheckCriterion(
          label = "Kotlin/Java Source Syntax",
          passed = hasSource && errCount == 0,
          weight = 25,
          detail =
            if (!hasSource) "No source files"
            else if (errCount == 0) "Zero blocking errors ($warnCount warnings)"
            else "$errCount blocking syntax/XML error(s) found",
        ),
        HealthCheckCriterion(
          label = "SDK Combination Valid",
          passed = !sdkErrors,
          weight = 15,
          detail = "min ${project.minSdk} / compile ${project.compileSdk} / target ${project.targetSdk}",
        ),
        HealthCheckCriterion(
          label = "Launcher Icon Resources",
          passed = hasLauncherIcon,
          weight = 10,
          detail = if (hasLauncherIcon) "Adaptive/mipmap icon ready" else "Missing launcher icon assets",
        ),
        HealthCheckCriterion(
          label = "ProGuard / Release Rules",
          passed = hasProguard,
          weight = 10,
          detail = if (hasProguard) "proguard-rules.pro configured" else "Missing proguard-rules.pro",
        ),
      )

    val score = criteria.sumOf { if (it.passed) it.weight else 0 }.coerceIn(0, 100)
    return ProjectHealthReport(
      score = score,
      errorCount = errCount,
      warningCount = warnCount,
      criteria = criteria,
    )
  }

  private val GRADLE_DEP_REGEX =
    Regex("""^\s*(implementation|api|compileOnly|runtimeOnly|testImplementation|androidTestImplementation|ksp|kapt)\s*\(?\s*['"]([^'"]+)['"]\s*\)?""")
  private val PERM_REGEX =
    Regex("""<uses-permission[^>]*android:name\s*=\s*["']([^"']+)["']""")
  private val CLASS_SYM_REGEX =
    Regex("""^\s*(?:public|private|internal|protected|open|abstract|sealed|data|final|\s)*(class|interface|object|enum)\s+([A-Za-z_][A-Za-z0-9_]*)""")
  private val KT_FUN_SYM_REGEX =
    Regex("""^\s*(?:suspend\s+|override\s+|private\s+|internal\s+|public\s+)*fun\s+([A-Za-z_][A-Za-z0-9_]*)\s*\(""")
  private val JAVA_METHOD_SYM_REGEX =
    Regex("""^\s*(?:public|private|protected)\s+(?:static\s+)?[A-Za-z0-9_<>\[\]]+\s+([A-Za-z_][A-Za-z0-9_]*)\s*\(""")
  private val XML_ID_SYM_REGEX = Regex("""android:id\s*=\s*["']@\+?id/([^"']+)["']""")

  fun inspectDependencies(project: AndroidProject): List<GradleDependencyEntry> {
    val out = mutableListOf<GradleDependencyEntry>()
    project.files
      .filter { it.relativePath.endsWith(".gradle") || it.relativePath.endsWith(".gradle.kts") }
      .forEach { file ->
        var idx = 0
        for (line in file.content.lineSequence()) {
          GRADLE_DEP_REGEX.find(line)?.let { match ->
            out.add(
              GradleDependencyEntry(
                configuration = match.groupValues[1],
                coordinate = match.groupValues[2],
                filePath = file.relativePath,
                line = idx + 1,
              ),
            )
          }
          idx++
        }
      }
    return out
  }

  fun inspectManifestPermissions(project: AndroidProject): List<ManifestPermissionEntry> {
    val manifest =
      project.files.firstOrNull { it.relativePath.endsWith("AndroidManifest.xml") }
        ?: return emptyList()
    return PERM_REGEX.findAll(manifest.content)
      .map { it.groupValues[1] }
      .distinct()
      .map { perm ->
        val shortName = perm.substringAfterLast('.')
        val (desc, level) = describePermission(shortName)
        ManifestPermissionEntry(permissionName = perm, description = desc, protectionLevel = level)
      }
      .toList()
  }

  private fun describePermission(shortName: String): Pair<String, String> =
    when (shortName) {
      "INTERNET" -> "Allows network sockets and HTTP/HTTPS API calls" to "Normal"
      "ACCESS_NETWORK_STATE" -> "Checks Wi-Fi or cellular connectivity state" to "Normal"
      "POST_NOTIFICATIONS" -> "Displays status and build notifications (Android 13+)" to "Runtime"
      "CAMERA" -> "Captures photos or video using device camera" to "Runtime"
      "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION" -> "Reads GPS or network location" to "Runtime"
      "RECORD_AUDIO" -> "Records audio from device microphone" to "Runtime"
      "VIBRATE" -> "Controls device haptic vibration" to "Normal"
      "BLUETOOTH_CONNECT", "BLUETOOTH_SCAN" -> "Discovers and pairs Bluetooth devices" to "Runtime"
      else -> "Android system capability: $shortName" to "System"
    }

  fun extractProjectSymbols(project: AndroidProject, maxSymbols: Int = 200): List<ProjectSymbol> {
    val symbols = mutableListOf<ProjectSymbol>()

    for (file in project.files) {
      if (file.isBinary) continue
      if (symbols.size >= maxSymbols) break
      when (file.language) {
        FileLanguage.KOTLIN, FileLanguage.JAVA -> {
          var idx = 0
          for (line in file.content.lineSequence()) {
            if (symbols.size >= maxSymbols) break
            CLASS_SYM_REGEX.find(line)?.let { m ->
              symbols.add(ProjectSymbol(m.groupValues[2], m.groupValues[1], file.relativePath, idx + 1))
            }
            if (file.language == FileLanguage.KOTLIN) {
              KT_FUN_SYM_REGEX.find(line)?.let { m ->
                symbols.add(ProjectSymbol(m.groupValues[1], "fun", file.relativePath, idx + 1))
              }
            } else {
              JAVA_METHOD_SYM_REGEX.find(line)?.let { m ->
                val name = m.groupValues[1]
                if (name !in setOf("if", "for", "while", "switch", "catch")) {
                  symbols.add(ProjectSymbol(name, "method", file.relativePath, idx + 1))
                }
              }
            }
            idx++
          }
        }
        FileLanguage.XML -> {
          var idx = 0
          for (line in file.content.lineSequence()) {
            if (symbols.size >= maxSymbols) break
            XML_ID_SYM_REGEX.find(line)?.let { m ->
              symbols.add(ProjectSymbol("@id/${m.groupValues[1]}", "xml-id", file.relativePath, idx + 1))
            }
            idx++
          }
        }
        else -> Unit
      }
    }
    return symbols
  }

  fun searchAcrossProject(
    project: AndroidProject,
    query: String,
    maxHits: Int = 150,
  ): List<ProjectSearchHit> {
    val q = query.trim()
    if (q.isBlank()) return emptyList()
    val hits = mutableListOf<ProjectSearchHit>()
    for (file in project.files) {
      if (file.isBinary) continue
      var idx = 0
      for (line in file.content.lineSequence()) {
        if (line.contains(q, ignoreCase = true)) {
          hits.add(ProjectSearchHit(file.relativePath, idx + 1, line.trim().take(160)))
          if (hits.size >= maxHits) return hits
        }
        idx++
      }
    }
    return hits
  }

  fun inspectApkArchive(context: Context, apkFile: File): ApkArchiveDetails {
    if (!apkFile.exists()) {
      return ApkArchiveDetails(
        fileName = apkFile.name,
        fileSizeBytes = 0L,
        packageName = "Unavailable",
        versionName = "-",
        versionCode = 0L,
        minSdk = 0,
        targetSdk = 0,
        permissions = emptyList(),
        parseSucceeded = false,
        note = "APK file does not exist on device storage.",
      )
    }
    return try {
      val pm = context.packageManager
      val flags = PackageManager.GET_PERMISSIONS
      val pkgInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
          pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
          @Suppress("DEPRECATION")
          pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
        }
      if (pkgInfo == null) {
        ApkArchiveDetails(
          fileName = apkFile.name,
          fileSizeBytes = apkFile.length(),
          packageName = "Invalid/Unsigned Archive",
          versionName = "-",
          versionCode = 0L,
          minSdk = 0,
          targetSdk = 0,
          permissions = emptyList(),
          parseSucceeded = false,
          note = "Archive metadata could not be parsed by PackageManager.",
        )
      } else {
        val verCode =
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pkgInfo.longVersionCode
          else @Suppress("DEPRECATION") pkgInfo.versionCode.toLong()
        val appInfo = pkgInfo.applicationInfo
        val minSdk =
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && appInfo != null) {
            appInfo.minSdkVersion
          } else {
            0
          }
        val targetSdk = appInfo?.targetSdkVersion ?: 0
        ApkArchiveDetails(
          fileName = apkFile.name,
          fileSizeBytes = apkFile.length(),
          packageName = pkgInfo.packageName.ifBlank { "Unknown" },
          versionName = pkgInfo.versionName ?: "1.0",
          versionCode = verCode,
          minSdk = minSdk,
          targetSdk = targetSdk,
          permissions = pkgInfo.requestedPermissions?.toList() ?: emptyList(),
          parseSucceeded = true,
        )
      }
    } catch (e: Exception) {
      ApkArchiveDetails(
        fileName = apkFile.name,
        fileSizeBytes = apkFile.length(),
        packageName = "Error",
        versionName = "-",
        versionCode = 0L,
        minSdk = 0,
        targetSdk = 0,
        permissions = emptyList(),
        parseSucceeded = false,
        note = e.message ?: "Failed inspecting APK",
      )
    }
  }

  fun defaultSnippets(): List<CodeSnippetEntity> =
    listOf(
      CodeSnippetEntity(
        title = "Kotlin Coroutine Background Task",
        language = "Kotlin",
        category = "Concurrency",
        description = "Launch an I/O task and update Android UI safely",
        isBuiltIn = true,
        code =
          """
          Thread {
              val result = "Background work complete"
              runOnUiThread {
                  // Update Android views safely
              }
          }.start()
          """.trimIndent(),
      ),
      CodeSnippetEntity(
        title = "Java Click Listener & Toast",
        language = "Java",
        category = "UI Events",
        description = "Attach click handler to an Android Button",
        isBuiltIn = true,
        code =
          """
          findViewById(R.id.btnAction).setOnClickListener(v -> {
              android.widget.Toast.makeText(this, "Action triggered", android.widget.Toast.LENGTH_SHORT).show();
          });
          """.trimIndent(),
      ),
      CodeSnippetEntity(
        title = "XML Material Card Container",
        language = "XML",
        category = "Layouts",
        description = "Clean LinearLayout card container for XML layouts",
        isBuiltIn = true,
        code =
          """
          <LinearLayout
              android:layout_width="match_parent"
              android:layout_height="wrap_content"
              android:orientation="vertical"
              android:padding="16dp"
              android:background="#121B30">
              <TextView
                  android:layout_width="wrap_content"
                  android:layout_height="wrap_content"
                  android:text="Card Title"
                  android:textColor="#00FF9D"
                  android:textSize="18sp" />
          </LinearLayout>
          """.trimIndent(),
      ),
      CodeSnippetEntity(
        title = "Gradle Material & AppCompat Dependency",
        language = "Gradle",
        category = "Dependencies",
        description = "Add AndroidX AppCompat and Material Components",
        isBuiltIn = true,
        code =
          """
          implementation 'androidx.appcompat:appcompat:1.7.0'
          implementation 'com.google.android.material:material:1.12.0'
          """.trimIndent(),
      ),
    )

  fun defaultPresets(): List<BuildPresetEntity> =
    listOf(
      BuildPresetEntity(
        name = "Modern Kotlin Debug (API 24-36)",
        buildType = "debug",
        minSdk = 24,
        compileSdk = 36,
        targetSdk = 36,
        gradleVersion = "8.11.1",
        agpVersion = "8.8.2",
        kotlinVersion = "2.1.10",
        javaVersion = "17",
        minifyEnabled = false,
      ),
      BuildPresetEntity(
        name = "Wide Compatibility Java (API 21-35)",
        buildType = "debug",
        minSdk = 21,
        compileSdk = 35,
        targetSdk = 35,
        gradleVersion = "8.9",
        agpVersion = "8.7.2",
        kotlinVersion = "2.0.21",
        javaVersion = "17",
        minifyEnabled = false,
      ),
      BuildPresetEntity(
        name = "Production Release Minified (API 24-36)",
        buildType = "release",
        minSdk = 24,
        compileSdk = 36,
        targetSdk = 36,
        gradleVersion = "8.11.1",
        agpVersion = "8.8.2",
        kotlinVersion = "2.1.10",
        javaVersion = "17",
        minifyEnabled = true,
      ),
    )
}
