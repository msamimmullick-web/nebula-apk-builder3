package com.example.github

import com.example.project.ProjectFile
import org.json.JSONArray
import org.json.JSONObject

object BuildLogParser {

  private val timestampPrefixRegex =
    Regex("""^(\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?Z)\s+(.*)$""")

  // Kotlin:
  // 1) "e: path/File.kt:42:10 message" or "e: file:///path/File.kt:42:10 message"
  // 2) "e: /path/File.kt: (42, 10): message"
  private val kotlincErrorRegex =
    Regex("""^e:\s*(?:file://)?([^\s:][^:]*(?:/|\\)[^:\n]+\.kts?|[^:\s]+\.kts?):(\d+)(?::(\d+))?:?\s*(.+)$""")
  private val kotlincParenErrorRegex =
    Regex("""^e:\s*(?:file://)?(.+?\.kts?):\s*\((\d+),\s*(\d+)\):?\s*(.+)$""")

  // Java: "path/File.java:42: error: msg" or "path/File.java:42:10: error: msg"
  private val javacErrorRegex =
    Regex("""^(.+?\.java):(\d+)(?::(\d+))?:\s*(?:error|fatal error):\s*(.+)$""", RegexOption.IGNORE_CASE)

  // AAPT2 / XML (supports line:col and line:col-endLine:endCol ranges):
  private val aaptXmlLineFirstRegex =
    Regex("""^(?:ERROR:\s*)?(.+?\.xml):(\d+)(?::(\d+))?(?:-\d+(?::\d+)?)?:\s*(?:(?:AAPT\d?(?:\s+error)?:\s*)?(?:error|fatal error)|AAPT\d?(?:\s+error)?):\s*(.+)$""", RegexOption.IGNORE_CASE)
  private val aaptXmlPrefixedRegex =
    Regex("""^(?:AAPT\d?(?:\s+error)?|ERROR|\[Fatal Error\]):\s*(?:error:\s*)?(.+?\.xml):(\d+)(?::(\d+))?(?:-\d+(?::\d+)?)?:?\s*(.+)$""", RegexOption.IGNORE_CASE)

  // Gradle single-line / multi-line:
  // "FAILURE: ... file 'path' line: 42" or "Build file '/path/build.gradle.kts' line: 42" or "Script '/path/file.gradle' line: 42"
  private val gradleFileLineRegex =
    Regex("""(?:Build file|Script|file)\s+['"]([^'"]+)['"]\s+line:\s*(\d+)""", RegexOption.IGNORE_CASE)

  // GitHub Actions annotation line: "::error file=path,line=42,col=10::message"
  private val ghAnnotationRegex =
    Regex("""^::error\s+file=([^,]+),line=(\d+)(?:,col=(\d+))?(?:,[^:]*)?::(.+)$""")

