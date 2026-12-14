package com.example.project

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class ProjectRepository(private val context: Context) {

  private val projectsRootDir: File
    get() = File(context.filesDir, "nebula_projects").apply { mkdirs() }

  private val backupsRootDir: File
    get() = File(context.filesDir, "nebula_backups").apply { mkdirs() }

  private val _projects = MutableStateFlow<List<ProjectSummary>>(emptyList())
  val projects: StateFlow<List<ProjectSummary>> = _projects.asStateFlow()

  suspend fun refreshProjectList() =
    withContext(Dispatchers.IO) {
      val list =
        projectsRootDir
          .listFiles()
          ?.filter { it.isDirectory && File(it, METADATA_FILE).exists() }
          ?.mapNotNull { dir -> readSummary(dir) }
          ?.sortedByDescending { it.updatedAt }
          ?: emptyList()
      _projects.value = list
    }

  suspend fun createProject(
    name: String,
    packageName: String,
    mode: ProjectMode,
  ): AndroidProject =
    createProject(
      config =
        ProjectCreationConfig(
          name = name,
          packageName = packageName,
          applicationId = packageName,
          mode = mode,
          language = ProgrammingLanguage.JAVA,
          template = ProjectTemplate.JAVA_APP,
        ),
      iconResources = null,
    )

  suspend fun createProject(
    config: ProjectCreationConfig,
    iconResources: GeneratedIconResources? = null,
  ): AndroidProject =
    withContext(Dispatchers.IO) {
      val id = UUID.randomUUID().toString()
      val cleanName = config.name.trim().ifBlank { "NebulaApp" }
      val cleanPkg = sanitizePackageName(config.packageName)
      val cleanAppId = config.applicationId.trim().ifBlank { cleanPkg }
      val normalizedConfig =
        config.copy(
          name = cleanName,
          packageName = cleanPkg,
          applicationId = cleanAppId,
        )
      val now = System.currentTimeMillis()
      var files = ProjectScaffolder.createProjectFiles(normalizedConfig)
      if (iconResources != null) {
        files = mergeIconResources(files, iconResources)
      }
      val project =
        AndroidProject(
          id = id,
          name = cleanName,
          packageName = cleanPkg,
          mode = normalizedConfig.mode,
          versionName = normalizedConfig.versionName,
          versionCode = normalizedConfig.versionCode,
          minSdk = normalizedConfig.minSdk,
          targetSdk = normalizedConfig.targetSdk,
          compileSdk = normalizedConfig.compileSdk,
          applicationId = cleanAppId,
          projectLocation = normalizedConfig.projectLocation.ifBlank { "internal/nebula_projects/$id" },
          programmingLanguage = normalizedConfig.language,
          template = normalizedConfig.template,
          gradleVersion = normalizedConfig.gradleVersion,
          agpVersion = normalizedConfig.agpVersion,
          javaVersion = normalizedConfig.javaVersion,
          kotlinVersion = normalizedConfig.kotlinVersion,
          buildConfiguration = normalizedConfig.buildConfiguration,
          description = normalizedConfig.description,
          hasCustomIcon = iconResources != null,
          createdAt = now,
          updatedAt = now,
          files = files,
        )
      saveProjectSync(project)
      refreshProjectList()
      project
    }

  fun applyIconToProject(
    project: AndroidProject,
    iconResources: GeneratedIconResources,
  ): AndroidProject {
    val merged = mergeIconResources(project.files, iconResources)
    return project.copy(files = merged, hasCustomIcon = true, updatedAt = System.currentTimeMillis())
  }

  private fun mergeIconResources(
    files: List<ProjectFile>,
    iconResources: GeneratedIconResources,
  ): List<ProjectFile> {
    val iconPaths = iconResources.files.map { it.relativePath }.toSet()
    val filtered =
      files.filterNot { f ->
        f.relativePath in iconPaths ||
          f.relativePath == "app/src/main/res/drawable/ic_launcher_foreground.xml" ||
          f.relativePath.startsWith("app/src/main/res/mipmap-")
      }
    return (filtered + iconResources.files).sortedBy { it.relativePath }
  }

  suspend fun openProject(projectId: String): AndroidProject? =
    withContext(Dispatchers.IO) {
      val dir = resolveProjectDir(projectId) ?: return@withContext null
      val metaFile = File(dir, METADATA_FILE)
      if (!metaFile.exists()) return@withContext null
      val json = JSONObject(metaFile.readText())
      val mode =
        runCatching { ProjectMode.valueOf(json.optString("mode")) }
          .getOrDefault(ProjectMode.SINGLE_JAVA)
      val language =
        runCatching { ProgrammingLanguage.valueOf(json.optString("programmingLanguage")) }
          .getOrDefault(ProgrammingLanguage.JAVA)
      val template =
        runCatching { ProjectTemplate.valueOf(json.optString("template")) }
          .getOrDefault(ProjectTemplate.JAVA_APP)
      val filesDir = File(dir, FILES_SUBDIR)
      val files =
        if (filesDir.exists()) {
          filesDir
            .walkTopDown()
            .filter { it.isFile }
            .map { f ->
              val rel = f.relativeTo(filesDir).invariantSeparatorsPath
              val lang = FileLanguage.fromPath(rel)
              val isBin = lang.isBinaryDefault
              if (isBin) {
                val bytes = f.readBytes()
                ProjectFile(
                  relativePath = rel,
                  content = "[Binary Asset: ${bytes.size} bytes]",
                  isAutoManaged = mode == ProjectMode.SINGLE_JAVA && !rel.endsWith("MainActivity.java") && !rel.endsWith("MainActivity.kt"),
                  isBinary = true,
                  base64Content = Base64.encodeToString(bytes, Base64.NO_WRAP),
                )
              } else {
                ProjectFile(
                  relativePath = rel,
                  content = f.readText(),
                  isAutoManaged =
                    mode == ProjectMode.SINGLE_JAVA &&
                      !rel.endsWith("MainActivity.java") &&
                      !rel.endsWith("MainActivity.kt"),
                )
              }
            }
            .sortedBy { it.relativePath }
            .toList()
        } else {
          emptyList()
        }
      AndroidProject(
        id = json.getString("id"),
        name = json.getString("name"),
        packageName = json.getString("packageName"),
        mode = mode,
        versionName = json.optString("versionName", "1.0.0"),
        versionCode = json.optInt("versionCode", 1),
        minSdk = json.optInt("minSdk", 24),
        targetSdk = json.optInt("targetSdk", 36),
        compileSdk = json.optInt("compileSdk", json.optInt("targetSdk", 36)),
        applicationId = json.optString("applicationId", json.getString("packageName")),
        projectLocation = json.optString("projectLocation", ""),
        programmingLanguage = language,
        template = template,
        gradleVersion = json.optString("gradleVersion", "8.11.1"),
        agpVersion = json.optString("agpVersion", "8.8.2"),
        javaVersion = json.optString("javaVersion", "17"),
        kotlinVersion = json.optString("kotlinVersion", "2.1.10"),
        buildConfiguration = json.optString("buildConfiguration", "debug"),
        description = json.optString("description", ""),
        hasCustomIcon = json.optBoolean("hasCustomIcon", false),
        createdAt = json.optLong("createdAt", System.currentTimeMillis()),
        updatedAt = json.optLong("updatedAt", System.currentTimeMillis()),
        files = files,
      )
    }

  suspend fun saveProject(project: AndroidProject) =
    withContext(Dispatchers.IO) {
      saveProjectSync(project.copy(updatedAt = System.currentTimeMillis()))
      refreshProjectList()
    }

  suspend fun renameProject(projectId: String, newName: String): AndroidProject? =
    withContext(Dispatchers.IO) {
      val existing = openProject(projectId) ?: return@withContext null
      val cleanName = newName.trim().ifBlank { return@withContext existing }
      val updated = existing.copy(name = cleanName, updatedAt = System.currentTimeMillis())
      saveProjectSync(updated)
      refreshProjectList()
      updated
    }

  suspend fun duplicateProject(projectId: String): AndroidProject? =
    withContext(Dispatchers.IO) {
      val existing = openProject(projectId) ?: return@withContext null
      val now = System.currentTimeMillis()
      val copy =
        existing.copy(
          id = UUID.randomUUID().toString(),
          name = "${existing.name} Copy",
          createdAt = now,
          updatedAt = now,
        )
      saveProjectSync(copy)
      refreshProjectList()
      copy
    }

  suspend fun deleteProject(projectId: String) =
    withContext(Dispatchers.IO) {
      resolveProjectDir(projectId)?.deleteRecursively()
      refreshProjectList()
    }

  suspend fun createProjectBackupZip(project: AndroidProject, label: String): File =
    withContext(Dispatchers.IO) {
      val projectBackupDir = File(backupsRootDir, project.id).apply { mkdirs() }
      val safeName = label.replace(Regex("[^a-zA-Z0-9._-]"), "_")
      val outFile = File(projectBackupDir, "backup_${System.currentTimeMillis()}_$safeName.zip")
      outFile.outputStream().use { writeProjectZipSync(project, it) }
      outFile
    }

  suspend fun restoreProjectFromBackupZip(projectId: String, zipFile: File): Result<AndroidProject> =
    withContext(Dispatchers.IO) {
      if (!zipFile.exists()) {
        return@withContext Result.failure(IllegalStateException("Backup archive not found."))
      }
      val existing = openProject(projectId)
      zipFile.inputStream().use { inp ->
        val imported = parseZipStream(inp)
        if (imported.isEmpty()) {
          return@withContext Result.failure(IllegalStateException("Backup archive is empty."))
        }
        val restored =
          if (existing != null) {
            existing.copy(files = imported.sortedBy { it.relativePath }, updatedAt = System.currentTimeMillis())
          } else {
            AndroidProject(
              id = projectId,
              name = "RestoredProject",
              packageName = "com.nebula.restored",
              mode = ProjectMode.FULL_PROJECT,
              files = imported.sortedBy { it.relativePath },
            )
          }
        saveProjectSync(restored)
        refreshProjectList()
        Result.success(restored)
      }
    }

  suspend fun exportProjectAsZip(project: AndroidProject, outputStream: OutputStream) =
    withContext(Dispatchers.IO) { writeProjectZipSync(project, outputStream) }

  private fun writeProjectZipSync(project: AndroidProject, outputStream: OutputStream) {
    ZipOutputStream(outputStream.buffered()).use { zos ->
      for (file in project.files) {
        val entry = ZipEntry(file.relativePath)
        zos.putNextEntry(entry)
        if (file.isBinary && file.base64Content.isNotBlank()) {
          zos.write(Base64.decode(file.base64Content, Base64.NO_WRAP))
        } else {
          zos.write(file.content.toByteArray(Charsets.UTF_8))
        }
        zos.closeEntry()
      }
    }
  }

  suspend fun importProjectFromZip(projectName: String, inputStream: InputStream): Result<AndroidProject> =
    withContext(Dispatchers.IO) {
      try {
        val importedFiles = parseZipStream(inputStream)
        if (importedFiles.isEmpty()) {
          return@withContext Result.failure(
            IllegalArgumentException("No supported Android project files found in archive."),
          )
        }
        val normalizedFiles = stripCommonWrapperFolder(importedFiles)
        val detectedPkg =
          normalizedFiles
            .firstOrNull { it.relativePath.endsWith(".java") || it.relativePath.endsWith(".kt") }
            ?.let { ProjectScaffolder.extractPackageName(it.content) }
            ?: "com.nebula.imported"
        val hasKotlin = normalizedFiles.any { it.relativePath.endsWith(".kt") }
        val hasJava = normalizedFiles.any { it.relativePath.endsWith(".java") }
        val lang =
          when {
            hasKotlin && hasJava -> ProgrammingLanguage.JAVA_AND_KOTLIN
            hasKotlin -> ProgrammingLanguage.KOTLIN
            else -> ProgrammingLanguage.JAVA
          }
        val mode =
          if (normalizedFiles.count { it.relativePath.endsWith(".java") || it.relativePath.endsWith(".kt") } <= 1 &&
            normalizedFiles.none { it.relativePath.contains("res/layout/") }
          ) {
            ProjectMode.SINGLE_JAVA
          } else {
            ProjectMode.FULL_PROJECT
          }

        val now = System.currentTimeMillis()
        val project =
          AndroidProject(
            id = UUID.randomUUID().toString(),
            name = projectName.trim().ifBlank { "Imported Project" },
            packageName = detectedPkg,
            applicationId = detectedPkg,
            mode = mode,
            programmingLanguage = lang,
            createdAt = now,
            updatedAt = now,
            files = normalizedFiles.sortedBy { it.relativePath },
          )
        saveProjectSync(project)
        refreshProjectList()
        Result.success(project)
      } catch (e: Exception) {
        Result.failure(e)
      }
    }

  private fun parseZipStream(inputStream: InputStream): List<ProjectFile> {
    val importedFiles = mutableListOf<ProjectFile>()
    ZipInputStream(inputStream.buffered()).use { zis ->
      var entry = zis.nextEntry
      while (entry != null) {
        if (!entry.isDirectory) {
          val rawName = entry.name.replace('\\', '/').trimStart('/')
          if (rawName.isNotBlank() && !rawName.contains("..") && !rawName.contains('\u0000')) {
            val lang = FileLanguage.fromPath(rawName)
            if (isSupportedImportFile(rawName)) {
              val bytes = zis.readBytes()
              if (bytes.size <= 4 * 1024 * 1024) {
                if (lang.isBinaryDefault) {
                  importedFiles.add(
                    ProjectFile(
                      relativePath = rawName,
                      content = "[Binary Asset: ${bytes.size} bytes]",
                      isBinary = true,
                      base64Content = Base64.encodeToString(bytes, Base64.NO_WRAP),
                    ),
                  )
                } else {
                  importedFiles.add(
                    ProjectFile(
                      relativePath = rawName,
                      content = bytes.toString(Charsets.UTF_8),
                    ),
                  )
                }
              }
            }
          }
        }
        zis.closeEntry()
        entry = zis.nextEntry
      }
    }
    return importedFiles
  }

  private fun saveProjectSync(project: AndroidProject) {
    val dir = File(projectsRootDir, project.id).apply { mkdirs() }
    val filesDir = File(dir, FILES_SUBDIR)
    if (filesDir.exists()) filesDir.deleteRecursively()
    filesDir.mkdirs()

    val canonicalRoot = filesDir.canonicalPath + File.separator
    for (file in project.files) {
      val cleanRel = file.relativePath.replace('\\', '/').trimStart('/')
      if (cleanRel.contains("..")) continue
      val outFile = File(filesDir, cleanRel)
      if (!outFile.canonicalPath.startsWith(canonicalRoot)) continue
      outFile.parentFile?.mkdirs()
      if (file.isBinary && file.base64Content.isNotBlank()) {
        outFile.writeBytes(Base64.decode(file.base64Content, Base64.NO_WRAP))
      } else {
        outFile.writeText(file.content)
      }
    }

    val metaJson =
      JSONObject().apply {
        put("id", project.id)
        put("name", project.name)
        put("packageName", project.packageName)
        put("applicationId", project.applicationId)
        put("projectLocation", project.projectLocation)
        put("mode", project.mode.name)
        put("programmingLanguage", project.programmingLanguage.name)
        put("template", project.template.name)
        put("versionName", project.versionName)
        put("versionCode", project.versionCode)
        put("minSdk", project.minSdk)
        put("compileSdk", project.compileSdk)
        put("targetSdk", project.targetSdk)
        put("gradleVersion", project.gradleVersion)
        put("agpVersion", project.agpVersion)
        put("javaVersion", project.javaVersion)
        put("kotlinVersion", project.kotlinVersion)
        put("buildConfiguration", project.buildConfiguration)
        put("description", project.description)
        put("hasCustomIcon", project.hasCustomIcon)
        put("createdAt", project.createdAt)
        put("updatedAt", project.updatedAt)
        put("fileCount", project.files.size)
      }
    File(dir, METADATA_FILE).writeText(metaJson.toString())
  }

  private fun readSummary(dir: File): ProjectSummary? {
    return try {
      val json = JSONObject(File(dir, METADATA_FILE).readText())
      val mode =
        runCatching { ProjectMode.valueOf(json.optString("mode")) }
          .getOrDefault(ProjectMode.SINGLE_JAVA)
      val language =
        runCatching { ProgrammingLanguage.valueOf(json.optString("programmingLanguage")) }
          .getOrDefault(ProgrammingLanguage.JAVA)
      ProjectSummary(
        id = json.getString("id"),
        name = json.getString("name"),
        packageName = json.getString("packageName"),
        applicationId = json.optString("applicationId", json.getString("packageName")),
        mode = mode,
        programmingLanguage = language,
        versionName = json.optString("versionName", "1.0.0"),
        fileCount = json.optInt("fileCount", 0),
        updatedAt = json.optLong("updatedAt", 0L),
        minSdk = json.optInt("minSdk", 24),
        compileSdk = json.optInt("compileSdk", json.optInt("targetSdk", 36)),
        targetSdk = json.optInt("targetSdk", 36),
        hasCustomIcon = json.optBoolean("hasCustomIcon", false),
      )
    } catch (_: Exception) {
      null
    }
  }

  fun loadProjectIconPreviewBytes(projectId: String): ByteArray? {
    val dir = resolveProjectDir(projectId) ?: return null
    val filesDir = File(dir, FILES_SUBDIR)
    val candidates =
      listOf(
        "app/src/main/res/mipmap-xxhdpi/ic_launcher.png",
        "app/src/main/res/mipmap-xhdpi/ic_launcher.png",
        "app/src/main/res/drawable/ic_launcher_foreground.png",
      )
    return candidates
      .map { File(filesDir, it) }
      .firstOrNull { it.exists() && it.isFile }
      ?.readBytes()
  }

  private fun resolveProjectDir(projectId: String): File? {
    if (projectId.isBlank() || projectId.contains("/") || projectId.contains("..")) return null
    val dir = File(projectsRootDir, projectId)
    return dir.takeIf { it.canonicalPath.startsWith(projectsRootDir.canonicalPath + File.separator) }
  }

  private fun stripCommonWrapperFolder(files: List<ProjectFile>): List<ProjectFile> {
    val firstSegs = files.mapNotNull { it.relativePath.substringBefore('/', "").takeIf { s -> s.isNotEmpty() } }.distinct()
    val allHaveSlash = files.all { it.relativePath.contains('/') }
    return if (allHaveSlash && firstSegs.size == 1 && firstSegs.first() !in setOf("app", "gradle")) {
      val prefix = firstSegs.first() + "/"
      files.map { it.copy(relativePath = it.relativePath.removePrefix(prefix)) }
    } else {
      files
    }
  }

  private fun isSupportedImportFile(path: String): Boolean {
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
      lower.endsWith(".otf")
  }

  private fun sanitizePackageName(pkg: String): String {
    val cleaned =
      pkg
        .lowercase()
        .replace(Regex("[^a-z0-9_.]"), "")
        .split('.')
        .filter { it.isNotBlank() && it.first().isLetter() }
        .joinToString(".")
    return if (cleaned.contains('.')) cleaned else "com.nebula.app"
  }

  companion object {
    private const val METADATA_FILE = "project_meta.json"
    private const val FILES_SUBDIR = "files"
  }
}
