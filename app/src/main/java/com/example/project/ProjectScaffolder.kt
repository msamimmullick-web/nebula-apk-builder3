package com.example.project

import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader

object ProjectScaffolder {

  fun createProjectFiles(
    appName: String,
    packageName: String,
    mode: ProjectMode,
    versionCode: Int = 1,
    versionName: String = "1.0.0",
    minSdk: Int = 24,
    targetSdk: Int = 35,
  ): List<ProjectFile> {
    return createProjectFiles(
      ProjectCreationConfig(
        name = appName,
        packageName = packageName,
        applicationId = packageName,
        mode = mode,
        language = ProgrammingLanguage.JAVA,
        template = if (mode == ProjectMode.SINGLE_JAVA) ProjectTemplate.JAVA_APP else ProjectTemplate.JAVA_APP,
        minSdk = minSdk,
        compileSdk = targetSdk,
        targetSdk = targetSdk,
        versionName = versionName,
        versionCode = versionCode,
      ),
    )
  }

  fun createProjectFiles(config: ProjectCreationConfig): List<ProjectFile> {
    val pkgPath = config.packageName.replace('.', '/')
    val isSingle = config.mode == ProjectMode.SINGLE_JAVA
    val useKotlin =
      config.language == ProgrammingLanguage.KOTLIN ||
        config.language == ProgrammingLanguage.JAVA_AND_KOTLIN ||
        config.template == ProjectTemplate.KOTLIN_APP
    val usesJava =
      config.language == ProgrammingLanguage.JAVA ||
        config.language == ProgrammingLanguage.JAVA_AND_KOTLIN

    val files = mutableListOf<ProjectFile>()

    // Primary Activity source
    if (config.language == ProgrammingLanguage.KOTLIN ||
      (config.language != ProgrammingLanguage.JAVA && config.template == ProjectTemplate.KOTLIN_APP)
    ) {
      files.add(
        ProjectFile(
          relativePath = "app/src/main/java/$pkgPath/MainActivity.kt",
          content = generateMainActivityKotlin(config),
          isAutoManaged = false,
        ),
      )
    } else {
      files.add(
        ProjectFile(
          relativePath = "app/src/main/java/$pkgPath/MainActivity.java",
          content = generateMainActivityJava(config),
          isAutoManaged = false,
        ),
      )
    }

    // Core Manifest, Resources, Icons & Gradle
    files.addAll(
      listOf(
        ProjectFile(
          relativePath = "app/src/main/AndroidManifest.xml",
          content = generateManifestXml(config),
          isAutoManaged = isSingle,
        ),
        ProjectFile(
          relativePath = "app/src/main/res/layout/activity_main.xml",
          content = generateActivityMainXml(config),
          isAutoManaged = isSingle,
        ),
        ProjectFile(
          relativePath = "app/src/main/res/values/strings.xml",
          content = generateStringsXml(config.name),
          isAutoManaged = isSingle,
        ),
        ProjectFile(
          relativePath = "app/src/main/res/values/colors.xml",
          content = generateColorsXml(),
          isAutoManaged = isSingle,
        ),
        ProjectFile(
          relativePath = "app/src/main/res/values/themes.xml",
          content = generateThemesXml(),
          isAutoManaged = isSingle,
        ),
        ProjectFile(
          relativePath = "app/src/main/res/drawable/ic_launcher_background.xml",
          content = generateLauncherBgXml(),
          isAutoManaged = isSingle,
        ),
        ProjectFile(
          relativePath = "app/src/main/res/drawable/ic_launcher_foreground.xml",
          content = generateLauncherFgXml(),
          isAutoManaged = isSingle,
        ),
        ProjectFile(
          relativePath = "app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml",
          content = generateAdaptiveIconXml(),
          isAutoManaged = isSingle,
        ),
        ProjectFile(
          relativePath = "app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml",
          content = generateAdaptiveIconXml(),
          isAutoManaged = isSingle,
        ),
        ProjectFile(
          relativePath = "app/build.gradle",
          content = generateAppBuildGradle(config, useKotlin),
          isAutoManaged = isSingle,
        ),
        ProjectFile(
          relativePath = "app/proguard-rules.pro",
          content = "# Add project specific ProGuard / R8 rules here.\n-keepattributes SourceFile,LineNumberTable\n",
          isAutoManaged = isSingle,
        ),
        ProjectFile(
          relativePath = "build.gradle",
          content = generateRootBuildGradle(config, useKotlin),
          isAutoManaged = isSingle,
        ),
        ProjectFile(
          relativePath = "settings.gradle",
          content = generateSettingsGradle(config.name),
          isAutoManaged = isSingle,
        ),
        ProjectFile(
          relativePath = "gradle.properties",
          content = generateGradleProperties(),
          isAutoManaged = isSingle,
        ),
        ProjectFile(
          relativePath = "gradle/wrapper/gradle-wrapper.properties",
          content = generateGradleWrapperProperties(config.gradleVersion),
          isAutoManaged = isSingle,
        ),
      ),
    )

    if (!isSingle) {
      if (useKotlin) {
        files.add(
          ProjectFile(
            relativePath = "app/src/main/java/$pkgPath/AppUtils.kt",
            content = generateHelperKotlin(config.packageName),
            isAutoManaged = false,
          ),
        )
      }
      if (usesJava) {
        files.add(
          ProjectFile(
            relativePath = "app/src/main/java/$pkgPath/AppUtils.java",
            content = generateHelperJava(config.packageName),
            isAutoManaged = false,
          ),
        )
      }
    }

    if (config.initialFiles.isEmpty()) {
      return files
    }
    val merged = files.associateBy { it.relativePath }.toMutableMap()
    val hasAiMainActivity =
      config.initialFiles.any {
        val norm = it.relativePath.replace('\\', '/').trimStart('/')
        norm.endsWith("/MainActivity.java") || norm.endsWith("/MainActivity.kt")
      }
    if (hasAiMainActivity) {
      val defaultMainPath =
        if (config.language == ProgrammingLanguage.KOTLIN) "app/src/main/java/$pkgPath/MainActivity.kt"
        else "app/src/main/java/$pkgPath/MainActivity.java"
      val aiMainPaths =
        config.initialFiles
          .map { it.relativePath.replace('\\', '/').trimStart('/') }
          .filter { it.endsWith("/MainActivity.java") || it.endsWith("/MainActivity.kt") }
          .toSet()
      if (defaultMainPath !in aiMainPaths) {
        merged.remove(defaultMainPath)
      }
    }
    for (custom in config.initialFiles) {
      val cleanRel = custom.relativePath.replace('\\', '/').trimStart('/')
      if (cleanRel.isNotBlank() && !cleanRel.contains("..")) {
        merged[cleanRel] = custom.copy(relativePath = cleanRel, isAutoManaged = false)
      }
    }
    var resultFiles = merged.values.sortedBy { it.relativePath }
    if (config.includeInternetPermission || config.allowCleartextTraffic) {
      resultFiles =
        applyManifestNetworkOptions(
          files = resultFiles,
          includeInternet = config.includeInternetPermission,
          allowCleartext = config.allowCleartextTraffic,
        )
    }
    return resultFiles
  }