  fun parseBuildLogs(
    rawLogs: String,
    fallbackErrorMessage: String? = null,
  ): List<ParsedBuildError> {
    if (rawLogs.isBlank()) {
      return if (!fallbackErrorMessage.isNullOrBlank()) {
        listOf(
          ParsedBuildError(
            id = "1",
            category = ErrorCategory.OTHER,
            title = "Build Failure",
            message = fallbackErrorMessage.trim(),
            stageName = "Build",
            fullDetail = fallbackErrorMessage.trim(),
          ),
        )
      } else {
        emptyList()
      }
    }

    val lines = rawLogs.replace("\uFEFF", "").lines()
    val results = mutableListOf<ParsedBuildError>()
    val genericStepErrors = mutableListOf<ParsedBuildError>()
    val seenKeys = mutableSetOf<String>()
    var currentStage = "Workflow"

    for (i in lines.indices) {
      val rawLine = lines[i].trimStart('\uFEFF')
      if (rawLine.startsWith("=== ") && rawLine.endsWith(" ===")) {
        currentStage =
          rawLine
            .removePrefix("=== ")
            .removeSuffix(" ===")
            .substringAfter('/')
            .substringBefore(".txt")
        continue
      }

      val tsMatch = timestampPrefixRegex.matchEntire(rawLine)
      val timestamp = tsMatch?.groupValues?.get(1).orEmpty()
      val line = (tsMatch?.groupValues?.get(2) ?: rawLine).trim()
      if (line.isEmpty()) continue

      val contextBlock =
        lines
          .subList(i, minOf(lines.size, i + 8))
          .joinToString("\n")

      ghAnnotationRegex.find(line)?.let { m ->
        val file = normalizePath(m.groupValues[1])
        val ln = m.groupValues[2].toIntOrNull()
        val col = m.groupValues[3].toIntOrNull()
        val msg = unescapeAnnotationMessage(m.groupValues[4])
        addUnique(
          results,
          seenKeys,
          ParsedBuildError(
            id = "${results.size + 1}",
            category = inferCategoryFromPath(file),
            title = "Annotated Build Error",
            message = msg,
            filePath = file,
            lineNumber = ln,
            columnNumber = col,
            stageName = currentStage,
            timestamp = timestamp,
            fullDetail = contextBlock,
          ),
        )
        continue
      }

      (kotlincErrorRegex.find(line) ?: kotlincParenErrorRegex.find(line))?.let { m ->
        val file = normalizePath(m.groupValues[1])
        val ln = m.groupValues[2].toIntOrNull()
        val col = m.groupValues[3].toIntOrNull()
        val msg = m.groupValues[4].trim()
        addUnique(
          results,
          seenKeys,
          ParsedBuildError(
            id = "${results.size + 1}",
            category = ErrorCategory.KOTLIN,
            title = "Kotlin Compilation Error",
            message = msg,
            filePath = file,
            lineNumber = ln,
            columnNumber = col,
            stageName = currentStage,
            timestamp = timestamp,
            fullDetail = contextBlock,
          ),
        )
        continue
      }

      javacErrorRegex.find(line)?.let { m ->
        val file = normalizePath(m.groupValues[1])
        val ln = m.groupValues[2].toIntOrNull()
        val col = m.groupValues[3].toIntOrNull()
        val msg = m.groupValues[4].trim()
        addUnique(
          results,
          seenKeys,
          ParsedBuildError(
            id = "${results.size + 1}",
            category = ErrorCategory.JAVA,
            title = "Java Compilation Error",
            message = msg,
            filePath = file,
            lineNumber = ln,
            columnNumber = col,
            stageName = currentStage,
            timestamp = timestamp,
            fullDetail = contextBlock,
          ),
        )
        continue
      }

      aaptXmlLineFirstRegex.find(line)?.let { m ->
        val file = normalizePath(m.groupValues[1])
        val ln = m.groupValues[2].toIntOrNull()
        val col = m.groupValues[3].toIntOrNull()
        val msg = m.groupValues[4].trim()
        addUnique(
          results,
          seenKeys,
          ParsedBuildError(
            id = "${results.size + 1}",
            category = ErrorCategory.XML,
            title = "Android Resource / XML Error",
            message = msg,
            filePath = file,
            lineNumber = ln,
            columnNumber = col,
            stageName = currentStage,
            timestamp = timestamp,
            fullDetail = contextBlock,
          ),
        )
        continue
      }

      aaptXmlPrefixedRegex.find(line)?.let { m ->
        val file = normalizePath(m.groupValues[1])
        val ln = m.groupValues[2].toIntOrNull()
        val col = m.groupValues[3].toIntOrNull()
        val msg = m.groupValues[4].trim()
        addUnique(
          results,
          seenKeys,
          ParsedBuildError(
            id = "${results.size + 1}",
            category = ErrorCategory.XML,
            title = "AAPT2 / XML Resource Error",
            message = msg,
            filePath = file,
            lineNumber = ln,
            columnNumber = col,
            stageName = currentStage,
            timestamp = timestamp,
            fullDetail = contextBlock,
          ),
        )
        continue
      }

      gradleFileLineRegex.find(line)?.let { m ->
        val file = normalizePath(m.groupValues[1])
        val ln = m.groupValues[2].toIntOrNull()
        val nearbyDetail = extractGradleFailureMessage(lines, i, line)
        addUnique(
          results,
          seenKeys,
          ParsedBuildError(
            id = "${results.size + 1}",
            category = ErrorCategory.GRADLE,
            title = "Gradle Script / Configuration Error",
            message = nearbyDetail,
            filePath = file,
            lineNumber = ln,
            stageName = currentStage,
            timestamp = timestamp,
            fullDetail = lines.subList(i, minOf(lines.size, i + 12)).joinToString("\n"),
          ),
        )
        continue
      }

      when {
        line.contains("Could not resolve", ignoreCase = true) ||
          line.contains("Could not find com.", ignoreCase = true) ||
          line.contains("Could not download", ignoreCase = true) ||
          line.contains("Could not GET", ignoreCase = true) -> {
          addUnique(
            results,
            seenKeys,
            ParsedBuildError(
              id = "${results.size + 1}",
              category = ErrorCategory.DEPENDENCY,
              title = "Dependency Resolution Failure",
              message = line,
              stageName = currentStage,
              timestamp = timestamp,
              fullDetail = contextBlock,
            ),
          )
        }
        line.contains("Failed to find target with hash string", ignoreCase = true) ||
          line.contains("Failed to install the following Android SDK packages", ignoreCase = true) ||
          line.contains("License for package", ignoreCase = true) -> {
          addUnique(
            results,
            seenKeys,
            ParsedBuildError(
              id = "${results.size + 1}",
              category = ErrorCategory.SDK,
              title = "Android SDK Platform / License Error",
              message = line,
              stageName = currentStage,
              timestamp = timestamp,
              fullDetail = contextBlock,
            ),
          )
        }
        line.contains("Keystore was tampered", ignoreCase = true) ||
          line.contains("Failed to read key", ignoreCase = true) ||
          (line.contains("signingConfig", ignoreCase = true) && line.contains("error", ignoreCase = true)) -> {
          addUnique(
            results,
            seenKeys,
            ParsedBuildError(
              id = "${results.size + 1}",
              category = ErrorCategory.SIGNING,
              title = "APK Signing Failure",
              message = line,
              stageName = currentStage,
              timestamp = timestamp,
              fullDetail = contextBlock,
            ),
          )
        }
        line.contains("AAPT", ignoreCase = true) && line.contains("error", ignoreCase = true) -> {
          addUnique(
            results,
            seenKeys,
            ParsedBuildError(
              id = "${results.size + 1}",
              category = ErrorCategory.APK_PACKAGING,
              title = "APK Packaging / AAPT2 Error",
              message = line,
              stageName = currentStage,
              timestamp = timestamp,
              fullDetail = contextBlock,
            ),
          )
        }
        line.contains("generativelanguage.googleapis.com", ignoreCase = true) ||
          line.contains("Gemini HTTP", ignoreCase = true) ||
          line.contains("no longer available", ignoreCase = true) -> {
          addUnique(
            results,
            seenKeys,
            ParsedBuildError(
              id = "${results.size + 1}",
              category = ErrorCategory.API,
              title = "AI / API Request Error",
              message = line,
              stageName = currentStage,
              timestamp = timestamp,
              fullDetail = contextBlock,
            ),
          )
        }
        line.startsWith("##[error]") || line.startsWith("::error::") -> {
          val clean =
            line.removePrefix("##[error]").removePrefix("::error::").trim()
          val isGenericExitCode =
            clean.startsWith("Process completed with exit code", ignoreCase = true) ||
              clean.equals("Build or workflow step failed. Check complete job logs.", ignoreCase = true)
          val item =
            ParsedBuildError(
              id = "${results.size + genericStepErrors.size + 1}",
              category = ErrorCategory.GITHUB_ACTIONS,
              title = "Workflow Step Failure",
              message = clean,
              stageName = currentStage,
              timestamp = timestamp,
              fullDetail = contextBlock,
            )
          if (isGenericExitCode) {
            genericStepErrors.add(item)
          } else {
            addUnique(results, seenKeys, item)
          }
        }
        line.equals("* What went wrong:", ignoreCase = true) -> {
          val blockLines = mutableListOf<String>()
          for (k in (i + 1) until minOf(lines.size, i + 12)) {
            val rawNxt = lines[k]
            val nxtTs = timestampPrefixRegex.matchEntire(rawNxt)
            val cleanNxt = (nxtTs?.groupValues?.get(2) ?: rawNxt).trim()
            if (cleanNxt.startsWith("* Try:") ||
              cleanNxt.startsWith("* Exception is:") ||
              cleanNxt.startsWith("=== ") ||
              cleanNxt.startsWith("##[error]") ||
              cleanNxt.startsWith("::error") ||
              cleanNxt.startsWith("BUILD FAILED", ignoreCase = true)
            ) {
              break
            }
            if (cleanNxt.isNotEmpty()) blockLines.add(cleanNxt)
          }
          if (blockLines.isNotEmpty()) {
            val combinedMsg = blockLines.take(4).joinToString("\n")
            addUnique(
              results,
              seenKeys,
              ParsedBuildError(
                id = "${results.size + 1}",
                category = ErrorCategory.GRADLE,
                title = "Gradle Build Failure",
                message = combinedMsg,
                stageName = currentStage,
                timestamp = timestamp,
                fullDetail = lines.subList(i, minOf(lines.size, i + 14)).joinToString("\n"),
              ),
            )
          }
        }
        line.startsWith("Execution failed for task", ignoreCase = true) ||
          line.startsWith("> Execution failed", ignoreCase = true) ||
          line.startsWith("> A problem occurred", ignoreCase = true) ||
          line.startsWith("A problem occurred", ignoreCase = true) -> {
          val clean = line.removePrefix("> ").trim()
          val detailLines = mutableListOf(clean)
          for (k in (i + 1) until minOf(lines.size, i + 6)) {
            val rawNxt = lines[k]
            val nxtTs = timestampPrefixRegex.matchEntire(rawNxt)
            val cleanNxt = (nxtTs?.groupValues?.get(2) ?: rawNxt).trim()
            if (cleanNxt.startsWith("> ")) detailLines.add(cleanNxt)
            else if (
              cleanNxt.startsWith("* ") ||
              cleanNxt.startsWith("##[error]") ||
              cleanNxt.startsWith("::error") ||
              cleanNxt.startsWith("BUILD FAILED", ignoreCase = true)
            ) break
          }
          addUnique(
            results,
            seenKeys,
            ParsedBuildError(
              id = "${results.size + 1}",
              category = ErrorCategory.GRADLE,
              title = "Gradle Task Failure",
              message = detailLines.joinToString("\n"),
              stageName = currentStage,
              timestamp = timestamp,
              fullDetail = lines.subList(i, minOf(lines.size, i + 12)).joinToString("\n"),
            ),
          )
        }
        line.startsWith("Caused by:", ignoreCase = true) -> {
          addUnique(
            results,
            seenKeys,
            ParsedBuildError(
              id = "${results.size + 1}",
              category = ErrorCategory.OTHER,
              title = "Root Cause Exception",
              message = line,
              stageName = currentStage,
              timestamp = timestamp,
              fullDetail = lines.subList(i, minOf(lines.size, i + 10)).joinToString("\n"),
            ),
          )
        }
        line.contains("Duplicate class ", ignoreCase = true) ||
          line.contains("Manifest merger failed", ignoreCase = true) -> {
          addUnique(
            results,
            seenKeys,
            ParsedBuildError(
              id = "${results.size + 1}",
              category = ErrorCategory.APK_PACKAGING,
              title = "Manifest / Class Merge Error",
              message = line.removePrefix("> ").trim(),
              stageName = currentStage,
              timestamp = timestamp,
              fullDetail = contextBlock,
            ),
          )
        }
      }
    }

    // Never leave a failed build without at least one visible raw error entry.
    if (results.isEmpty()) {
      if (genericStepErrors.isNotEmpty()) {
        results.addAll(genericStepErrors.take(3))
      } else {
        val fallbackText =
          fallbackErrorMessage?.takeIf { it.isNotBlank() }
            ?: extractRawFailureSummary(rawLogs)
        results.add(
          ParsedBuildError(
            id = "1",
            category = ErrorCategory.OTHER,
            title = "Build / Workflow Failure",
            message = fallbackText,
            stageName = currentStage,
            fullDetail = rawLogs.takeLast(6000),
          ),
        )
      }
    }

    return results
  }

