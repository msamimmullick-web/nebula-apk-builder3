package com.example.project

import android.content.Context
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
    withContext(Dispatchers.IO) {
      val id = UUID.randomUUID().toString()
      val cleanName = name.trim().ifBlank { "MyJavaApp" }
      val cleanPkg = sanitizePackageName(packageName)
      val now = System.currentTimeMillis()
      val files = ProjectScaffolder.createProjectFiles(cleanName, cleanPkg, mode)
      val project =
        AndroidProject(
          id = id,
          name = cleanName,
          packageName = cleanPkg,
          mode = mode,
          createdAt = now,
          updatedAt = now,
          files = files,
        )
      saveProjectSync(project)
      refreshProjectList()
      project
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
      val filesDir = File(dir, FILES_SUBDIR)
      val files =
        if (filesDir.exists()) {
          filesDir
            .walkTopDown()
            .filter { it.isFile }
            .map { f ->
              val rel = f.relativeTo(filesDir).invariantSeparatorsPath
              ProjectFile(
                relativePath = rel,
                content = f.readText(),
                isAutoManaged =
                  mode == ProjectMode.SINGLE_JAVA && !rel.endsWith("MainActivity.java"),
              )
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
        targetSdk = json.optInt("targetSdk", 35),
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

  suspend fun exportProjectAsZip(project: AndroidProject, outputStream: OutputStream) =
    withContext(Dispatchers.IO) {
      ZipOutputStream(outputStream.buffered()).use { zos ->
        for (file in project.files) {
          val entry = ZipEntry(file.relativePath)
          zos.putNextEntry(entry)
          zos.write(file.content.toByteArray(Charsets.UTF_8))
          zos.closeEntry()
        }
      }
    }

  /**
   * Imports a zipped Android project safely, enforcing strict path confinement (blocking Zip Slip).
   */
  suspend fun importProjectFromZip(projectName: String, inputStream: InputStream): Result<AndroidProject> =
    withContext(Dispatchers.IO) {
      try {
        val importedFiles = mutableListOf<ProjectFile>()
        ZipInputStream(inputStream.buffered()).use { zis ->
          var entry = zis.nextEntry
          while (entry != null) {
            if (!entry.isDirectory) {
              val rawName = entry.name.replace('\\', '/').trimStart('/')
              // Block path traversal (".." segments or null bytes)
              if (
                rawName.isNotBlank() &&
                  !rawName.contains("..") &&
                  !rawName.contains('\u0000') &&
                  isTextEditableOrProjectFile(rawName)
              ) {
                val bytes = zis.readBytes()
                if (bytes.size <= 512 * 1024) {
                  importedFiles.add(
                    ProjectFile(
                      relativePath = rawName,
                      content = bytes.toString(Charsets.UTF_8),
                    ),
                  )
                }
              }
            }
            zis.closeEntry()
            entry = zis.nextEntry
          }
        }
        if (importedFiles.isEmpty()) {
          return@withContext Result.failure(
            IllegalArgumentException("No supported Java, XML, or Gradle files found in archive."),
          )
        }
        // Strip common single top-level wrapper folder if present
        val normalizedFiles = stripCommonWrapperFolder(importedFiles)
        val detectedPkg =
          normalizedFiles
            .firstOrNull { it.relativePath.endsWith(".java") }
            ?.let { ProjectScaffolder.extractPackageName(it.content) }
            ?: "com.nebula.imported"
        val mode =
          if (normalizedFiles.count { it.relativePath.endsWith(".java") } <= 1 &&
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
            mode = mode,
            createdAt = now,
            updatedAt = now,
            files = normalizedFiles,
          )
        saveProjectSync(project)
        refreshProjectList()
        Result.success(project)
      } catch (e: Exception) {
        Result.failure(e)
      }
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
      outFile.writeText(file.content)
    }

    val metaJson =
      JSONObject().apply {
        put("id", project.id)
        put("name", project.name)
        put("packageName", project.packageName)
        put("mode", project.mode.name)
        put("versionName", project.versionName)
        put("versionCode", project.versionCode)
        put("minSdk", project.minSdk)
        put("targetSdk", project.targetSdk)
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
      ProjectSummary(
        id = json.getString("id"),
        name = json.getString("name"),
        packageName = json.getString("packageName"),
        mode = mode,
        versionName = json.optString("versionName", "1.0.0"),
        fileCount = json.optInt("fileCount", 0),
        updatedAt = json.optLong("updatedAt", 0L),
      )
    } catch (_: Exception) {
      null
    }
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

  private fun isTextEditableOrProjectFile(path: String): Boolean {
    val lower = path.lowercase()
    return lower.endsWith(".java") ||
      lower.endsWith(".xml") ||
      lower.endsWith(".gradle") ||
      lower.endsWith(".gradle.kts") ||
      lower.endsWith(".properties") ||
      lower.endsWith(".yml") ||
      lower.endsWith(".yaml") ||
      lower.endsWith(".pro") ||
      lower.endsWith(".md") ||
      lower.endsWith(".txt")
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