  fun applyManifestNetworkOptions(
    files: List<ProjectFile>,
    includeInternet: Boolean,
    allowCleartext: Boolean,
  ): List<ProjectFile> {
    val manifest = files.firstOrNull { it.relativePath == "app/src/main/AndroidManifest.xml" } ?: return files
    var updatedXml = manifest.content
    if (includeInternet) {
      val hasInternet = updatedXml.contains("android.permission.INTERNET")
      val hasNetState = updatedXml.contains("android.permission.ACCESS_NETWORK_STATE")
      if (!hasInternet || !hasNetState) {
        val additions =
          buildString {
            if (!hasInternet) {
              append("    <uses-permission android:name=\"android.permission.INTERNET\" />\n")
            }
            if (!hasNetState) {
              append("    <uses-permission android:name=\"android.permission.ACCESS_NETWORK_STATE\" />\n")
            }
          }
        val manifestTagMatch = Regex("""<manifest\b[^>]*>""").find(updatedXml)
        if (manifestTagMatch != null) {
          val pos = manifestTagMatch.range.last + 1
          updatedXml =
            buildString {
              append(updatedXml, 0, pos)
              append('\n')
              append(additions)
              append(updatedXml, pos, updatedXml.length)
            }
        }
      }
    }
    if (allowCleartext && !updatedXml.contains("android:usesCleartextTraffic")) {
      val appTagMatch = Regex("""<application\b""").find(updatedXml)
      if (appTagMatch != null) {
        val pos = appTagMatch.range.last + 1
        updatedXml =
          buildString {
            append(updatedXml, 0, pos)
            append("\n        android:usesCleartextTraffic=\"true\"")
            append(updatedXml, pos, updatedXml.length)
          }
      }
    }
    if (updatedXml == manifest.content) return files
    return files.map { f -> if (f.relativePath == manifest.relativePath) f.copy(content = updatedXml) else f }
  }

  /**
   * Preserves custom uploaded icons, package names, and Kotlin/Java MainActivity while keeping
   * support files synchronized for Single File Mode projects.
   */
  fun ensureSingleJavaSupportFiles(project: AndroidProject): AndroidProject {
    if (project.mode != ProjectMode.SINGLE_JAVA) return project
    val existingMain =
      project.files.firstOrNull {
        it.relativePath.endsWith("MainActivity.kt") || it.relativePath.endsWith("MainActivity.java")
      }
    val detectedPackage =
      existingMain?.let { extractPackageName(it.content) } ?: project.packageName
    val isKt = existingMain?.relativePath?.endsWith(".kt") == true
    val pkgPath = detectedPackage.replace('.', '/')
    val resolvedMainPath =
      if (isKt) "app/src/main/java/$pkgPath/MainActivity.kt"
      else "app/src/main/java/$pkgPath/MainActivity.java"

    val updatedScaffold =
      createProjectFiles(
        ProjectCreationConfig(
          name = project.name,
          packageName = detectedPackage,
          applicationId = project.applicationId.ifBlank { detectedPackage },
          mode = ProjectMode.SINGLE_JAVA,
          language = if (isKt) ProgrammingLanguage.KOTLIN else project.programmingLanguage,
          template = project.template,
          minSdk = project.minSdk,
          compileSdk = project.compileSdk,
          targetSdk = project.targetSdk,
          gradleVersion = project.gradleVersion,
          agpVersion = project.agpVersion,
          javaVersion = project.javaVersion,
          kotlinVersion = project.kotlinVersion,
          buildConfiguration = project.buildConfiguration,
          versionName = project.versionName,
          versionCode = project.versionCode,
        ),
      )

    // Preserve any binary icon assets or user custom launcher PNGs
    val preservedBinaryFiles =
      project.files.filter { it.isBinary }
    val hasCustomPngIcon =
      preservedBinaryFiles.any { it.relativePath.contains("ic_launcher_foreground.png") }

    val merged =
      updatedScaffold
        .filterNot { tmpl ->
          hasCustomPngIcon && tmpl.relativePath == "app/src/main/res/drawable/ic_launcher_foreground.xml"
        }
        .map { templateFile ->
          if (templateFile.relativePath == resolvedMainPath && existingMain != null) {
            existingMain.copy(relativePath = resolvedMainPath, isAutoManaged = false)
          } else {
            val existingBinaryOverride =
              preservedBinaryFiles.firstOrNull { it.relativePath == templateFile.relativePath }
            existingBinaryOverride ?: templateFile
          }
        } +
        preservedBinaryFiles.filter { bin ->
          updatedScaffold.none { it.relativePath == bin.relativePath }
        }

    return ensureNetworkPermissionsIfUsed(
      project.copy(packageName = detectedPackage, files = merged.sortedBy { it.relativePath }),
    )
  }