  /**
   * Returns [contextLines] before and [contextLines] after [lineNumber] (1-indexed)
   * from the matching [ProjectFile], highlighting [lineNumber]. Never throws.
   */
  fun extractCodeSnippet(
    projectFiles: List<ProjectFile>,
    filePath: String?,
    lineNumber: Int?,
    contextLines: Int = 2,
  ): List<CodeSnippetLine> {
    if (filePath.isNullOrBlank() || lineNumber == null || lineNumber <= 0) return emptyList()
    val matchedFile = findMatchingProjectFile(projectFiles, filePath) ?: return emptyList()
    if (matchedFile.isBinary || matchedFile.content.isEmpty()) return emptyList()

    val lines = matchedFile.content.lines()
    if (lines.isEmpty()) return emptyList()

    val safeTarget = lineNumber.coerceIn(1, lines.size)
    val startLine = (safeTarget - contextLines).coerceAtLeast(1)
    val endLine = (safeTarget + contextLines).coerceAtMost(lines.size)
    val out = ArrayList<CodeSnippetLine>(endLine - startLine + 1)
    for (ln in startLine..endLine) {
      out.add(
        CodeSnippetLine(
          lineNumber = ln,
          content = lines[ln - 1],
          isErrorLine = ln == safeTarget,
        ),
      )
    }
    return out
  }

