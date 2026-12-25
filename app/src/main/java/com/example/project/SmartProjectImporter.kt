package com.example.project

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Inspects uploaded project archives, SAF folders, or standalone source files from My Files,
 * infers Android metadata (App Name, Package, Application ID, Language, Mode, SDK versions),
 * backfills any missing Gradle/Manifest/Resource scaffold files, and provides one-tap Gson
 * dependency + JSON asset injection for any project.
 */
object SmartProjectImporter {

  data class DetectedProjectMetadata(
    val appName: String,
    val packageName: String,
    val applicationId: String,
    val language: ProgrammingLanguage,
    val mode: ProjectMode,
    val minSdk: Int,
    val compileSdk: Int,
    val targetSdk: Int,
  )

  fun isSupportedImportFile(path: String): Boolean {
    val lower = path.lowercase()
    return lower.endsWith(".java") ||
      lower.endsWith(".kt") ||
      lower.endsWith(".kts") ||
      lower.endsWith(".xml") ||
      lower.endsWith(".gradle") ||
      lower.endsWith(".properties") ||
      lower.endsWith(".json") ||
      lower.endsWith(".yml") ||
      lower.endsWith(".yaml") ||
      lower.endsWith(".pro") ||
      lower.endsWith(".md") ||
      lower.endsWith(".txt") ||
      lower.endsWith(".png") ||
      lower.endsWith(".jpg") ||
      lower.endsWith(".jpeg") ||
      lower.endsWith(".webp") ||
      lower.endsWith(".ttf") ||
      lower.endsWith(".otf") ||
      lower.endsWith(".mp3") ||
      lower.endsWith(".wav") ||
      lower.endsWith(".ogg")
  }

  fun stripCommonWrapperFolder(files: List<ProjectFile>): List<ProjectFile> {
    if (files.isEmpty()) return files
    val firstSegs =
      files.mapNotNull { it.relativePath.substringBefore('/', "").takeIf { s -> s.isNotEmpty() } }.distinct()
    val allHaveSlash = files.all { it.relativePath.contains('/') }
    return if (allHaveSlash && firstSegs.size == 1 && firstSegs.first() !in setOf("app", "gradle", "src")) {
      val prefix = firstSegs.first() + "/"
      files.map { it.copy(relativePath = it.relativePath.removePrefix(prefix)) }
    } else {
      files
    }
  }

  /**
   * Maps loose or standalone source files (e.g., MainActivity.kt, activity_main.xml, model.json)
   * picked from My Files into their proper Android Gradle directory structure, while preserving
   * already-structured project paths cleanly.
   */
  fun normalizeUploadedFiles(
    rawFiles: List<ProjectFile>,
    defaultPackageHint: String = "com.nebula.imported",
  ): List<ProjectFile> {
    val unwrapped = stripCommonWrapperFolder(rawFiles)
    // Detect package hint across any source files first
    val inferredPkg =
      unwrapped
        .asSequence()
        .filter { !it.isBinary && (it.relativePath.endsWith(".java") || it.relativePath.endsWith(".kt")) }
        .mapNotNull { ProjectScaffolder.extractPackageName(it.content) }
        .firstOrNull()
        ?.let { sanitizePackageName(it) }
        ?: sanitizePackageName(defaultPackageHint)

    val deduped = linkedMapOf<String, ProjectFile>()
    for (file in unwrapped) {
      val norm = file.relativePath.replace('\\', '/').trimStart('/')
      if (norm.isBlank() || norm.contains("..")) continue
      val resolvedPath = resolveAndroidTargetPath(norm, file, inferredPkg)
      deduped[resolvedPath] = file.copy(relativePath = resolvedPath, isAutoManaged = false)
    }
    return deduped.values.sortedBy { it.relativePath }
  }