  /**
   * Automatically ensures `android.permission.INTERNET` and `ACCESS_NETWORK_STATE` are present in
   * the project's AndroidManifest.xml whenever any source file uses WebView, HTTP clients, sockets,
   * or URLs, preventing "No internet connection" / ERR_INTERNET_DISCONNECTED in built APKs.
   */
  fun ensureNetworkPermissionsIfUsed(project: AndroidProject): AndroidProject {
    val usesNetwork =
      project.template == ProjectTemplate.WEBVIEW_APP ||
        project.template == ProjectTemplate.API_CLIENT ||
        project.files.any { f ->
          !f.isBinary &&
            (f.relativePath.endsWith(".kt") || f.relativePath.endsWith(".java")) &&
            NETWORK_API_USAGE_REGEX.containsMatchIn(f.content)
        }
    if (!usesNetwork) return project

    val manifestFile =
      project.files.firstOrNull { it.relativePath == "app/src/main/AndroidManifest.xml" }
        ?: return project
    val hasInternet = manifestFile.content.contains("android.permission.INTERNET")
    val hasNetState = manifestFile.content.contains("android.permission.ACCESS_NETWORK_STATE")
    if (hasInternet && hasNetState) return project

    val additions =
      buildString {
        if (!hasInternet) {
          append("    <uses-permission android:name=\"android.permission.INTERNET\" />\n")
        }
        if (!hasNetState) {
          append("    <uses-permission android:name=\"android.permission.ACCESS_NETWORK_STATE\" />\n")
        }
      }

    val manifestTagMatch = Regex("""<manifest\b[^>]*>""").find(manifestFile.content) ?: return project
    val insertPos = manifestTagMatch.range.last + 1
    val updatedXml =
      buildString {
        append(manifestFile.content, 0, insertPos)
        append('\n')
        append(additions)
        append(manifestFile.content, insertPos, manifestFile.content.length)
      }
    if (updatedXml == manifestFile.content) return project

    val updatedFiles =
      project.files.map { f ->
        if (f.relativePath == manifestFile.relativePath) f.copy(content = updatedXml) else f
      }
    return project.copy(files = updatedFiles)
  }

  private val NETWORK_API_USAGE_REGEX =
    Regex(
      """\b(WebView|WebViewClient|HttpURLConnection|HttpsURLConnection|OkHttpClient|Retrofit|URL\(|Socket\(|ServerSocket\(|DownloadManager|MediaPlayer)\b|https?://""",
    )

  fun extractPackageName(source: String): String? {
    val match =
      Regex("""^\s*package\s+([a-zA-Z_][a-zA-Z0-9_.]*)\s*;?""", RegexOption.MULTILINE).find(source)
    return match?.groupValues?.get(1)
  }

  fun updateProjectGradleSdks(
    project: AndroidProject,
    minSdk: Int,
    compileSdk: Int,
    targetSdk: Int,
  ): AndroidProject {
    val updatedFiles =
      project.files.map { file ->
        when (file.relativePath) {
          "app/build.gradle", "app/build.gradle.kts" -> {
            var next = file.content
            next =
              next.replace(Regex("""(compileSdk\s*=?\s*)\d+"""), "${'$'}1$compileSdk")
            next =
              next.replace(Regex("""(minSdk\s*=?\s*)\d+"""), "${'$'}1$minSdk")
            next =
              next.replace(Regex("""(targetSdk\s*=?\s*)\d+"""), "${'$'}1$targetSdk")
            file.copy(content = next)
          }
          else -> file
        }
      }
    return project.copy(
      minSdk = minSdk,
      compileSdk = compileSdk,
      targetSdk = targetSdk,
      files = updatedFiles,
      updatedAt = System.currentTimeMillis(),
    )
  }

  fun validateProject(project: AndroidProject): List<String> {
    val errors = mutableListOf<String>()
    if (project.files.isEmpty()) {
      errors.add("Project contains no files.")
      return errors
    }
    val hasManifest = project.files.any { it.relativePath.endsWith("AndroidManifest.xml") }
    val hasAppGradle =
      project.files.any {
        it.relativePath == "app/build.gradle" || it.relativePath == "app/build.gradle.kts"
      }
    val sourceFiles =
      project.files.filter {
        it.relativePath.endsWith(".java") || it.relativePath.endsWith(".kt")
      }
    if (!hasManifest) errors.add("Missing app/src/main/AndroidManifest.xml")
    if (!hasAppGradle) errors.add("Missing app/build.gradle")
    if (sourceFiles.isEmpty()) errors.add("Project has no Java or Kotlin source files.")

    SdkCatalogRepository.validateSdkCombination(project.minSdk, project.compileSdk, project.targetSdk)
      .filter { it.isError }
      .forEach { errors.add(it.message) }

    // Do NOT abort cloud Gradle builds on heuristic line-level Java/Kotlin checks;
    // real javac/kotlinc/aapt2 on GitHub Actions performs authoritative compilation & line reporting.
    return errors
  }

  fun analyzeFile(file: ProjectFile): List<CodeDiagnostic> {
    if (file.isBinary) return emptyList()
    // Guard extremely huge text files (>400KB) from heavy full-DOM parsers on keystrokes
    if (file.content.length > 400_000) return emptyList()
    return when (file.language) {
      FileLanguage.JAVA -> analyzeJava(file.content)
      FileLanguage.KOTLIN -> analyzeKotlin(file.content)
      FileLanguage.XML -> analyzeXml(file.content)
      FileLanguage.GRADLE -> analyzeBraces(file.content)
      FileLanguage.JSON -> analyzeJson(file.content)
      else -> emptyList()
    }
  }

  private fun analyzeJava(source: String): List<CodeDiagnostic> {
    val diagnostics = mutableListOf<CodeDiagnostic>()
    if (source.isNotBlank() && !PACKAGE_JAVA_REGEX.containsMatchIn(source)) {
      diagnostics.add(CodeDiagnostic(1, "Missing package declaration", DiagnosticSeverity.WARNING))
    }
    diagnostics.addAll(analyzeBraces(source))

    // Lightweight check ONLY for obviously broken package/import lines (never multi-line return/throw expressions)
    var lineNo = 0
    var inBlockComment = false
    for (rawLine in source.lineSequence()) {
      lineNo++
      if (diagnostics.size >= 30) break
      val line = rawLine.trim()
      if (line.startsWith("/*")) inBlockComment = true
      if (inBlockComment) {
        if (line.contains("*/")) inBlockComment = false
        continue
      }
      if (line.isEmpty() || line.startsWith("//") || line.startsWith("@") || line.startsWith("*")) {
        continue
      }
      val stripped = line.substringBefore("//").trim()
      if ((stripped.startsWith("import ") || stripped.startsWith("package ")) &&
        !stripped.endsWith(";") &&
        !stripped.endsWith(".")
      ) {
        diagnostics.add(
          CodeDiagnostic(lineNo, "Check statement terminator ';'", DiagnosticSeverity.WARNING),
        )
      }
    }
    return diagnostics
  }

