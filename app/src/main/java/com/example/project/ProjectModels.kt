package com.example.project

enum class ProjectMode(val label: String, val description: String) {
  SINGLE_JAVA(
    label = "Single Java Mode",
    description = "Write MainActivity.java while Nebula auto-generates Manifest, Gradle, Theme & Resources",
  ),
  FULL_PROJECT(
    label = "Full Project Mode",
    description = "Multi-file Android Java studio with full Java, XML, Drawables & Gradle access",
  ),
}

enum class FileLanguage(val label: String) {
  JAVA("Java"),
  XML("XML"),
  GRADLE("Gradle"),
  YAML("YAML"),
  TEXT("Text");

  companion object {
    fun fromPath(path: String): FileLanguage {
      val lower = path.lowercase()
      return when {
        lower.endsWith(".java") -> JAVA
        lower.endsWith(".xml") -> XML
        lower.endsWith(".gradle") || lower.endsWith(".gradle.kts") || lower.endsWith(".properties") ->
          GRADLE
        lower.endsWith(".yml") || lower.endsWith(".yaml") -> YAML
        else -> TEXT
      }
    }
  }
}

data class ProjectFile(
  val relativePath: String,
  val content: String,
  val isAutoManaged: Boolean = false,
) {
  val fileName: String
    get() = relativePath.substringAfterLast('/')

  val language: FileLanguage
    get() = FileLanguage.fromPath(relativePath)
}

data class AndroidProject(
  val id: String,
  val name: String,
  val packageName: String,
  val mode: ProjectMode,
  val versionName: String = "1.0.0",
  val versionCode: Int = 1,
  val minSdk: Int = 24,
  val targetSdk: Int = 35,
  val createdAt: Long = System.currentTimeMillis(),
  val updatedAt: Long = System.currentTimeMillis(),
  val files: List<ProjectFile> = emptyList(),
) {
  val mainActivityPath: String
    get() {
      val pkgDir = packageName.replace('.', '/')
      return "app/src/main/java/$pkgDir/MainActivity.java"
    }
}

data class ProjectSummary(
  val id: String,
  val name: String,
  val packageName: String,
  val mode: ProjectMode,
  val versionName: String,
  val fileCount: Int,
  val updatedAt: Long,
)

enum class DiagnosticSeverity {
  ERROR,
  WARNING,
}

data class CodeDiagnostic(
  val line: Int,
  val message: String,
  val severity: DiagnosticSeverity,
)