  private fun findMatchingProjectFile(
    projectFiles: List<ProjectFile>,
    errorFilePath: String,
  ): ProjectFile? {
    val normalizedErr = normalizePath(errorFilePath).trimStart('/')
    if (normalizedErr.isBlank()) return null

    // 1. Exact relative path match
    projectFiles.firstOrNull {
      it.relativePath.replace('\\', '/').equals(normalizedErr, ignoreCase = true)
    }?.let { return it }

    // 2. Suffix match (either side could carry extra workspace folder prefixes)
    projectFiles.firstOrNull { pf ->
      val rel = pf.relativePath.replace('\\', '/')
      rel.endsWith("/$normalizedErr", ignoreCase = true) ||
        normalizedErr.endsWith("/$rel", ignoreCase = true)
    }?.let { return it }

    // 3. Unique filename match fallback
    val errName = normalizedErr.substringAfterLast('/')
    val byName = projectFiles.filter { it.fileName.equals(errName, ignoreCase = true) }
    return byName.singleOrNull()
  }

  fun extractStackTraces(rawLogs: String): String {
    if (rawLogs.isBlank()) return ""
    val lines = rawLogs.lines()
    val traceLines =
      lines.filter { l ->
        val t = l.trim()
        t.contains("Exception") ||
          t.contains("Error:") ||
          t.startsWith("at ") ||
          t.startsWith("Caused by:") ||
          t.startsWith("* What went wrong:") ||
          t.startsWith("> ")
      }
    return traceLines.joinToString("\n").ifBlank { rawLogs.takeLast(6000) }
  }