  private fun analyzeKotlin(source: String): List<CodeDiagnostic> {
    val diagnostics = mutableListOf<CodeDiagnostic>()
    if (source.isNotBlank() && !PACKAGE_KT_REGEX.containsMatchIn(source)) {
      diagnostics.add(CodeDiagnostic(1, "Missing Kotlin package header", DiagnosticSeverity.WARNING))
    }
    diagnostics.addAll(analyzeBraces(source))
    return diagnostics
  }

  private fun analyzeJson(source: String): List<CodeDiagnostic> {
    if (source.isBlank()) return emptyList()
    return try {
      val trimmed = source.trim()
      if (trimmed.startsWith("[")) JSONArray(trimmed) else JSONObject(trimmed)
      emptyList()
    } catch (e: Exception) {
      listOf(CodeDiagnostic(1, e.message ?: "Invalid JSON", DiagnosticSeverity.ERROR))
    }
  }

  private fun analyzeXml(source: String): List<CodeDiagnostic> {
    if (source.isBlank()) return listOf(CodeDiagnostic(1, "XML file is empty", DiagnosticSeverity.ERROR))
    return try {
      val factory = XmlPullParserFactory.newInstance()
      factory.isNamespaceAware = true
      val parser = factory.newPullParser()
      parser.setInput(StringReader(source))
      var event = parser.eventType
      while (event != XmlPullParser.END_DOCUMENT) {
        event = parser.next()
      }
      emptyList()
    } catch (e: Exception) {
      val lineMatch = XML_LINE_REGEX.find(e.message.orEmpty())
      val line = lineMatch?.groupValues?.get(1)?.toIntOrNull() ?: 1
      listOf(CodeDiagnostic(line, e.message?.substringBefore("\n") ?: "Malformed XML", DiagnosticSeverity.ERROR))
    }
  }

  private fun analyzeBraces(source: String): List<CodeDiagnostic> {
    val diagnostics = mutableListOf<CodeDiagnostic>()
    val stack = ArrayDeque<Pair<Char, Int>>()
    var line = 1
    var inString = false
    var inTextBlock = false
    var inChar = false
    var inLineComment = false
    var inBlockComment = false
    var i = 0
    val len = source.length
    while (i < len) {
      val c = source[i]
      val next = if (i + 1 < len) source[i + 1] else '\u0000'
      if (c == '\n') {
        line++
        inLineComment = false
        // Single-line string literals don't span newlines unless text block
        if (inString && !inTextBlock) {
          inString = false
        }
        if (inChar) {
          inChar = false
        }
        i++
        continue
      }
      if (inLineComment) {
        i++
        continue
      }
      if (inBlockComment) {
        if (c == '*' && next == '/') {
          inBlockComment = false
          i += 2
        } else {
          i++
        }
        continue
      }
      if (!inString && !inTextBlock && !inChar) {
        if (c == '/' && next == '/') {
          inLineComment = true
          i += 2
          continue
        }
        if (c == '/' && next == '*') {
          inBlockComment = true
          i += 2
          continue
        }
        if (c == '"' && next == '"' && i + 2 < len && source[i + 2] == '"') {
          inTextBlock = true
          i += 3
          continue
        }
      } else if (inTextBlock) {
        if (c == '"' && next == '"' && i + 2 < len && source[i + 2] == '"' &&
          (i == 0 || source[i - 1] != '\\')
        ) {
          inTextBlock = false
          i += 3
          continue
        }
        i++
        continue
      }

      val isEscaped = isCharEscaped(source, i)
      if (c == '"' && !inChar && !isEscaped) {
        inString = !inString
      } else if (c == '\'' && !inString && !isEscaped) {
        inChar = !inChar
      } else if (!inString && !inChar) {
        when (c) {
          '{', '(', '[' -> stack.addLast(c to line)
          '}', ')', ']' -> {
            val expected =
              when (c) {
                '}' -> '{'
                ')' -> '('
                else -> '['
              }
            if (stack.isEmpty() || stack.last().first != expected) {
              if (diagnostics.size < 25) {
                diagnostics.add(CodeDiagnostic(line, "Unmatched '$c'", DiagnosticSeverity.WARNING))
              }
            } else {
              stack.removeLast()
            }
          }
        }
      }
      i++
    }
    for ((ch, openLine) in stack) {
      if (diagnostics.size >= 25) break
      diagnostics.add(CodeDiagnostic(openLine, "Unclosed '$ch'", DiagnosticSeverity.WARNING))
    }
    return diagnostics
  }

  private fun isCharEscaped(source: String, index: Int): Boolean {
    var backslashes = 0
    var p = index - 1
    while (p >= 0 && source[p] == '\\') {
      backslashes++
      p--
    }
    return backslashes % 2 == 1
  }

  private val PACKAGE_JAVA_REGEX = Regex("""^\s*package\s+[a-zA-Z_][a-zA-Z0-9_.]*\s*;""", RegexOption.MULTILINE)
  private val PACKAGE_KT_REGEX = Regex("""^\s*package\s+[a-zA-Z_][a-zA-Z0-9_.]*""", RegexOption.MULTILINE)
  private val XML_LINE_REGEX = Regex("""line[:\s#]+(\d+)""", RegexOption.IGNORE_CASE)

  fun formatCode(content: String, language: FileLanguage, tabSize: Int = 4): String {
    val indentUnit = " ".repeat(tabSize)
    return when (language) {
      FileLanguage.JAVA, FileLanguage.KOTLIN, FileLanguage.GRADLE -> {
        var level = 0
        val out = mutableListOf<String>()
        for (raw in content.lines()) {
          val trimmed = raw.trim()
          if (trimmed.isEmpty()) {
            out.add("")
            continue
          }
          if (trimmed.startsWith("}")) {
            level = (level - 1).coerceAtLeast(0)
          }
          out.add(indentUnit.repeat(level) + trimmed)
          val opens = trimmed.count { it == '{' }
          val closes = trimmed.count { it == '}' }
          val net = opens - closes
          if (trimmed.startsWith("}")) {
            level = (level + (opens - (closes - 1))).coerceAtLeast(0)
          } else {
            level = (level + net).coerceAtLeast(0)
          }
        }
        out.joinToString("\n")
      }
      FileLanguage.XML -> {
        var level = 0
        val out = mutableListOf<String>()
        for (raw in content.lines()) {
          val trimmed = raw.trim()
          if (trimmed.isEmpty()) {
            out.add("")
            continue
          }
          if (trimmed.startsWith("</")) {
            level = (level - 1).coerceAtLeast(0)
          }
          out.add(indentUnit.repeat(level) + trimmed)
          val isSelfClosing = trimmed.endsWith("/>") || trimmed.startsWith("<?") || trimmed.startsWith("<!--")
          val isOpenAndCloseSameLine = trimmed.startsWith("<") && trimmed.contains("</")
          if (trimmed.startsWith("<") && !trimmed.startsWith("</") && !isSelfClosing && !isOpenAndCloseSameLine && !trimmed.endsWith("-->")) {
            level++
          }
        }
        out.joinToString("\n")
      }
      FileLanguage.JSON -> {
        try {
          val t = content.trim()
          if (t.startsWith("[")) JSONArray(t).toString(tabSize) else JSONObject(t).toString(tabSize)
        } catch (_: Exception) {
          content
        }
      }
      else -> content
    }
  }

