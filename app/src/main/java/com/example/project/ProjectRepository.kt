package com.example.project

import android.content.Context
import android.net.Uri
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

  data class UploadProgressUpdate(
    val progress: Float,
    val processedFiles: Int,
    val totalFiles: Int,
    val processedBytes: Long,
    val totalBytes: Long,
    val currentFileName: String,
    val stageLabel: String,
  )

  data class ProjectSyncResult(
    val project: AndroidProject,
    val updatedCount: Int = 0,
    val addedCount: Int = 0,
  ) {
    val totalSynced: Int
      get() = updatedCount + addedCount
  }

  private val projectsRootDir: File
    get() = File(context.filesDir, "nebula_projects").apply { mkdirs() }

  val externalProjectsRootDir: File
    get() = (context.getExternalFilesDir("NebulaProjects") ?: File(context.filesDir, "NebulaProjects")).apply { mkdirs() }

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
    workspaceTreeUri: String? = null,
  ): AndroidProject =
    withContext(Dispatchers.IO) {
      val id = UUID.randomUUID().toString()
      val cleanName = config.name.trim().ifBlank { "NebulaApp" }
      val cleanPkg = sanitizePackageName(config.packageName)
      val cleanAppId = config.applicationId.trim().ifBlank { cleanPkg }
      val folderName = allocateUniqueFolderName(cleanName)
      val externalDir = File(externalProjectsRootDir, folderName)
      val locationDisplay =
        config.projectLocation.trim()
          .takeIf { it.isNotBlank() && it != "internal/nebula_projects" }
          ?: externalDir.absolutePath
      val normalizedConfig =
        config.copy(
          name = cleanName,
          packageName = cleanPkg,
          applicationId = cleanAppId,
          projectLocation = locationDisplay,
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
          projectLocation = externalDir.absolutePath,
          folderName = folderName,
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
      saveProjectSync(project, workspaceTreeUri = workspaceTreeUri)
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

  suspend fun openProject(
    projectId: String,
    workspaceTreeUri: String? = null,
  ): AndroidProject? =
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
      val projectName = json.getString("name")
      val resolvedFolderName =
        json.optString("folderName", "").ifBlank { sanitizeFolderName(projectName) }
      val resolvedExtDir = File(externalProjectsRootDir, resolvedFolderName)
      val loaded =
        AndroidProject(
          id = json.getString("id"),
          name = projectName,
          packageName = json.getString("packageName"),
          mode = mode,
          versionName = json.optString("versionName", "1.0.0"),
          versionCode = json.optInt("versionCode", 1),
          minSdk = json.optInt("minSdk", 24),
          targetSdk = json.optInt("targetSdk", 36),
          compileSdk = json.optInt("compileSdk", json.optInt("targetSdk", 36)),
          applicationId = json.optString("applicationId", json.getString("packageName")),
          projectLocation = json.optString("projectLocation", "").ifBlank { resolvedExtDir.absolutePath },
          folderName = resolvedFolderName,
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
      val synced = syncExternalChangesIntoProjectSync(loaded, workspaceTreeUri = workspaceTreeUri)
      if (synced.totalSynced > 0) {
        saveProjectSync(synced.project, workspaceTreeUri = workspaceTreeUri)
        refreshProjectList()
      }
      synced.project
    }

  suspend fun saveProject(project: AndroidProject, workspaceTreeUri: String? = null) =
    withContext(Dispatchers.IO) {
      val folder = project.folderName.ifBlank { sanitizeFolderName(project.name) }
      val extDir = File(externalProjectsRootDir, folder)
      val normalized =
        project.copy(
          folderName = folder,
          projectLocation = extDir.absolutePath,
          updatedAt = System.currentTimeMillis(),
        )
      saveProjectSync(normalized, workspaceTreeUri = workspaceTreeUri)
      refreshProjectList()
    }

  suspend fun syncProjectWithExternalStorage(
    project: AndroidProject,
    workspaceTreeUri: String? = null,
  ): ProjectSyncResult =
    withContext(Dispatchers.IO) {
      val syncRes = syncExternalChangesIntoProjectSync(project, workspaceTreeUri)
      saveProjectSync(syncRes.project, workspaceTreeUri = workspaceTreeUri)
      refreshProjectList()
      syncRes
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
      val dupName = "${existing.name} Copy"
      val dupFolder = allocateUniqueFolderName(dupName)
      val extDir = File(externalProjectsRootDir, dupFolder)
      val copy =
        existing.copy(
          id = UUID.randomUUID().toString(),
          name = dupName,
          folderName = dupFolder,
          projectLocation = extDir.absolutePath,
          createdAt = now,
          updatedAt = now,
        )
      saveProjectSync(copy)
      refreshProjectList()
      copy
    }

  suspend fun deleteProject(projectId: String, workspaceTreeUri: String? = null) =
    withContext(Dispatchers.IO) {
      val dir = resolveProjectDir(projectId)
      val folderName =
        dir?.let { File(it, METADATA_FILE) }
          ?.takeIf { it.exists() }
          ?.let { runCatching { JSONObject(it.readText()).optString("folderName", "") }.getOrNull() }
          .orEmpty()
      dir?.deleteRecursively()
      if (folderName.isNotBlank()) {
        File(externalProjectsRootDir, folderName).deleteRecursively()
        if (!workspaceTreeUri.isNullOrBlank()) {
          SafStorageSyncHelper.deleteProjectTreeFolder(context, workspaceTreeUri, folderName)
        }
      }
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

  suspend fun importProjectFromZip(
    projectName: String,
    inputStream: InputStream,
  ): Result<AndroidProject> =
    importProjectFromZipWithProgress(
      projectName = projectName,
      inputStream = inputStream,
      estimatedTotalBytes = -1L,
      workspaceTreeUri = null,
      backfillMissingScaffold = false,
      onProgress = {},
    )

  suspend fun importProjectFromZipWithProgress(
    projectName: String,
    inputStream: InputStream,
    estimatedTotalBytes: Long = -1L,
    workspaceTreeUri: String? = null,
    backfillMissingScaffold: Boolean = true,
    onProgress: (UploadProgressUpdate) -> Unit,
  ): Result<AndroidProject> =
    withContext(Dispatchers.IO) {
      try {
        var processedBytes = 0L
        var extractedCount = 0
        val importedFiles =
          parseZipStream(
            inputStream = inputStream,
            onEntryProcessed = { path, entryBytes ->
              extractedCount++
              processedBytes += entryBytes
              val estRatio =
                if (estimatedTotalBytes > 0L) {
                  (processedBytes.toFloat() / (estimatedTotalBytes * 2f).coerceAtLeast(1f)).coerceIn(0.05f, 0.65f)
                } else {
                  (0.08f + (extractedCount.coerceAtMost(40) / 40f) * 0.55f).coerceIn(0.08f, 0.65f)
                }
              onProgress(
                UploadProgressUpdate(
                  progress = estRatio,
                  processedFiles = extractedCount,
                  totalFiles = extractedCount,
                  processedBytes = processedBytes,
                  totalBytes = estimatedTotalBytes.coerceAtLeast(processedBytes),
                  currentFileName = path,
                  stageLabel = "Reading archive: $path",
                ),
              )
            },
          )
        if (importedFiles.isEmpty()) {
          return@withContext Result.failure(
            IllegalArgumentException("No supported Android project or source files found in archive."),
          )
        }
        finalizeSmartUploadedProject(
          fallbackName = projectName,
          rawFiles = importedFiles,
          totalBytes = processedBytes,
          workspaceTreeUri = workspaceTreeUri,
          backfillMissingScaffold = backfillMissingScaffold,
          onProgress = onProgress,
        )
      } catch (e: Exception) {
        Result.failure(e)
      }
    }

  suspend fun importProjectFromSafFolder(
    treeUri: Uri,
    folderDisplayName: String,
    workspaceTreeUri: String? = null,
    onProgress: (UploadProgressUpdate) -> Unit,
  ): Result<AndroidProject> =
    withContext(Dispatchers.IO) {
      try {
        onProgress(
          UploadProgressUpdate(
            progress = 0.06f,
            processedFiles = 0,
            totalFiles = 0,
            processedBytes = 0L,
            totalBytes = 0L,
            currentFileName = folderDisplayName,
            stageLabel = "Scanning folder: $folderDisplayName",
          ),
        )
        var totalBytes = 0L
        val scanned =
          SafStorageSyncHelper.collectAllProjectFilesFromTree(
            context = context,
            treeUri = treeUri,
            isSupportedPath = { SmartProjectImporter.isSupportedImportFile(it) },
            onFileScanned = { count, bytesSum, rel ->
              totalBytes = bytesSum
              val ratio = (0.08f + (count.coerceAtMost(60) / 60f) * 0.57f).coerceIn(0.08f, 0.65f)
              onProgress(
                UploadProgressUpdate(
                  progress = ratio,
                  processedFiles = count,
                  totalFiles = count,
                  processedBytes = bytesSum,
                  totalBytes = bytesSum,
                  currentFileName = rel,
                  stageLabel = "Uploading file ($count): $rel",
                ),
              )
            },
          )
        if (scanned.isEmpty()) {
          return@withContext Result.failure(
            IllegalArgumentException("No supported Android project or source files found inside selected folder."),
          )
        }
        val rawFiles =
          scanned.map { item ->
            rawBytesToProjectFile(item.relativePath, item.bytes)
          }
        finalizeSmartUploadedProject(
          fallbackName = folderDisplayName,
          rawFiles = rawFiles,
          totalBytes = totalBytes,
          workspaceTreeUri = workspaceTreeUri,
          onProgress = onProgress,
        )
      } catch (e: Exception) {
        Result.failure(e)
      }
    }

  suspend fun importProjectFromSourceUris(
    uris: List<Uri>,
    workspaceTreeUri: String? = null,
    onProgress: (UploadProgressUpdate) -> Unit,
  ): Result<AndroidProject> =
    withContext(Dispatchers.IO) {
      try {
        if (uris.isEmpty()) {
          return@withContext Result.failure(IllegalArgumentException("No files selected."))
        }
        val resolvedItems =
          uris.mapNotNull { uri ->
            val name = SafStorageSyncHelper.resolveDisplayNameFromUri(context, uri, "")
            if (name.isBlank()) null
            else Triple(uri, name, SafStorageSyncHelper.resolveFileSizeFromUri(context, uri).coerceAtLeast(0L))
          }
        val totalEstimatedBytes = resolvedItems.sumOf { it.third }.coerceAtLeast(1L)
        val rawFiles = mutableListOf<ProjectFile>()
        var processedBytes = 0L

        resolvedItems.forEachIndexed { idx, (uri, fileName, _) ->
          val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
          if (bytes != null && bytes.size <= 4 * 1024 * 1024 && SmartProjectImporter.isSupportedImportFile(fileName)) {
            rawFiles.add(rawBytesToProjectFile(fileName, bytes))
            processedBytes += bytes.size.toLong()
          }
          val fileRatio = (idx + 1).toFloat() / resolvedItems.size.coerceAtLeast(1)
          onProgress(
            UploadProgressUpdate(
              progress = (0.08f + fileRatio * 0.57f).coerceIn(0.08f, 0.65f),
              processedFiles = idx + 1,
              totalFiles = resolvedItems.size,
              processedBytes = processedBytes,
              totalBytes = totalEstimatedBytes.coerceAtLeast(processedBytes),
              currentFileName = fileName,
              stageLabel = "Reading source (${idx + 1}/${resolvedItems.size}): $fileName",
            ),
          )
        }

        if (rawFiles.isEmpty()) {
          return@withContext Result.failure(
            IllegalArgumentException("Selected files are not supported Android source/resource formats (.java, .kt, .xml, .json, .gradle)."),
          )
        }

        val fallbackTitle =
          if (rawFiles.size == 1) {
            rawFiles.first().fileName.substringBeforeLast('.')
          } else {
            rawFiles.firstOrNull { it.fileName.startsWith("MainActivity.") }
              ?.fileName?.substringBeforeLast('.')
              ?: "UploadedSourceApp"
          }

        finalizeSmartUploadedProject(
          fallbackName = fallbackTitle,
          rawFiles = rawFiles,
          totalBytes = processedBytes,
          workspaceTreeUri = workspaceTreeUri,
          onProgress = onProgress,
        )
      } catch (e: Exception) {
        Result.failure(e)
      }
    }

  private suspend fun finalizeSmartUploadedProject(
    fallbackName: String,
    rawFiles: List<ProjectFile>,
    totalBytes: Long,
    workspaceTreeUri: String?,
    backfillMissingScaffold: Boolean = true,
    onProgress: (UploadProgressUpdate) -> Unit,
  ): Result<AndroidProject> {
    onProgress(
      UploadProgressUpdate(
        progress = 0.72f,
        processedFiles = rawFiles.size,
        totalFiles = rawFiles.size,
        processedBytes = totalBytes,
        totalBytes = totalBytes,
        currentFileName = fallbackName,
        stageLabel = "Analyzing code, package, SDK & Android structure...",
      ),
    )

    val project =
      if (backfillMissingScaffold) {
        SmartProjectImporter.buildSmartProject(
          fallbackName = fallbackName,
          rawFiles = rawFiles,
          externalProjectsRootDir = externalProjectsRootDir,
          allocateFolderName = { name -> allocateUniqueFolderName(name) },
        )
      } else {
        val normalized = SmartProjectImporter.stripCommonWrapperFolder(rawFiles)
        val meta = SmartProjectImporter.detectProjectMetadata(normalized, fallbackName)
        val now = System.currentTimeMillis()
        val folderName = allocateUniqueFolderName(fallbackName)
        val extDir = File(externalProjectsRootDir, folderName)
        AndroidProject(
          id = UUID.randomUUID().toString(),
          name = fallbackName.trim().ifBlank { meta.appName },
          packageName = meta.packageName,
          applicationId = meta.applicationId,
          projectLocation = extDir.absolutePath,
          folderName = folderName,
          mode = meta.mode,
          programmingLanguage = meta.language,
          minSdk = meta.minSdk,
          compileSdk = meta.compileSdk,
          targetSdk = meta.targetSdk,
          createdAt = now,
          updatedAt = now,
          files = normalized.sortedBy { it.relativePath },
        )
      }

    onProgress(
      UploadProgressUpdate(
        progress = 0.86f,
        processedFiles = project.files.size,
        totalFiles = project.files.size,
        processedBytes = totalBytes,
        totalBytes = totalBytes,
        currentFileName = project.name,
        stageLabel = "Saving ${project.files.size} project files to workspace...",
      ),
    )

    saveProjectSync(project, workspaceTreeUri = workspaceTreeUri)
    refreshProjectList()

    onProgress(
      UploadProgressUpdate(
        progress = 1f,
        processedFiles = project.files.size,
        totalFiles = project.files.size,
        processedBytes = totalBytes,
        totalBytes = totalBytes,
        currentFileName = project.name,
        stageLabel = "Completed: ${project.name} added to Projects",
      ),
    )
    return Result.success(project)
  }

  suspend fun addGsonDependencyToProject(
    projectId: String,
    includeRetrofitConverter: Boolean = false,
    workspaceTreeUri: String? = null,
  ): Result<Pair<AndroidProject, Boolean>> =
    withContext(Dispatchers.IO) {
      val project = openProject(projectId, workspaceTreeUri = workspaceTreeUri)
        ?: return@withContext Result.failure(IllegalArgumentException("Project not found."))
      val (updated, added) = SmartProjectImporter.injectGsonDependency(project, includeRetrofitConverter)
      if (added) {
        saveProjectSync(updated, workspaceTreeUri = workspaceTreeUri)
        refreshProjectList()
      }
      Result.success(updated to added)
    }

  suspend fun addJsonFileToProject(
    projectId: String,
    fileName: String,
    jsonContent: String,
    placeInAssets: Boolean = true,
    workspaceTreeUri: String? = null,
  ): Result<AndroidProject> =
    withContext(Dispatchers.IO) {
      val project = openProject(projectId, workspaceTreeUri = workspaceTreeUri)
        ?: return@withContext Result.failure(IllegalArgumentException("Project not found."))
      val updated = SmartProjectImporter.addOrReplaceJsonFile(project, fileName, jsonContent, placeInAssets)
      saveProjectSync(updated, workspaceTreeUri = workspaceTreeUri)
      refreshProjectList()
      Result.success(updated)
    }

  private fun rawBytesToProjectFile(
    relativePath: String,
    bytes: ByteArray,
  ): ProjectFile {
    val lang = FileLanguage.fromPath(relativePath)
    return if (lang.isBinaryDefault) {
      ProjectFile(
        relativePath = relativePath,
        content = "[Binary Asset: ${bytes.size} bytes]",
        isAutoManaged = false,
        isBinary = true,
        base64Content = Base64.encodeToString(bytes, Base64.NO_WRAP),
      )
    } else {
      ProjectFile(
        relativePath = relativePath,
        content = bytes.toString(Charsets.UTF_8),
        isAutoManaged = false,
      )
    }
  }

  private fun parseZipStream(
    inputStream: InputStream,
    onEntryProcessed: (String, Long) -> Unit = { _, _ -> },
  ): List<ProjectFile> {
    val importedFiles = mutableListOf<ProjectFile>()
    ZipInputStream(inputStream.buffered()).use { zis ->
      var entry = zis.nextEntry
      while (entry != null) {
        if (!entry.isDirectory) {
          val rawName = entry.name.replace('\\', '/').trimStart('/')
          val inGenerated =
            rawName.startsWith("build/") ||
              rawName.contains("/build/") ||
              rawName.startsWith(".gradle/") ||
              rawName.startsWith(".git/") ||
              rawName.startsWith("__MACOSX/")
          if (rawName.isNotBlank() && !inGenerated && !rawName.contains("..") && !rawName.contains('\u0000')) {
            if (SmartProjectImporter.isSupportedImportFile(rawName)) {
              val bytes = zis.readBytes()
              if (bytes.size <= 4 * 1024 * 1024) {
                importedFiles.add(rawBytesToProjectFile(rawName, bytes))
                onEntryProcessed(rawName, bytes.size.toLong())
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

  private fun saveProjectSync(project: AndroidProject, workspaceTreeUri: String? = null) {
    val dir = File(projectsRootDir, project.id).apply { mkdirs() }
    val folderName = project.folderName.ifBlank { allocateUniqueFolderName(project.name, excludeId = project.id) }
    val extFilesDir = File(externalProjectsRootDir, folderName)
    val effectiveLocation = project.projectLocation.ifBlank { extFilesDir.absolutePath }

    writeFilesToDirectory(File(dir, FILES_SUBDIR), project.files, project.updatedAt)
    writeFilesToDirectory(extFilesDir, project.files, project.updatedAt)

    if (!workspaceTreeUri.isNullOrBlank()) {
      SafStorageSyncHelper.writeProjectToTreeFolder(context, workspaceTreeUri, folderName, project.files)
    }

    val metaJson =
      JSONObject().apply {
        put("id", project.id)
        put("name", project.name)
        put("packageName", project.packageName)
        put("applicationId", project.applicationId)
        put("projectLocation", effectiveLocation)
        put("folderName", folderName)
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

  private fun writeFilesToDirectory(
    targetRoot: File,
    files: List<ProjectFile>,
    timestampMs: Long,
  ) {
    val expectedPaths = files.map { it.relativePath.replace('\\', '/').trimStart('/') }.toSet()
    if (targetRoot.exists()) {
      targetRoot
        .walkBottomUp()
        .filter { it.isFile }
        .forEach { existing ->
          val rel = existing.relativeTo(targetRoot).invariantSeparatorsPath
          if (rel !in expectedPaths) existing.delete()
        }
    }
    targetRoot.mkdirs()
    val canonicalRoot = targetRoot.canonicalPath + File.separator
    for (file in files) {
      val cleanRel = file.relativePath.replace('\\', '/').trimStart('/')
      if (cleanRel.isBlank() || cleanRel.contains("..")) continue
      val outFile = File(targetRoot, cleanRel)
      if (!outFile.canonicalPath.startsWith(canonicalRoot)) continue
      outFile.parentFile?.mkdirs()
      val targetBytes =
        if (file.isBinary && file.base64Content.isNotBlank()) {
          Base64.decode(file.base64Content, Base64.NO_WRAP)
        } else {
          file.content.toByteArray(Charsets.UTF_8)
        }
      val needsWrite = !outFile.exists() || outFile.length().toInt() != targetBytes.size || !outFile.readBytes().contentEquals(targetBytes)
      if (needsWrite) {
        outFile.writeBytes(targetBytes)
        outFile.setLastModified(timestampMs.coerceAtLeast(1L))
      }
    }
  }

  private fun syncExternalChangesIntoProjectSync(
    project: AndroidProject,
    workspaceTreeUri: String?,
  ): ProjectSyncResult {
    val folderName = project.folderName.ifBlank { sanitizeFolderName(project.name) }
    val extDir = File(externalProjectsRootDir, folderName)
    val fileMap = project.files.associateBy { it.relativePath }.toMutableMap()
    var updatedCount = 0
    var addedCount = 0

    // 1. Check dedicated app-external folder in phone storage (Android/data/<pkg>/files/NebulaProjects/<folderName>)
    if (extDir.exists() && extDir.isDirectory) {
      val canonicalRoot = extDir.canonicalPath + File.separator
      val externalFiles =
        extDir.walkTopDown().filter { it.isFile }.toList()
      for (f in externalFiles) {
        if (!f.canonicalPath.startsWith(canonicalRoot)) continue
        val rel = f.relativeTo(extDir).invariantSeparatorsPath
        if (rel.isBlank() || rel.contains("..") || rel.startsWith("build/") || rel.startsWith(".gradle/") || !isSupportedImportFile(rel)) {
          continue
        }
        val existing = fileMap[rel]
        val modifiedExternally = f.lastModified() > project.updatedAt + 500L
        if (existing == null || modifiedExternally) {
          val converted = externalBytesToProjectFile(rel, f.readBytes(), project.mode)
          val differs = existing == null || existing.content != converted.content || existing.base64Content != converted.base64Content
          if (differs) {
            fileMap[rel] = converted
            if (existing == null) addedCount++ else updatedCount++
          }
        }
      }
    }

    // 2. Also check optional user-picked shared phone storage SAF tree if configured
    if (!workspaceTreeUri.isNullOrBlank()) {
      val safModified =
        SafStorageSyncHelper.readModifiedFilesFromTreeFolder(
          context = context,
          treeUriString = workspaceTreeUri,
          folderName = folderName,
          sinceTimestampMs = project.updatedAt + 500L,
        )
      for (item in safModified) {
        if (!isSupportedImportFile(item.relativePath)) continue
        val existing = fileMap[item.relativePath]
        val converted = externalBytesToProjectFile(item.relativePath, item.bytes, project.mode)
        val differs = existing == null || existing.content != converted.content || existing.base64Content != converted.base64Content
        if (differs) {
          fileMap[item.relativePath] = converted
          if (existing == null) addedCount++ else updatedCount++
        }
      }
    }

    val updatedProject =
      if (updatedCount + addedCount > 0) {
        project.copy(
          folderName = folderName,
          projectLocation = project.projectLocation.ifBlank { extDir.absolutePath },
          files = fileMap.values.sortedBy { it.relativePath },
          updatedAt = System.currentTimeMillis(),
        )
      } else {
        project.copy(
          folderName = folderName,
          projectLocation = project.projectLocation.ifBlank { extDir.absolutePath },
        )
      }
    return ProjectSyncResult(updatedProject, updatedCount = updatedCount, addedCount = addedCount)
  }

  private fun externalBytesToProjectFile(
    relativePath: String,
    bytes: ByteArray,
    mode: ProjectMode,
  ): ProjectFile {
    val lang = FileLanguage.fromPath(relativePath)
    return if (lang.isBinaryDefault) {
      ProjectFile(
        relativePath = relativePath,
        content = "[Binary Asset: ${bytes.size} bytes]",
        isAutoManaged = false,
        isBinary = true,
        base64Content = Base64.encodeToString(bytes, Base64.NO_WRAP),
      )
    } else {
      ProjectFile(
        relativePath = relativePath,
        content = bytes.toString(Charsets.UTF_8),
        isAutoManaged =
          mode == ProjectMode.SINGLE_JAVA &&
            !relativePath.endsWith("MainActivity.java") &&
            !relativePath.endsWith("MainActivity.kt"),
      )
    }
  }

  fun sanitizeFolderName(rawName: String): String =
    rawName
      .trim()
      .replace(Regex("[^A-Za-z0-9._-]+"), "_")
      .trim('_', '.')
      .ifBlank { "NebulaProject" }
      .take(48)

  private fun allocateUniqueFolderName(projectName: String, excludeId: String? = null): String {
    val base = sanitizeFolderName(projectName)
    val existingFolders =
      projectsRootDir
        .listFiles()
        ?.filter { it.isDirectory && it.name != excludeId && File(it, METADATA_FILE).exists() }
        ?.mapNotNull { dir ->
          runCatching { JSONObject(File(dir, METADATA_FILE).readText()).optString("folderName", "") }.getOrNull()
        }
        ?.filter { it.isNotBlank() }
        ?.toSet()
        .orEmpty()
    if (base !in existingFolders && !File(externalProjectsRootDir, base).exists()) {
      return base
    }
    var suffix = 2
    while (true) {
      val candidate = "${base}_$suffix"
      if (candidate !in existingFolders && !File(externalProjectsRootDir, candidate).exists()) {
        return candidate
      }
      suffix++
    }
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
      val name = json.getString("name")
      val folderName = json.optString("folderName", "").ifBlank { sanitizeFolderName(name) }
      val loc = json.optString("projectLocation", "").ifBlank { File(externalProjectsRootDir, folderName).absolutePath }
      ProjectSummary(
        id = json.getString("id"),
        name = name,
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
        folderName = folderName,
        projectLocation = loc,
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

  private fun isSupportedImportFile(path: String): Boolean =
    SmartProjectImporter.isSupportedImportFile(path)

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
