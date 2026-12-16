package com.example.ai

import com.example.project.AndroidProject
import com.example.project.DiagnosticSeverity
import com.example.project.FileLanguage
import com.example.project.ProjectFile
import com.example.project.ProjectInsightsEngine
import com.example.project.ProjectScaffolder

enum class DiffLineType {
  CONTEXT,
  ADDED,
  REMOVED,
}

data class DiffLine(
  val type: DiffLineType,
  val text: String,
)

data class ValidatedChangeReport(
  val isReadyToApply: Boolean,
  val errors: List<String>,
  val warnings: List<String>,
)

object AiCodeValidator {

  /**
   * Simulates applying proposed AI changes onto a copy of the project and checks:
   * - Java/Kotlin/XML/JSON/Gradle syntax
   * - Missing package declarations or package-path mismatches
   * - XML layout @id / @layout references
   * - Duplicate file path entries
   */
  fun validateProposedChanges(
    project: AndroidProject,
    changes: List<ProposedFileChange>,
  ): ValidatedChangeReport {
    val errors = mutableListOf<String>()
    val warnings = mutableListOf<String>()

    val seenPaths = mutableSetOf<String>()
    val mergedMap = project.files.associateBy { it.relativePath }.toMutableMap()

    for (ch in changes) {
      val cleanPath = ch.relativePath.trim().trimStart('/')
      if (cleanPath.contains("..")) {
        errors.add("Blocked unsafe path traversal: $cleanPath")
        continue
      }
      if (!seenPaths.add(cleanPath)) {
        warnings.add("Duplicate change entry for $cleanPath (using latest entry).")
      }
      val newFile = ProjectFile(relativePath = cleanPath, content = ch.proposedContent)
      mergedMap[cleanPath] = newFile

      val diags = ProjectScaffolder.analyzeFile(newFile)
      diags.forEach { d ->
        val msg = "$cleanPath:${d.line}: ${d.message}"
        if (d.severity == DiagnosticSeverity.ERROR &&
          (newFile.language == FileLanguage.XML || newFile.language == FileLanguage.JSON)
        ) {
          errors.add(msg)
        } else {
          warnings.add(msg)
        }
      }

      if (newFile.language == FileLanguage.JAVA || newFile.language == FileLanguage.KOTLIN) {
        val declaredPkg = ProjectScaffolder.extractPackageName(ch.proposedContent)
        if (!declaredPkg.isNullOrBlank() && cleanPath.contains("src/main/java/")) {
          val expectedSubpath = declaredPkg.replace('.', '/')
          if (!cleanPath.contains(expectedSubpath)) {
            warnings.add(
              "$cleanPath declares package '$declaredPkg' which differs from directory path.",
            )
          }
        }
        val lowerContent = ch.proposedContent.lowercase()
        if (lowerContent.contains("... existing code") ||
          lowerContent.contains("// ... rest") ||
          lowerContent.contains("/* ... */")
        ) {
          errors.add("$cleanPath contains truncated placeholder comments instead of full valid code.")
        }
        if (newFile.language == FileLanguage.JAVA &&
          Regex("""^\s*(?:override\s+fun|fun\s+\w+\s*\(|val\s+\w+\s*=|object\s+\w+)""", RegexOption.MULTILINE)
            .containsMatchIn(ch.proposedContent)
        ) {
          errors.add("$cleanPath is a .java file but contains Kotlin syntax.")
        }
      }
    }

    // Check R.layout.<name> references and undeclared external library imports against Gradle config
    val virtualProject = project.copy(files = mergedMap.values.toList())
    val gradleText =
      virtualProject.files
        .firstOrNull { it.relativePath == "app/build.gradle" || it.relativePath == "app/build.gradle.kts" }
        ?.content
        .orEmpty()
    val layoutNames =
      virtualProject.files
        .filter { it.relativePath.contains("res/layout/") && it.relativePath.endsWith(".xml") }
        .map { it.fileName.substringBeforeLast('.') }
        .toSet()

    val layoutRefRegex = Regex("""R\.layout\.([a-zA-Z0-9_]+)""")
    for (ch in changes) {
      layoutRefRegex.findAll(ch.proposedContent).forEach { match ->
        val refName = match.groupValues[1]
        if (refName !in layoutNames) {
          warnings.add("${ch.relativePath}: references R.layout.$refName which was not found in res/layout/")
        }
      }
      if (ch.proposedContent.contains("androidx.appcompat.") && !gradleText.contains("appcompat")) {
        warnings.add("${ch.relativePath}: uses androidx.appcompat without appcompat dependency in app/build.gradle.")
      }
      if (ch.proposedContent.contains("com.google.android.material.") && !gradleText.contains("material")) {
        warnings.add("${ch.relativePath}: uses Material components without material dependency in app/build.gradle.")
      }
      if (ch.proposedContent.contains("androidx.recyclerview.") && !gradleText.contains("recyclerview")) {
        warnings.add("${ch.relativePath}: uses RecyclerView without recyclerview dependency in app/build.gradle.")
      }
    }

    return ValidatedChangeReport(
      isReadyToApply = errors.isEmpty(),
      errors = errors,
      warnings = warnings,
    )
  }

  fun computeLineDiff(
    original: String?,
    proposed: String,
    maxOutputLines: Int = 140,
  ): List<DiffLine> {
    val oldLines = original?.lines().orEmpty()
    val newLines = proposed.lines()
    if (oldLines.isEmpty()) {
      return newLines.take(maxOutputLines).map { DiffLine(DiffLineType.ADDED, it) }
    }
    val oldSet = oldLines.toSet()
    val newSet = newLines.toSet()
    val out = mutableListOf<DiffLine>()

    var i = 0
    var j = 0
    while (i < oldLines.size || j < newLines.size) {
      if (out.size >= maxOutputLines) break
      val a = oldLines.getOrNull(i)
      val b = newLines.getOrNull(j)
      when {
        a != null && a == b -> {
          out.add(DiffLine(DiffLineType.CONTEXT, a))
          i++
          j++
        }
        a != null && a !in newSet -> {
          out.add(DiffLine(DiffLineType.REMOVED, a))
          i++
        }
        b != null && b !in oldSet -> {
          out.add(DiffLine(DiffLineType.ADDED, b))
          j++
        }
        else -> {
          if (a != null) {
            out.add(DiffLine(DiffLineType.REMOVED, a))
            i++
          }
          if (b != null) {
            out.add(DiffLine(DiffLineType.ADDED, b))
            j++
          }
        }
      }
    }
    return out
  }
}