  /**
   * Generates the GitHub Actions cloud build workflow YAML supporting:
   * - Arbitrary Compile SDK auto-installation if missing on runner (API 21..latest)
   * - Debug or Release APK assembly (`build_type` workflow_dispatch input)
   * - Optional release signing using repository Actions secrets when configured
   */
  fun generateGitHubActionsWorkflowYaml(
    defaultCompileSdk: Int = 36,
    defaultGradleVersion: String = "8.11.1",
  ): String =
    """
    name: Nebula Cloud Android APK Build

    on:
      workflow_dispatch:
        inputs:
          project_name:
            description: 'Project Name'
            required: false
            default: 'NebulaApp'
          project_path:
            description: 'Project root subdirectory inside repository'
            required: false
            default: '.'
          compile_sdk:
            description: 'Target/Compile Android SDK API Level'
            required: false
            default: '$defaultCompileSdk'
          build_type:
            description: 'Build Variant (debug or release)'
            required: false
            default: 'debug'

    jobs:
      build-apk:
        runs-on: ubuntu-latest
        permissions:
          contents: write
        steps:
          - name: Checkout repository
            uses: actions/checkout@v4

          - name: Set up JDK 21
            uses: actions/setup-java@v4
            with:
              java-version: '21'
              distribution: 'temurin'

          - name: Install Required Android SDK & Licenses
            working-directory: ${'$'}{{ inputs.project_path || '.' }}
            run: |
              set -o pipefail
              {
                SDK_ROOT="${'$'}{ANDROID_HOME:-${'$'}{ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}}"
                SDK_API="${'$'}{{ inputs.compile_sdk || '$defaultCompileSdk' }}"
                mkdir -p "${'$'}SDK_ROOT/licenses"
                grep -q "24333f8a63b6825ea9c5514f83c2829b004d1fee" "${'$'}SDK_ROOT/licenses/android-sdk-license" 2>/dev/null || \
                  printf "\n24333f8a63b6825ea9c5514f83c2829b004d1fee\n8933bad161af4178b1185d1a37fbf41ea5269c55\nd56f5187479451eabf01fb78af6dfcb131a6481e\n" >> "${'$'}SDK_ROOT/licenses/android-sdk-license"
                SDKMANAGER="${'$'}(command -v sdkmanager || find "${'$'}SDK_ROOT/cmdline-tools" -maxdepth 3 -name sdkmanager -type f 2>/dev/null | head -n 1 || true)"
                if [ -n "${'$'}SDKMANAGER" ]; then
                  yes | "${'$'}SDKMANAGER" --sdk_root="${'$'}SDK_ROOT" --licenses >/dev/null 2>&1 || true
                  if [ ! -d "${'$'}SDK_ROOT/platforms/android-${'$'}SDK_API" ]; then
                    echo "Installing missing Android SDK platform android-${'$'}SDK_API..."
                    "${'$'}SDKMANAGER" --sdk_root="${'$'}SDK_ROOT" "platforms;android-${'$'}SDK_API" "build-tools;35.0.0"
                  fi
                fi
                if [ ! -f debug.keystore ]; then
                  if [ -f debug.keystore.base64 ]; then
                    base64 -d debug.keystore.base64 > debug.keystore
                  else
                    keytool -genkeypair -v -keystore debug.keystore -storepass android -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
                  fi
                fi
              } 2>&1 | tee -a step_prepare.log

          - name: Setup Gradle
            uses: gradle/actions/setup-gradle@v4
            with:
              gradle-version: '$defaultGradleVersion'

          - name: Build APK
            working-directory: ${'$'}{{ inputs.project_path || '.' }}
            run: |
              set +e
              if [ -f "./gradlew" ] && [ -f "gradle/wrapper/gradle-wrapper.jar" ]; then
                chmod +x ./gradlew
                GRADLE_CMD="./gradlew"
              else
                GRADLE_CMD="gradle"
              fi
              VARIANT="${'$'}{{ inputs.build_type || 'debug' }}"
              if [ "${'$'}VARIANT" = "release" ]; then
                "${'$'}GRADLE_CMD" assembleRelease --no-daemon --console=plain > build.log 2>&1
              else
                "${'$'}GRADLE_CMD" assembleDebug --no-daemon --console=plain > build.log 2>&1
              fi
              STATUS=${'$'}?
              tail -n 120 build.log
              if [ ${'$'}STATUS -ne 0 ]; then
                echo "=== FAILURE SUMMARY ==="
                grep -A 15 -E "FAILURE:|What went wrong:|Execution failed|Could not resolve|Could not find|Could not download|^e: |error:" build.log | head -n 80 || true
              fi
              exit ${'$'}STATUS

          - name: Upload APK Artifact
            uses: actions/upload-artifact@v4
            with:
              name: nebula-${'$'}{{ inputs.build_type || 'debug' }}-apk
              path: ${'$'}{{ inputs.project_path || '.' }}/app/build/outputs/apk/**/*.apk
              if-no-files-found: error

          - name: Publish APK to GitHub Release
            working-directory: ${'$'}{{ inputs.project_path || '.' }}
            env:
              GH_TOKEN: ${'$'}{{ github.token }}
            run: |
              set -o pipefail
              {
                shopt -s nullglob
                VARIANT="${'$'}{{ inputs.build_type || 'debug' }}"
                APK_FILES=(app/build/outputs/apk/${'$'}VARIANT/*.apk)
                if [ ${'$'}{#APK_FILES[@]} -eq 0 ]; then
                  APK_FILES=(app/build/outputs/apk/**/*.apk)
                fi
                if [ ${'$'}{#APK_FILES[@]} -gt 0 ]; then
                  TAG="build-${'$'}{{ github.run_number }}-${'$'}{{ github.run_attempt }}"
                  if gh release view "${'$'}TAG" >/dev/null 2>&1; then
                    gh release upload "${'$'}TAG" "${'$'}{APK_FILES[@]}" --clobber
                  else
                    gh release create "${'$'}TAG" "${'$'}{APK_FILES[@]}" \
                      --title "${'$'}{{ inputs.project_name || 'NebulaApp' }} Build #${'$'}{{ github.run_number }}" \
                      --notes "Automated Android APK build via Nebula Cloud Build." \
                      --latest
                  fi
                fi
              } 2>&1 | tee -a step_release.log

          - name: Annotate Failure Locations
            if: failure()
            working-directory: ${'$'}{{ inputs.project_path || '.' }}
            shell: bash
            run: |
              set +e
              python3 - <<'PY'
              import os, re

              cwd = os.getcwd().replace("\\", "/")
              workspace = os.environ.get("GITHUB_WORKSPACE", "").replace("\\", "/").rstrip("/")
              log_files = [p for p in ("build.log", "step_prepare.log", "step_release.log") if os.path.isfile(p)]

              def norm_path(p):
                  p = p.replace("\\", "/").strip()
                  if p.startswith("file://"):
                      p = p[7:]
                  if workspace and p.startswith(workspace + "/"):
                      p = p[len(workspace) + 1:]
                  if p.startswith(cwd + "/"):
                      p = p[len(cwd) + 1:]
                  for marker in ("app/src/", "src/main/", "app/build.gradle", "build.gradle", "settings.gradle"):
                      idx = p.find(marker)
                      if idx >= 0:
                          return p[idx:]
                  return p.lstrip("/")

              def escape_msg(m):
                  return m.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")

              emitted = set()
              lines = []
              for lf in log_files:
                  try:
                      with open(lf, "r", encoding="utf-8", errors="replace") as fh:
                          lines.extend(fh.read().splitlines())
                  except Exception:
                      pass

              kotlin_re = re.compile(r"^e:\s*(?:file://)?(.+?\.kts?):(\d+)(?::(\d+))?:?\s*(.+)$")
              kotlin_paren_re = re.compile(r"^e:\s*(?:file://)?(.+?\.kts?):\s*\((\d+),\s*(\d+)\):?\s*(.+)$")
              java_re = re.compile(r"^(.+?\.java):(\d+)(?::(\d+))?:\s*(?:error|fatal error):\s*(.+)$", re.IGNORECASE)
              aapt1_re = re.compile(r"^(?:ERROR:\s*)?(.+?\.xml):(\d+)(?::(\d+))?(?:-\d+(?::\d+)?)?:\s*(?:error|AAPT\d?(?:\s+error)?|fatal error):\s*(.+)$", re.IGNORECASE)
              aapt2_re = re.compile(r"^(?:AAPT\d?(?:\s+error)?|ERROR|\[Fatal Error\]):\s*(?:error:\s*)?(.+?\.xml):(\d+)(?::(\d+))?(?:-\d+(?::\d+)?)?:?\s*(.+)$", re.IGNORECASE)
              gradle_file_re = re.compile(r"(?:Build file|Script|file)\s+['\"]([^'\"]+)['\"]\s+line:\s*(\d+)", re.IGNORECASE)

              for i, raw in enumerate(lines):
                  s = raw.strip()
                  if not s:
                      continue
                  matched = None
                  m = kotlin_re.match(s) or kotlin_paren_re.match(s)
                  if m:
                      matched = (norm_path(m.group(1)), m.group(2), m.group(3) or "1", m.group(4).strip())
                  if not matched:
                      m = java_re.match(s)
                      if m:
                          matched = (norm_path(m.group(1)), m.group(2), m.group(3) or "1", m.group(4).strip())
                  if not matched:
                      m = aapt1_re.match(s) or aapt2_re.match(s)
                      if m:
                          matched = (norm_path(m.group(1)), m.group(2), m.group(3) or "1", m.group(4).strip())
                  if not matched:
                      m = gradle_file_re.search(s)
                      if m:
                          msg = s
                          for k in range(i + 1, min(len(lines), i + 10)):
                              nxt = lines[k].strip()
                              if nxt.startswith("> "):
                                  msg = nxt[2:].strip()
                                  break
                          matched = (norm_path(m.group(1)), m.group(2), "1", msg)
                  if matched:
                      f, ln, col, msg = matched
                      key = (f, ln, col, msg[:120])
                      if key not in emitted:
                          emitted.add(key)
                          print(f"::error file={f},line={ln},col={col}::{escape_msg(msg)}")

              if not emitted:
                  fallback = [
                      ln.strip() for ln in lines
                      if any(tok in ln for tok in ("FAILURE:", "What went wrong:", "Execution failed for task", "Caused by:", "error:", "Exception", "Could not ", "Duplicate class", "Manifest merger failed", "generativelanguage.googleapis.com", "no longer available", "HTTP "))
                  ]
                  summary = " | ".join(fallback[-6:]) if fallback else "Build or workflow step failed. Check complete job logs."
                  print(f"::error::{escape_msg(summary)}")
              PY
    """.trimIndent()