  private fun resolveAndroidTargetPath(
    normPath: String,
    file: ProjectFile,
    inferredPkg: String,
  ): String {
    // Already looks like a proper structured project path
    if (normPath.startsWith("app/") ||
      normPath.startsWith("gradle/") ||
      normPath == "build.gradle" ||
      normPath == "build.gradle.kts" ||
      normPath == "settings.gradle" ||
      normPath == "settings.gradle.kts" ||
      normPath == "gradle.properties" ||
      normPath == "gradlew" ||
      normPath == "gradlew.bat"
    ) {
      return normPath
    }
    // If project root starts at "src/main/...", prefix with "app/"
    if (normPath.startsWith("src/main/")) {
      return "app/$normPath"
    }

    val fileName = normPath.substringAfterLast('/')
    val lower = fileName.lowercase()
    return when {
      lower.endsWith(".java") || lower.endsWith(".kt") -> {
        val pkg = ProjectScaffolder.extractPackageName(file.content)?.let { sanitizePackageName(it) } ?: inferredPkg
        val pkgPath = pkg.replace('.', '/')
        "app/src/main/java/$pkgPath/$fileName"
      }
      lower == "androidmanifest.xml" -> "app/src/main/AndroidManifest.xml"
      lower == "google-services.json" -> "app/google-services.json"
      lower.endsWith(".json") -> "app/src/main/assets/$fileName"
      lower == "build.gradle" || lower == "build.gradle.kts" ->
        if (file.content.contains("android") || file.content.contains("defaultConfig")) "app/$fileName" else fileName
      lower == "proguard-rules.pro" -> "app/proguard-rules.pro"
      lower == "strings.xml" || lower == "colors.xml" || lower == "themes.xml" || lower == "styles.xml" || lower == "arrays.xml" ->
        "app/src/main/res/values/$fileName"
      lower.endsWith(".xml") -> {
        val text = file.content
        when {
          lower.startsWith("activity_") ||
            lower.startsWith("fragment_") ||
            lower.startsWith("item_") ||
            lower.startsWith("dialog_") ||
            text.contains("<LinearLayout") ||
            text.contains("<ConstraintLayout") ||
            text.contains("<RelativeLayout") ||
            text.contains("<FrameLayout") ||
            text.contains("<androidx.") -> "app/src/main/res/layout/$fileName"
          lower.startsWith("ic_") || text.contains("<vector") || text.contains("<shape") ->
            "app/src/main/res/drawable/$fileName"
          lower == "backup_rules.xml" || lower == "data_extraction_rules.xml" || lower == "network_security_config.xml" ->
            "app/src/main/res/xml/$fileName"
          else -> "app/src/main/res/values/$fileName"
        }
      }
      file.isBinary && (lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".webp")) ->
        "app/src/main/res/drawable/$fileName"
      file.isBinary && (lower.endsWith(".ttf") || lower.endsWith(".otf")) ->
        "app/src/main/res/font/${fileName.lowercase().replace('-', '_')}"
      normPath.contains('/') -> normPath
      else -> "app/src/main/assets/$fileName"
    }
  }

  fun detectProjectMetadata(
    files: List<ProjectFile>,
    fallbackName: String,
  ): DetectedProjectMetadata {
    val stringsXml = files.firstOrNull { it.relativePath.endsWith("res/values/strings.xml") }?.content.orEmpty()
    val manifestXml = files.firstOrNull { it.relativePath.endsWith("AndroidManifest.xml") }?.content.orEmpty()
    val settingsGradle =
      files.firstOrNull { it.relativePath == "settings.gradle" || it.relativePath == "settings.gradle.kts" }?.content.orEmpty()
    val appGradle =
      files.firstOrNull { it.relativePath == "app/build.gradle" || it.relativePath == "app/build.gradle.kts" }?.content.orEmpty()

    val appNameFromStrings =
      Regex("""<string\s+name\s*=\s*["']app_name["']\s*>([^<]+)</string>""")
        .find(stringsXml)?.groupValues?.getOrNull(1)?.trim()
    val appNameFromSettings =
      Regex("""rootProject\.name\s*=\s*["']([^"']+)["']""")
        .find(settingsGradle)?.groupValues?.getOrNull(1)?.trim()
    val appNameFromMainActivity =
      files
        .firstOrNull { it.fileName.startsWith("MainActivity.") || it.relativePath.endsWith(".kt") || it.relativePath.endsWith(".java") }
        ?.let { Regex("""(?:class|object)\s+([A-Za-z0-9_]+)""").find(it.content)?.groupValues?.getOrNull(1) }
        ?.takeIf { it != "MainActivity" }

    val cleanFallback =
      fallbackName
        .removeSuffix(".zip")
        .replace(Regex("""[_-]+"""), " ")
        .trim()
    val resolvedName =
      appNameFromStrings?.takeIf { it.isNotBlank() }
        ?: appNameFromSettings?.takeIf { it.isNotBlank() }
        ?: cleanFallback.takeIf { it.isNotBlank() }
        ?: appNameFromMainActivity
        ?: "UploadedApp"

    val pkgFromGradle =
      Regex("""namespace\s*=?\s*["']([a-zA-Z_][a-zA-Z0-9_.]*)["']""")
        .find(appGradle)?.groupValues?.getOrNull(1)
    val pkgFromManifest =
      Regex("""<manifest\b[^>]*\bpackage\s*=\s*["']([a-zA-Z_][a-zA-Z0-9_.]*)["']""")
        .find(manifestXml)?.groupValues?.getOrNull(1)
    val pkgFromSources =
      files
        .sortedByDescending { it.relativePath.endsWith("MainActivity.kt") || it.relativePath.endsWith("MainActivity.java") }
        .firstOrNull { it.relativePath.endsWith(".kt") || it.relativePath.endsWith(".java") }
        ?.let { ProjectScaffolder.extractPackageName(it.content) }

    val resolvedPackage =
      sanitizePackageName(pkgFromGradle ?: pkgFromManifest ?: pkgFromSources ?: "com.nebula.imported")

    val appIdFromGradle =
      Regex("""applicationId\s*=?\s*["']([a-zA-Z_][a-zA-Z0-9_.]*)["']""")
        .find(appGradle)?.groupValues?.getOrNull(1)
    val resolvedAppId = sanitizePackageName(appIdFromGradle ?: resolvedPackage)

    val minSdk =
      Regex("""minSdk(?:Version)?\s*=?\s*(\d+)""")
        .find(appGradle)?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(21, 37) ?: 24
    val compileSdk =
      Regex("""compileSdk(?:Version)?\s*=?\s*(\d+)""")
        .find(appGradle)?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(28, 38) ?: 36
    val targetSdk =
      Regex("""targetSdk(?:Version)?\s*=?\s*(\d+)""")
        .find(appGradle)?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(24, 38) ?: compileSdk

    val hasKotlinFiles =
      files.any { it.relativePath.endsWith(".kt") } ||
        appGradle.contains("kotlin.android") ||
        appGradle.contains("org.jetbrains.kotlin")
    val hasJavaFiles = files.any { it.relativePath.endsWith(".java") }
    val resolvedLang =
      when {
        hasKotlinFiles && hasJavaFiles -> ProgrammingLanguage.JAVA_AND_KOTLIN
        hasKotlinFiles -> ProgrammingLanguage.KOTLIN
        else -> ProgrammingLanguage.JAVA
      }

    val sourceCount = files.count { it.relativePath.endsWith(".java") || it.relativePath.endsWith(".kt") }
    val hasLayout = files.any { it.relativePath.contains("res/layout/") }
    val hasAppGradle = files.any { it.relativePath == "app/build.gradle" || it.relativePath == "app/build.gradle.kts" }
    val resolvedMode =
      if (!hasAppGradle && !hasLayout && sourceCount <= 1) {
        ProjectMode.SINGLE_JAVA
      } else {
        ProjectMode.FULL_PROJECT
      }

    return DetectedProjectMetadata(
      appName = resolvedName,
      packageName = resolvedPackage,
      applicationId = resolvedAppId,
      language = resolvedLang,
      mode = resolvedMode,
      minSdk = minSdk,
      compileSdk = compileSdk,
      targetSdk = targetSdk,
    )
  }

  /**
   * Builds a complete, build-ready [AndroidProject] from uploaded raw files, preserving all
   * uploaded code/resources/configs verbatim and backfilling any missing Gradle/Manifest/theme
   * files if a user uploaded partial source files.
   */
  fun buildSmartProject(
    fallbackName: String,
    rawFiles: List<ProjectFile>,
    externalProjectsRootDir: File,
    allocateFolderName: (String) -> String,
    projectId: String = UUID.randomUUID().toString(),
  ): AndroidProject {
    val normalized = normalizeUploadedFiles(rawFiles)
    val meta = detectProjectMetadata(normalized, fallbackName)

    val scaffoldConfig =
      ProjectCreationConfig(
        name = meta.appName,
        packageName = meta.packageName,
        applicationId = meta.applicationId,
        mode = meta.mode,
        language = meta.language,
        template = if (meta.language == ProgrammingLanguage.KOTLIN) ProjectTemplate.KOTLIN_APP else ProjectTemplate.JAVA_APP,
        minSdk = meta.minSdk,
        compileSdk = meta.compileSdk,
        targetSdk = meta.targetSdk,
      )

    val scaffoldFiles = ProjectScaffolder.createProjectFiles(scaffoldConfig)
    val uploadedPaths = normalized.map { it.relativePath }.toSet()

    val hasUploadedMainActivity =
      normalized.any {
        it.relativePath.endsWith("/MainActivity.kt") || it.relativePath.endsWith("/MainActivity.java")
      }
    val hasUploadedAppGradleKts = "app/build.gradle.kts" in uploadedPaths
    val hasUploadedRootGradleKts = "build.gradle.kts" in uploadedPaths
    val hasUploadedSettingsKts = "settings.gradle.kts" in uploadedPaths
    val hasUploadedAnySource =
      normalized.any { it.relativePath.endsWith(".java") || it.relativePath.endsWith(".kt") }
    val hasCustomPngIcon =
      normalized.any {
        it.isBinary &&
          (it.relativePath.contains("ic_launcher.png") || it.relativePath.contains("ic_launcher_foreground.png"))
      }

    val merged = linkedMapOf<String, ProjectFile>()
    for (support in scaffoldFiles) {
      val path = support.relativePath
      // Skip conflicting default files when user supplied an equivalent Kotlin DSL or custom Activity
      if (hasUploadedMainActivity && (path.endsWith("/MainActivity.kt") || path.endsWith("/MainActivity.java"))) {
        continue
      }
      if (hasUploadedAnySource && (path.endsWith("/AppUtils.kt") || path.endsWith("/AppUtils.java"))) {
        continue
      }
      if (hasUploadedAppGradleKts && path == "app/build.gradle") continue
      if (hasUploadedRootGradleKts && path == "build.gradle") continue
      if (hasUploadedSettingsKts && path == "settings.gradle") continue
      if (hasCustomPngIcon && path == "app/src/main/res/drawable/ic_launcher_foreground.xml") continue

      merged[path] = support.copy(isAutoManaged = meta.mode == ProjectMode.SINGLE_JAVA)
    }

    // Uploaded files always take priority
    for (uploaded in normalized) {
      merged[uploaded.relativePath] = uploaded.copy(isAutoManaged = false)
    }

    val now = System.currentTimeMillis()
    val folderName = allocateFolderName(meta.appName)
    val extDir = File(externalProjectsRootDir, folderName)

    val baseProject =
      AndroidProject(
        id = projectId,
        name = meta.appName,
        packageName = meta.packageName,
        applicationId = meta.applicationId,
        projectLocation = extDir.absolutePath,
        folderName = folderName,
        mode = meta.mode,
        programmingLanguage = meta.language,
        template = scaffoldConfig.template,
        minSdk = meta.minSdk,
        compileSdk = meta.compileSdk,
        targetSdk = meta.targetSdk,
        hasCustomIcon = hasCustomPngIcon,
        createdAt = now,
        updatedAt = now,
        files = merged.values.sortedBy { it.relativePath },
      )
    return ProjectScaffolder.ensureNetworkPermissionsIfUsed(baseProject)
  }

  /**
   * Injects Google Gson (`com.google.code.gson:gson:2.11.0`) into any project's
   * `app/build.gradle` or `app/build.gradle.kts` without duplicating if already declared.
   * Returns `Pair(updatedProject, wasNewlyAdded)`.
   */
  fun injectGsonDependency(
    project: AndroidProject,
    includeRetrofitGsonConverter: Boolean = false,
  ): Pair<AndroidProject, Boolean> {
    val targetFile =
      project.files.firstOrNull { it.relativePath == "app/build.gradle.kts" }
        ?: project.files.firstOrNull { it.relativePath == "app/build.gradle" }

    val gsonCoordinate = "com.google.code.gson:gson:2.11.0"
    val converterCoordinate = "com.squareup.retrofit2:converter-gson:2.11.0"

    if (targetFile == null) {
      val createdGradle =
        ProjectScaffolder.createProjectFiles(
          ProjectCreationConfig(
            name = project.name,
            packageName = project.packageName,
            applicationId = project.applicationId,
            language = project.programmingLanguage,
            minSdk = project.minSdk,
            compileSdk = project.compileSdk,
            targetSdk = project.targetSdk,
          ),
        ).first { it.relativePath == "app/build.gradle" }
      val enriched = injectGsonIntoGradleContent(createdGradle.content, isKts = false, gsonCoordinate, converterCoordinate, includeRetrofitGsonConverter)
      val nextFiles = (project.files + createdGradle.copy(content = enriched, isAutoManaged = false)).sortedBy { it.relativePath }
      return project.copy(files = nextFiles, updatedAt = System.currentTimeMillis()) to true
    }

    val isKts = targetFile.relativePath.endsWith(".kts")
    val hasGsonAlready = targetFile.content.contains("com.google.code.gson:gson")
    val hasConverterAlready = !includeRetrofitGsonConverter || targetFile.content.contains("converter-gson")
    if (hasGsonAlready && hasConverterAlready) {
      return project to false
    }

    val updatedContent =
      injectGsonIntoGradleContent(
        gradleContent = targetFile.content,
        isKts = isKts,
        gsonCoordinate = gsonCoordinate,
        converterCoordinate = converterCoordinate,
        includeConverter = includeRetrofitGsonConverter && !targetFile.content.contains("converter-gson"),
      )

    val nextFiles =
      project.files.map { f ->
        if (f.relativePath == targetFile.relativePath) f.copy(content = updatedContent, isAutoManaged = false) else f
      }
    return project.copy(files = nextFiles, updatedAt = System.currentTimeMillis()) to true
  }

  private fun injectGsonIntoGradleContent(
    gradleContent: String,
    isKts: Boolean,
    gsonCoordinate: String,
    converterCoordinate: String,
    includeConverter: Boolean,
  ): String {
    val additions =
      buildString {
        if (!gradleContent.contains("com.google.code.gson:gson")) {
          if (isKts) {
            appendLine("    implementation(\"$gsonCoordinate\")")
          } else {
            appendLine("    implementation '$gsonCoordinate'")
          }
        }
        if (includeConverter && !gradleContent.contains("converter-gson")) {
          if (isKts) {
            appendLine("    implementation(\"$converterCoordinate\")")
          } else {
            appendLine("    implementation '$converterCoordinate'")
          }
        }
      }.trimEnd('\n')

    if (additions.isBlank()) return gradleContent

    val depsMatch = Regex("""\bdependencies\s*\{""").find(gradleContent)
    return if (depsMatch != null) {
      val insertPos = depsMatch.range.last + 1
      buildString {
        append(gradleContent, 0, insertPos)
        append('\n')
        append(additions)
        append('\n')
        append(gradleContent, insertPos, gradleContent.length)
      }
    } else {
      gradleContent.trimEnd() + "\n\ndependencies {\n$additions\n}\n"
    }
  }

  /**
   * Adds or replaces a `.json` file (either `app/google-services.json` or an asset JSON under
   * `app/src/main/assets/<name>.json`) inside any project.
   */
  fun addOrReplaceJsonFile(
    project: AndroidProject,
    rawFileName: String,
    jsonContent: String,
    placeInAssets: Boolean = true,
  ): AndroidProject {
    val cleanBase = rawFileName.substringAfterLast('/').substringAfterLast('\\').trim().ifBlank { "data.json" }
    val withExt = if (cleanBase.lowercase().endsWith(".json")) cleanBase else "$cleanBase.json"
    val targetPath =
      when {
        withExt.equals("google-services.json", ignoreCase = true) -> "app/google-services.json"
        placeInAssets -> "app/src/main/assets/$withExt"
        else -> {
          val rawSafe =
            withExt.lowercase().replace(Regex("[^a-z0-9_]"), "_").trim('_').ifBlank { "data_json" }
          val finalRaw = if (rawSafe.endsWith("_json")) rawSafe.removeSuffix("_json") + ".json" else rawSafe
          "app/src/main/res/raw/$finalRaw"
        }
      }

    val formattedContent = prettyFormatJsonIfValid(jsonContent)
    val newFile =
      ProjectFile(
        relativePath = targetPath,
        content = formattedContent,
        isAutoManaged = false,
      )
    val merged =
      (project.files.filterNot { it.relativePath == targetPath } + newFile).sortedBy { it.relativePath }
    return project.copy(files = merged, updatedAt = System.currentTimeMillis())
  }

  fun createSampleGsonConfigJson(project: AndroidProject): String =
    JSONObject()
      .apply {
        put("appName", project.name)
        put("packageName", project.packageName)
        put("applicationId", project.applicationId)
        put("versionName", project.versionName)
        put("gsonEnabled", true)
        put(
          "features",
          JSONArray().apply {
            put("offline_cache")
            put("json_serialization")
          },
        )
      }
      .toString(2)

  private fun prettyFormatJsonIfValid(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return "{}\n"
    return runCatching {
      when {
        trimmed.startsWith("[") -> JSONArray(trimmed).toString(2) + "\n"
        trimmed.startsWith("{") -> JSONObject(trimmed).toString(2) + "\n"
        else -> raw
      }
    }.getOrDefault(raw)
  }

  private fun sanitizePackageName(pkg: String): String {
    val cleaned =
      pkg
        .lowercase()
        .replace(Regex("[^a-z0-9_.]"), "")
        .split('.')
        .filter { it.isNotBlank() && it.first().isLetter() }
        .joinToString(".")
    return if (cleaned.contains('.')) cleaned else "com.nebula.imported"
  }
}