  fun formatAllErrorsForCopy(errors: List<ParsedBuildError>): String =
    errors.joinToString("\n\n" + "=".repeat(40) + "\n\n") { err ->
      buildString {
        appendLine("[${err.category.label}] ${err.title}")
        if (!err.filePath.isNullOrBlank()) {
          val lineSuffix = err.lineNumber?.let { ln ->
            val colSuffix = err.columnNumber?.let { c -> ":$c" }.orEmpty()
            ":$ln$colSuffix"
          }.orEmpty()
          appendLine("File: ${err.filePath}$lineSuffix")
        }
        if (err.stageName.isNotBlank()) appendLine("Stage: ${err.stageName}")
        if (err.timestamp.isNotBlank()) appendLine("Time: ${err.timestamp}")
        appendLine("Message: ${err.message}")
        if (err.fullDetail.isNotBlank()) {
          appendLine("Details:\n${err.fullDetail}")
        }
      }.trimEnd()
    }

  fun toJson(errors: List<ParsedBuildError>): String {
    val arr = JSONArray()
    errors.forEach { e ->
      arr.put(
        JSONObject().apply {
          put("id", e.id)
          put("category", e.category.name)
          put("title", e.title)
          put("message", e.message)
          put("filePath", e.filePath ?: "")
          put("lineNumber", e.lineNumber ?: 0)
          put("columnNumber", e.columnNumber ?: 0)
          put("stageName", e.stageName)
          put("timestamp", e.timestamp)
          put("fullDetail", e.fullDetail)
        },
      )
    }
    return arr.toString()
  }