  private fun generateMainActivityKotlin(config: ProjectCreationConfig): String {
    val body =
      when (config.template) {
        ProjectTemplate.WEBVIEW_APP ->
          """
          val webView = WebView(this)
          webView.settings.javaScriptEnabled = true
          webView.settings.domStorageEnabled = true
          webView.settings.loadsImagesAutomatically = true
          webView.webViewClient = WebViewClient()
          webView.loadUrl("https://developer.android.com")
          setContentView(webView)
          """.trimIndent()
        ProjectTemplate.UTILITY_APP ->
          """
          setContentView(R.layout.activity_main)
          val title = findViewById<TextView>(R.id.tvTitle)
          val status = findViewById<TextView>(R.id.tvStatus)
          val btn = findViewById<Button>(R.id.btnAction)
          title?.text = "${config.name}"
          btn?.text = "Convert Value"
          var count = 0
          btn?.setOnClickListener {
              count++
              status?.text = AppUtils.formatLaunchStatus(count)
          }
          """.trimIndent()
        ProjectTemplate.EMPTY ->
          """
          setContentView(R.layout.activity_main)
          """.trimIndent()
        else ->
          """
          setContentView(R.layout.activity_main)
          val title = findViewById<TextView>(R.id.tvTitle)
          val status = findViewById<TextView>(R.id.tvStatus)
          val btn = findViewById<Button>(R.id.btnAction)
          title?.text = "${config.name}"
          var taps = 0
          btn?.setOnClickListener {
              taps++
              status?.text = AppUtils.formatLaunchStatus(taps)
          }
          """.trimIndent()
      }

    val extraImports =
      if (config.template == ProjectTemplate.WEBVIEW_APP) {
        "import android.webkit.WebView\nimport android.webkit.WebViewClient\n"
      } else {
        "import android.widget.Button\nimport android.widget.TextView\n"
      }

    return """
    package ${config.packageName}

    import android.app.Activity
    import android.os.Bundle
    $extraImports
    class MainActivity : Activity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
    ${body.prependIndent("        ")}
        }
    }
    """.trimIndent()
  }

