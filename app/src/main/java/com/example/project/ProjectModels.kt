package com.example.project

enum class ProjectMode(val label: String, val description: String) {
  SINGLE_JAVA(
    label = "Single File Mode",
    description = "Focus on MainActivity while Nebula auto-manages Manifest, Gradle, Theme & Resources",
  ),
  FULL_PROJECT(
    label = "Full Project Mode",
    description = "Full multi-file Android Studio workspace with Java, Kotlin, XML, Drawables, Assets & Gradle",
  ),
}

enum class ProgrammingLanguage(val label: String) {
  JAVA("Java"),
  KOTLIN("Kotlin"),
  JAVA_AND_KOTLIN("Java + Kotlin"),
}

enum class ProjectTemplate(val label: String, val subtitle: String) {
  EMPTY("Empty Android", "Minimal Android project shell"),
  JAVA_APP("Java App", "Classic Android Java starter with interactive layout"),
  KOTLIN_APP("Kotlin App", "Modern Kotlin Activity starter with interactive layout"),
  MATERIAL_DESIGN("Material Design", "Card-based Material UI layout and themed resources"),
  WEBVIEW_APP("WebView Browser", "Android WebView container with navigation controls"),
  UTILITY_APP("Utility Tool", "Multi-input calculator/converter utility template"),
  MEDIA_APP("Media Player", "Audio/video controller layout with playback controls"),
  API_CLIENT("API Client", "Async HTTP JSON fetcher template with background executor"),
}

enum class FileLanguage(val label: String, val isBinaryDefault: Boolean = false) {
  JAVA("Java"),
  KOTLIN("Kotlin"),
  XML("XML"),
  GRADLE("Gradle"),
  JSON("JSON"),
  PROPERTIES("Properties"),
  YAML("YAML"),
  PROGUARD("ProGuard"),
  IMAGE("Image", isBinaryDefault = true),
  BINARY("Binary Asset", isBinaryDefault = true),
  TEXT("Text");

  companion object {
    fun fromPath(path: String): FileLanguage {
      val lower = path.lowercase()
      return when {
        lower.endsWith(".java") -> JAVA
        lower.endsWith(".kt") || lower.endsWith(".kts") && !lower.endsWith(".gradle.kts") -> KOTLIN
        lower.endsWith(".xml") -> XML
        lower.endsWith(".gradle") || lower.endsWith(".gradle.kts") -> GRADLE
        lower.endsWith(".json") -> JSON
        lower.endsWith(".properties") -> PROPERTIES
        lower.endsWith(".yml") || lower.endsWith(".yaml") -> YAML
        lower.endsWith(".pro") -> PROGUARD
        lower.endsWith(".png") ||
          lower.endsWith(".jpg") ||
          lower.endsWith(".jpeg") ||
          lower.endsWith(".webp") -> IMAGE
        lower.endsWith(".ttf") ||
          lower.endsWith(".otf") ||
          lower.endsWith(".mp3") ||
          lower.endsWith(".wav") ||
          lower.endsWith(".ogg") ||
          lower.endsWith(".so") ||
          lower.endsWith(".jar") -> BINARY
        else -> TEXT
      }
    }
  }
}

data class ProjectFile(
  val relativePath: String,
  val content: String,
  val isAutoManaged: Boolean = false,
  val isBinary: Boolean = false,
  val base64Content: String = "",
) {
  val fileName: String
    get() = relativePath.substringAfterLast('/')

  val language: FileLanguage
    get() = FileLanguage.fromPath(relativePath)
}

data class ProjectCreationConfig(
  val name: String = "NebulaApp",
  val packageName: String = "com.nebula.app",
  val applicationId: String = "com.nebula.app",
  val projectLocation: String = "",
  val mode: ProjectMode = ProjectMode.FULL_PROJECT,
  val language: ProgrammingLanguage = ProgrammingLanguage.KOTLIN,
  val template: ProjectTemplate = ProjectTemplate.KOTLIN_APP,
  val minSdk: Int = 24,
  val compileSdk: Int = 36,
  val targetSdk: Int = 36,
  val gradleVersion: String = "8.11.1",
  val agpVersion: String = "8.8.2",
  val javaVersion: String = "17",
  val kotlinVersion: String = "2.1.10",
  val buildConfiguration: String = "debug",
  val versionName: String = "1.0.0",
  val versionCode: Int = 1,
  val description: String = "Android application built with Nebula IDE 2.0",
  val includeInternetPermission: Boolean = false,
  val allowCleartextTraffic: Boolean = false,
  val initialFiles: List<ProjectFile> = emptyList(),
)

data class AndroidProject(
  val id: String,
  val name: String,
  val packageName: String,
  val mode: ProjectMode,
  val versionName: String = "1.0.0",
  val versionCode: Int = 1,
  val minSdk: Int = 24,
  val targetSdk: Int = 36,
  val compileSdk: Int = 36,
  val applicationId: String = packageName,
  val projectLocation: String = "",
  val folderName: String = "",
  val programmingLanguage: ProgrammingLanguage = ProgrammingLanguage.JAVA,
  val template: ProjectTemplate = ProjectTemplate.JAVA_APP,
  val gradleVersion: String = "8.11.1",
  val agpVersion: String = "8.8.2",
  val javaVersion: String = "17",
  val kotlinVersion: String = "2.1.10",
  val buildConfiguration: String = "debug",
  val description: String = "",
  val hasCustomIcon: Boolean = false,
  val createdAt: Long = System.currentTimeMillis(),
  val updatedAt: Long = System.currentTimeMillis(),
  val files: List<ProjectFile> = emptyList(),
) {
  val mainActivityPath: String
    get() {
      val existingMain =
        files.firstOrNull {
          it.relativePath.endsWith("MainActivity.kt") ||
            it.relativePath.endsWith("MainActivity.java")
        }
      if (existingMain != null) return existingMain.relativePath
      val pkgDir = packageName.replace('.', '/')
      val ext =
        if (programmingLanguage == ProgrammingLanguage.KOTLIN) "kt" else "java"
      return "app/src/main/java/$pkgDir/MainActivity.$ext"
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
  val applicationId: String = packageName,
  val programmingLanguage: ProgrammingLanguage = ProgrammingLanguage.JAVA,
  val minSdk: Int = 24,
  val compileSdk: Int = 36,
  val targetSdk: Int = 36,
  val hasCustomIcon: Boolean = false,
  val folderName: String = "",
  val projectLocation: String = "",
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
