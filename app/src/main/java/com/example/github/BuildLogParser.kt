package com.example.github

import org.json.JSONArray
import org.json.JSONObject

object BuildLogParser {

  private val timestampPrefixRegex =
    Regex("""^(\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?Z)\s+(.*)$""")
  private val kotlincErrorRegex =
    Regex("""^e:\s*(?:file://)?([^:\s]+\.kts?):(\d+)(?::\d+)?\s*(.+)$""")
  private val javacErrorRegex =
    Regex("""^([^:\s]+\.java):(\d+):\s*(?:error|fatal error):\s*(.+)$""")
  private val aaptXmlErrorRegex =
    Regex("""^([^:\s]+\.xml):(\d+)(?::\d+)?:\s*(?:error|AAPT):\s*(.+)$""", RegexOption.IGNORE_CASE)

  fun parseBuildLogs(rawLogs: String): List<ParsedBuildError> {
    if (rawLogs.isBlank()) return emptyList()
    val lines = rawLogs.lines()
    val results = mutableListOf<ParsedBuildError>()
    val seenKeys = mutableSetOf<String>()
    var currentStage = "Workflow"

    for (i in lines.indices) {
      val rawLine = lines[i]
      if (rawLine.startsWith("=== ") && rawLine.endsWith(" ===")) {
        currentStage = rawLine.removePrefix("=== ").removeSuffix(" ===").substringAfter('/').substringBefore(".txt")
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

      kotlincErrorRegex.find(line)?.let { m ->
        val file = normalizePath(m.groupValues[1])
        val ln = m.groupValues[2].toIntOrNull()
        val msg = m.groupValues[3]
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
        val msg = m.groupValues[3]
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
            stageName = currentStage,
            timestamp = timestamp,
            fullDetail = contextBlock,
          ),
        )
        continue
      }

      aaptXmlErrorRegex.find(line)?.let { m ->
        val file = normalizePath(m.groupValues[1])
        val ln = m.groupValues[2].toIntOrNull()
        val msg = m.groupValues[3]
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
            stageName = currentStage,
            timestamp = timestamp,
            fullDetail = contextBlock,
          ),
        )
        continue
      }

      when {
        line.contains("Could not resolve", ignoreCase = true) ||
          line.contains("Could not find com.", ignoreCase = true) ||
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
          line.contains("signingConfig", ignoreCase = true) && line.contains("error", ignoreCase = true) -> {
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
        line.startsWith("##[error]") -> {
          addUnique(
            results,
            seenKeys,
            ParsedBuildError(
              id = "${results.size + 1}",
              category = ErrorCategory.GITHUB_ACTIONS,
              title = "GitHub Actions Runner Error",
              message = line.removePrefix("##[error]").trim(),
              stageName = currentStage,
              timestamp = timestamp,
              fullDetail = contextBlock,
            ),
          )
        }
        line.startsWith("> ") && (line.contains("Execution failed", ignoreCase = true) || line.contains("A problem occurred", ignoreCase = true)) -> {
          addUnique(
            results,
            seenKeys,
            ParsedBuildError(
              id = "${results.size + 1}",
              category = ErrorCategory.GRADLE,
              title = "Gradle Build Task Failure",
              message = line.removePrefix("> ").trim(),
              stageName = currentStage,
              timestamp = timestamp,
              fullDetail = lines.subList(i, minOf(lines.size, i + 12)).joinToString("\n"),
            ),
          )
        }
      }
    }

    return results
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
          appendLine("File: ${err.filePath}${err.lineNumber?.let { ":$it" }.orEmpty()}")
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

  private fun normalizePath(rawPath: String): String {
    val clean = rawPath.replace('\\', '/')
    val appIdx = clean.indexOf("app/src/")
    return if (appIdx >= 0) clean.substring(appIdx) else clean.substringAfterLast("/work/").substringAfter('/')
  }
}