  private fun generateMainActivityJava(config: ProjectCreationConfig): String {
    val isSingle = config.mode == ProjectMode.SINGLE_JAVA
    val appName = config.name
    return """
    package ${config.packageName};

    import android.app.Activity;
    import android.graphics.Color;
    import android.os.Bundle;
    import android.view.Gravity;
    import android.widget.Button;
    import android.widget.LinearLayout;
    import android.widget.TextView;

    public class MainActivity extends Activity {

        private int tapCount = 0;

        @Override
        protected void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            ${if (!isSingle) "setContentView(R.layout.activity_main);" else "buildDynamicUi();"}
        }

        ${if (!isSingle) {
      """
        @Override
        protected void onStart() {
            super.onStart();
            TextView title = findViewById(R.id.tvTitle);
            TextView status = findViewById(R.id.tvStatus);
            Button actionBtn = findViewById(R.id.btnAction);
            if (title != null) {
                title.setText("$appName");
            }
            if (actionBtn != null && status != null) {
                actionBtn.setOnClickListener(v -> {
                    tapCount++;
                    status.setText(AppUtils.formatLaunchStatus(tapCount));
                });
            }
        }
      """.trimIndent()
    } else {
      """
        private void buildDynamicUi() {
            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setGravity(Gravity.CENTER);
            root.setPadding(48, 48, 48, 48);
            root.setBackgroundColor(Color.parseColor("#0A0F1D"));

            TextView title = new TextView(this);
            title.setText("$appName");
            title.setTextSize(26f);
            title.setTextColor(Color.parseColor("#00FF9D"));
            title.setGravity(Gravity.CENTER);

            TextView subtitle = new TextView(this);
            subtitle.setText("Built with Nebula IDE");
            subtitle.setTextSize(14f);
            subtitle.setTextColor(Color.parseColor("#B0C4DE"));
            subtitle.setPadding(0, 16, 0, 32);

            Button button = new Button(this);
            button.setText("Tap Counter: 0");
            button.setOnClickListener(v -> {
                tapCount++;
                button.setText("Tap Counter: " + tapCount);
            });

            root.addView(title);
            root.addView(subtitle);
            root.addView(button);
            setContentView(root);
        }
      """.trimIndent()
    }}
    }
    """.trimIndent()
  }

  private fun generateHelperJava(packageName: String): String =
    """
    package $packageName;

    public final class AppUtils {
        private AppUtils() {}

        public static String formatLaunchStatus(int taps) {
            return "Interactive actions triggered: " + taps;
        }
    }
    """.trimIndent()

  private fun generateHelperKotlin(packageName: String): String =
    """
    package $packageName

    object AppUtils {
        fun formatLaunchStatus(taps: Int): String =
            "Interactive actions triggered: ${'$'}taps"
    }
    """.trimIndent()

  private fun generateManifestXml(config: ProjectCreationConfig): String {
    val needsInternet =
      config.includeInternetPermission ||
        config.template == ProjectTemplate.WEBVIEW_APP ||
        config.template == ProjectTemplate.API_CLIENT
    val internetPerm =
      if (needsInternet) {
        "\n    <uses-permission android:name=\"android.permission.INTERNET\" />\n    <uses-permission android:name=\"android.permission.ACCESS_NETWORK_STATE\" />\n"
      } else {
        ""
      }
    val cleartextAttr =
      if (config.allowCleartextTraffic) {
        "\n        android:usesCleartextTraffic=\"true\""
      } else {
        ""
      }
    return """
    <?xml version="1.0" encoding="utf-8"?>
    <manifest xmlns:android="http://schemas.android.com/apk/res/android">
    $internetPerm
        <application$cleartextAttr
            android:allowBackup="true"
            android:icon="@mipmap/ic_launcher"
            android:label="@string/app_name"
            android:roundIcon="@mipmap/ic_launcher_round"
            android:supportsRtl="true"
            android:theme="@style/Theme.NebulaApp">

            <activity
                android:name="${config.packageName}.MainActivity"
                android:exported="true">
                <intent-filter>
                    <action android:name="android.intent.action.MAIN" />
                    <category android:name="android.intent.category.LAUNCHER" />
                </intent-filter>
            </activity>
        </application>

    </manifest>
    """.trimIndent()
  }

  private fun generateActivityMainXml(config: ProjectCreationConfig): String {
    val statusText =
      when (config.template) {
        ProjectTemplate.MEDIA_APP -> "Media playback studio ready"
        ProjectTemplate.API_CLIENT -> "REST client initialized"
        ProjectTemplate.MATERIAL_DESIGN -> "Material Design 3 workspace ready"
        else -> "Ready for Android execution"
      }
    return """
    <?xml version="1.0" encoding="utf-8"?>
    <LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
        android:layout_width="match_parent"
        android:layout_height="match_parent"
        android:background="#0A0F1D"
        android:gravity="center"
        android:orientation="vertical"
        android:padding="24dp">

        <TextView
            android:id="@+id/tvTitle"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:text="${config.name}"
            android:textColor="#00FF9D"
            android:textSize="26sp"
            android:textStyle="bold" />

        <TextView
            android:id="@+id/tvStatus"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:layout_marginTop="12dp"
            android:text="$statusText"
            android:textColor="#9BB2D1"
            android:textSize="14sp" />

        <Button
            android:id="@+id/btnAction"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:layout_marginTop="24dp"
            android:text="Run Action" />

    </LinearLayout>
    """.trimIndent()
  }