  fun fromJson(json: String): List<ParsedBuildError> {
    if (json.isBlank()) return emptyList()
    return try {
      val arr = JSONArray(json)
      buildList {
        for (i in 0 until arr.length()) {
          val obj = arr.optJSONObject(i) ?: continue
          val cat =
            runCatching { ErrorCategory.valueOf(obj.optString("category")) }
              .getOrDefault(ErrorCategory.OTHER)
          add(
            ParsedBuildError(
              id = obj.optString("id", "${i + 1}"),
              category = cat,
              title = obj.optString("title", "Build Error"),
              message = obj.optString("message", ""),
              filePath = obj.optString("filePath", "").ifBlank { null },
              lineNumber = obj.optInt("lineNumber", 0).takeIf { it > 0 },
              columnNumber = obj.optInt("columnNumber", 0).takeIf { it > 0 },
              stageName = obj.optString("stageName", ""),
              timestamp = obj.optString("timestamp", ""),
              fullDetail = obj.optString("fullDetail", ""),
            ),
          )
        }
      }
    } catch (_: Exception) {
      emptyList()
    }
  }

  private fun extractGradleFailureMessage(
    lines: List<String>,
    startIndex: Int,
    defaultLine: String,
  ): String {
    val window = lines.subList(startIndex, minOf(lines.size, startIndex + 10))
    val bullet =
      window
        .map { it.trim() }
        .firstOrNull { it.startsWith("> ") }
        ?.removePrefix("> ")
        ?.trim()
    val whatIdx = window.indexOfFirst { it.contains("* What went wrong:", ignoreCase = true) }
    val afterWhat =
      if (whatIdx >= 0 && whatIdx + 1 < window.size) {
        window[whatIdx + 1].trim().removePrefix("> ").trim()
      } else {
        null
      }
    return listOfNotNull(afterWhat, bullet).firstOrNull { it.isNotBlank() } ?: defaultLine
  }

  private fun extractRawFailureSummary(rawLogs: String): String {
    val tail = rawLogs.trim()
    val interesting =
      tail.lines().filter { l ->
        val t = l.trim()
        t.contains("FAILURE:", ignoreCase = true) ||
          t.contains("error:", ignoreCase = true) ||
          t.contains("Exception", ignoreCase = true) ||
          t.contains("What went wrong", ignoreCase = true) ||
          t.startsWith("##[error]") ||
          t.startsWith("e:")
      }
    return if (interesting.isNotEmpty()) {
      interesting.takeLast(8).joinToString("\n")
    } else {
      tail.lines().takeLast(12).joinToString("\n").ifBlank { "Build failed without diagnostic output." }
    }
  }

  private fun inferCategoryFromPath(filePath: String): ErrorCategory =
    when {
      filePath.endsWith(".kt", ignoreCase = true) || filePath.endsWith(".kts", ignoreCase = true) ->
        ErrorCategory.KOTLIN
      filePath.endsWith(".java", ignoreCase = true) -> ErrorCategory.JAVA
      filePath.endsWith(".xml", ignoreCase = true) -> ErrorCategory.XML
      filePath.endsWith(".gradle", ignoreCase = true) -> ErrorCategory.GRADLE
      else -> ErrorCategory.OTHER
    }

  private fun unescapeAnnotationMessage(msg: String): String =
    msg.replace("%25", "%").replace("%0A", "\n").replace("%0D", "\r")

  private fun addUnique(
    list: MutableList<ParsedBuildError>,
    seen: MutableSet<String>,
    item: ParsedBuildError,
  ) {
    val key = "${item.category}|${item.filePath}|${item.lineNumber}|${item.message.take(90)}"
    if (seen.add(key)) {
      list.add(item)
    }
  }

  fun normalizePath(rawPath: String): String {
    val clean = rawPath.replace('\\', '/').removePrefix("file://").trim()
    val markers = listOf("app/src/", "src/main/", "app/build.gradle", "build.gradle", "settings.gradle")
    for (marker in markers) {
      val idx = clean.indexOf(marker)
      if (idx >= 0) return clean.substring(idx)
    }
    if (clean.contains("/work/")) {
      // GitHub Actions checkout path: /home/runner/work/<repo>/<repo>/<path>
      val afterWork = clean.substringAfter("/work/")
      val parts = afterWork.split('/').filter { it.isNotEmpty() }
      if (parts.size > 2) return parts.drop(2).joinToString("/")
      if (parts.size > 1) return parts.drop(1).joinToString("/")
    }
    if (clean.startsWith("/")) {
      val trimmed = clean.substringAfterLast('/')
      return trimmed.ifBlank { clean }
    }
    return clean
  }
}