  private fun generateStringsXml(appName: String): String =
    """
    <resources>
        <string name="app_name">$appName</string>
    </resources>
    """.trimIndent()

  private fun generateColorsXml(): String =
    """
    <?xml version="1.0" encoding="utf-8"?>
    <resources>
        <color name="primary">#00FF9D</color>
        <color name="secondary">#00E5FF</color>
        <color name="surface_dark">#0A0F1D</color>
    </resources>
    """.trimIndent()

  private fun generateThemesXml(): String =
    """
    <?xml version="1.0" encoding="utf-8"?>
    <resources>
        <style name="Theme.NebulaApp" parent="android:Theme.Material.NoActionBar">
            <item name="android:statusBarColor">#0A0F1D</item>
            <item name="android:navigationBarColor">#0A0F1D</item>
        </style>
    </resources>
    """.trimIndent()

  private fun generateLauncherBgXml(): String =
    """
    <?xml version="1.0" encoding="utf-8"?>
    <shape xmlns:android="http://schemas.android.com/apk/res/android"
        android:shape="rectangle">
        <solid android:color="#0A0F1D" />
    </shape>
    """.trimIndent()

  private fun generateLauncherFgXml(): String =
    """
    <?xml version="1.0" encoding="utf-8"?>
    <vector xmlns:android="http://schemas.android.com/apk/res/android"
        android:width="108dp"
        android:height="108dp"
        android:viewportWidth="108"
        android:viewportHeight="108">
        <path
            android:fillColor="#00FF9D"
            android:pathData="M42,32L24,54L42,76L48,70L34,54L48,38Z" />
        <path
            android:fillColor="#00E5FF"
            android:pathData="M66,32L84,54L66,76L60,70L74,54L60,38Z" />
    </vector>
    """.trimIndent()

  private fun generateAdaptiveIconXml(): String =
    """
    <?xml version="1.0" encoding="utf-8"?>
    <adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
        <background android:drawable="@drawable/ic_launcher_background" />
        <foreground android:drawable="@drawable/ic_launcher_foreground" />
    </adaptive-icon>
    """.trimIndent()

  private fun generateAppBuildGradle(
    config: ProjectCreationConfig,
    useKotlin: Boolean,
  ): String {
    val kotlinPluginLine = if (useKotlin) "\n        id 'org.jetbrains.kotlin.android'" else ""
    val kotlinOptionsBlock =
      if (useKotlin) {
        """
        kotlinOptions {
            jvmTarget = '${config.javaVersion}'
        }
        """.trimIndent()
      } else {
        ""
      }
    val javaEnum =
      when (config.javaVersion) {
        "21" -> "JavaVersion.VERSION_21"
        "11" -> "JavaVersion.VERSION_11"
        else -> "JavaVersion.VERSION_17"
      }

    val dependenciesList = buildList {
      if (useKotlin) {
        if (config.compileSdk >= 34) {
          add("implementation 'androidx.core:core-ktx:1.13.1'")
        } else {
          add("implementation 'org.jetbrains.kotlin:kotlin-stdlib:${config.kotlinVersion}'")
        }
      } else {
        add("implementation 'androidx.annotation:annotation:1.8.2'")
      }
      if (config.template == ProjectTemplate.MATERIAL_DESIGN) {
        add("implementation 'androidx.appcompat:appcompat:1.7.0'")
        add("implementation 'com.google.android.material:material:1.12.0'")
      }
      if (config.template == ProjectTemplate.API_CLIENT) {
        add("implementation 'com.squareup.okhttp3:okhttp:4.12.0'")
      }
    }
    val dependenciesBlock = dependenciesList.joinToString("\n") { "        $it" }

    return """
    plugins {
        id 'com.android.application'$kotlinPluginLine
    }

    android {
        namespace '${config.packageName}'
        compileSdk ${config.compileSdk}

        defaultConfig {
            applicationId "${config.applicationId.ifBlank { config.packageName }}"
            minSdk ${config.minSdk}
            targetSdk ${config.targetSdk}
            versionCode ${config.versionCode}
            versionName "${config.versionName}"
        }

        buildTypes {
            release {
                minifyEnabled false
                proguardFiles getDefaultProguardFile('proguard-android-optimize.txt'), 'proguard-rules.pro'
            }
        }

        compileOptions {
            sourceCompatibility $javaEnum
            targetCompatibility $javaEnum
        }
    ${if (kotlinOptionsBlock.isNotBlank()) kotlinOptionsBlock.prependIndent("    ") else ""}
    }

    dependencies {
    $dependenciesBlock
    }
    """.trimIndent()
  }

  private fun generateRootBuildGradle(
    config: ProjectCreationConfig,
    useKotlin: Boolean,
  ): String {
    val kotlinPlugin =
      if (useKotlin) {
        "\n        id 'org.jetbrains.kotlin.android' version '${config.kotlinVersion}' apply false"
      } else {
        ""
      }
    return """
    plugins {
        id 'com.android.application' version '${config.agpVersion}' apply false$kotlinPlugin
    }
    """.trimIndent()
  }

  private fun generateSettingsGradle(appName: String): String =
    """
    pluginManagement {
        repositories {
            google()
            mavenCentral()
            gradlePluginPortal()
        }
    }
    dependencyResolutionManagement {
        repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
        repositories {
            google()
            mavenCentral()
        }
    }
    rootProject.name = "${appName.replace("\"", "")}"
    include ':app'
    """.trimIndent()

  private fun generateGradleProperties(): String =
    """
    org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8
    android.useAndroidX=true
    android.nonTransitiveRClass=true
    """.trimIndent()

  private fun generateGradleWrapperProperties(gradleVersion: String): String =
    """
    distributionBase=GRADLE_USER_HOME
    distributionPath=wrapper/dists
    distributionUrl=https\://services.gradle.org/distributions/gradle-$gradleVersion-bin.zip
    zipStoreBase=GRADLE_USER_HOME
    zipStorePath=wrapper/dists
    """.trimIndent()
}
