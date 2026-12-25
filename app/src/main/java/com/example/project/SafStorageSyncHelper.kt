package com.example.project

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Base64

/**
 * Pure Android Framework Storage Access Framework (SAF) helper using [DocumentsContract]
 * and [ContentResolver] with zero broad storage permissions (Google Play compliant).
 * Mirrors each project's dedicated folder to user-selected shared phone storage and imports
 * external file edits back into the project.
 */
object SafStorageSyncHelper {

  data class SafExternalFile(
    val relativePath: String,
    val lastModifiedMs: Long,
    val bytes: ByteArray,
  )

  fun writeProjectToTreeFolder(
    context: Context,
    treeUriString: String,
    folderName: String,
    files: List<ProjectFile>,
  ): Boolean {
    if (treeUriString.isBlank() || folderName.isBlank()) return false
    return try {
      val treeUri = Uri.parse(treeUriString)
      val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
      val projectDirUri = ensureDirectory(context, treeUri, rootDocId, folderName) ?: return false
      val projectDirId = DocumentsContract.getDocumentId(projectDirUri)

      val dirCache = mutableMapOf("" to projectDirId)
      for (file in files) {
        val cleanRel = file.relativePath.replace('\\', '/').trimStart('/')
        if (cleanRel.isBlank() || cleanRel.contains("..")) continue
        val parentRel = cleanRel.substringBeforeLast('/', "")
        val fileName = cleanRel.substringAfterLast('/')
        val parentDocId = ensureNestedDirectory(context, treeUri, projectDirId, parentRel, dirCache) ?: continue
        val mime = guessMimeType(cleanRel, file.isBinary)
        val existingDocUri = findChildDocumentUri(context, treeUri, parentDocId, fileName)
        val bytes =
          if (file.isBinary && file.base64Content.isNotBlank()) {
            Base64.decode(file.base64Content, Base64.NO_WRAP)
          } else {
            file.content.toByteArray(Charsets.UTF_8)
          }

        val targetUri =
          existingDocUri ?: run {
            val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
            DocumentsContract.createDocument(context.contentResolver, parentUri, mime, fileName)
          } ?: continue

        context.contentResolver.openOutputStream(targetUri, "wt")?.use { out ->
          out.write(bytes)
        }
      }
      true
    } catch (_: Exception) {
      false
    }
  }

  fun readModifiedFilesFromTreeFolder(
    context: Context,
    treeUriString: String,
    folderName: String,
    sinceTimestampMs: Long,
  ): List<SafExternalFile> {
    if (treeUriString.isBlank() || folderName.isBlank()) return emptyList()
    return try {
      val treeUri = Uri.parse(treeUriString)
      val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
      val projectDirUri = findChildDocumentUri(context, treeUri, rootDocId, folderName) ?: return emptyList()
      val projectDirId = DocumentsContract.getDocumentId(projectDirUri)

      val collected = mutableListOf<SafExternalFile>()
      collectModifiedRecursive(
        context = context,
        treeUri = treeUri,
        dirDocId = projectDirId,
        prefix = "",
        sinceTimestampMs = sinceTimestampMs,
        out = collected,
      )
      collected
    } catch (_: Exception) {
      emptyList()
    }
  }

  fun deleteProjectTreeFolder(
    context: Context,
    treeUriString: String,
    folderName: String,
  ) {
    if (treeUriString.isBlank() || folderName.isBlank()) return
    runCatching {
      val treeUri = Uri.parse(treeUriString)
      val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
      val projectDirUri = findChildDocumentUri(context, treeUri, rootDocId, folderName) ?: return
      DocumentsContract.deleteDocument(context.contentResolver, projectDirUri)
    }
  }

  private fun collectModifiedRecursive(
    context: Context,
    treeUri: Uri,
    dirDocId: String,
    prefix: String,
    sinceTimestampMs: Long,
    out: MutableList<SafExternalFile>,
  ) {
    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dirDocId)
    val projection =
      arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        DocumentsContract.Document.COLUMN_SIZE,
      )
    context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
      val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
      val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
      val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
      val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
      val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
      while (cursor.moveToNext()) {
        val docId = if (idIdx >= 0) cursor.getString(idIdx) else continue
        val name = if (nameIdx >= 0) cursor.getString(nameIdx) else continue
        val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else ""
        val mod = if (modIdx >= 0) cursor.getLong(modIdx) else 0L
        val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else 0L
        val rel = if (prefix.isBlank()) name else "$prefix/$name"
        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
          if (name !in setOf(".git", "build", ".gradle")) {
            collectModifiedRecursive(context, treeUri, docId, rel, sinceTimestampMs, out)
          }
        } else if (mod > sinceTimestampMs && size <= 4L * 1024L * 1024L) {
          val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
          val bytes = context.contentResolver.openInputStream(fileUri)?.use { it.readBytes() }
          if (bytes != null) {
            out.add(SafExternalFile(relativePath = rel, lastModifiedMs = mod, bytes = bytes))
          }
        }
      }
    }
  }

  fun collectAllProjectFilesFromTree(
    context: Context,
    treeUri: Uri,
    maxFileBytes: Long = 4L * 1024L * 1024L,
    isSupportedPath: (String) -> Boolean,
    onFileScanned: (scannedCount: Int, totalBytes: Long, relativePath: String) -> Unit = { _, _, _ -> },
  ): List<SafExternalFile> {
    val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
    val collected = mutableListOf<SafExternalFile>()
    var totalBytes = 0L

    fun walkDir(dirDocId: String, prefix: String) {
      val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dirDocId)
      val projection =
        arrayOf(
          DocumentsContract.Document.COLUMN_DOCUMENT_ID,
          DocumentsContract.Document.COLUMN_DISPLAY_NAME,
          DocumentsContract.Document.COLUMN_MIME_TYPE,
          DocumentsContract.Document.COLUMN_LAST_MODIFIED,
          DocumentsContract.Document.COLUMN_SIZE,
        )
      context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
        val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
        val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
        val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
        val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
        while (cursor.moveToNext()) {
          val docId = if (idIdx >= 0) cursor.getString(idIdx) else continue
          val name = if (nameIdx >= 0) cursor.getString(nameIdx) else continue
          val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else ""
          val mod = if (modIdx >= 0) cursor.getLong(modIdx) else 0L
          val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else 0L
          val rel = if (prefix.isBlank()) name else "$prefix/$name"
          if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
            if (name !in setOf(".git", "build", ".gradle", ".idea", "captures")) {
              walkDir(docId, rel)
            }
          } else if (size in 0L..maxFileBytes && isSupportedPath(rel)) {
            val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            val bytes = context.contentResolver.openInputStream(fileUri)?.use { it.readBytes() }
            if (bytes != null) {
              collected.add(SafExternalFile(relativePath = rel, lastModifiedMs = mod, bytes = bytes))
              totalBytes += bytes.size.toLong()
              onFileScanned(collected.size, totalBytes, rel)
            }
          }
        }
      }
    }

    walkDir(rootDocId, "")
    return collected
  }

  fun resolveDisplayNameFromUri(
    context: Context,
    uri: Uri,
    fallback: String = "uploaded_file",
  ): String {
    runCatching {
      context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (idx >= 0 && c.moveToFirst()) {
          val name = c.getString(idx)?.trim()
          if (!name.isNullOrBlank()) return name
        }
      }
    }
    return uri.lastPathSegment
      ?.substringAfterLast(':')
      ?.substringAfterLast('/')
      ?.takeIf { it.isNotBlank() }
      ?: fallback
  }

  fun resolveFileSizeFromUri(context: Context, uri: Uri): Long {
    runCatching {
      context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
        val idx = c.getColumnIndex(OpenableColumns.SIZE)
        if (idx >= 0 && c.moveToFirst() && !c.isNull(idx)) {
          val size = c.getLong(idx)
          if (size > 0L) return size
        }
      }
    }
    return -1L
  }

  private fun ensureNestedDirectory(
    context: Context,
    treeUri: Uri,
    rootDocId: String,
    relativeDir: String,
    cache: MutableMap<String, String>,
  ): String? {
    if (relativeDir.isBlank()) return rootDocId
    cache[relativeDir]?.let { return it }
    var currentRel = ""
    var currentDocId = rootDocId
    for (segment in relativeDir.split('/')) {
      if (segment.isBlank()) continue
      currentRel = if (currentRel.isEmpty()) segment else "$currentRel/$segment"
      val cached = cache[currentRel]
      if (cached != null) {
        currentDocId = cached
      } else {
        val dirUri = ensureDirectory(context, treeUri, currentDocId, segment) ?: return null
        currentDocId = DocumentsContract.getDocumentId(dirUri)
        cache[currentRel] = currentDocId
      }
    }
    return currentDocId
  }

  private fun ensureDirectory(
    context: Context,
    treeUri: Uri,
    parentDocId: String,
    name: String,
  ): Uri? {
    findChildDocumentUri(context, treeUri, parentDocId, name)?.let { return it }
    val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
    return DocumentsContract.createDocument(
      context.contentResolver,
      parentUri,
      DocumentsContract.Document.MIME_TYPE_DIR,
      name,
    )
  }

  private fun findChildDocumentUri(
    context: Context,
    treeUri: Uri,
    parentDocId: String,
    displayName: String,
  ): Uri? {
    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
    val projection =
      arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
      )
    context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
      val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
      val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
      while (cursor.moveToNext()) {
        val name = if (nameIdx >= 0) cursor.getString(nameIdx) else continue
        if (name == displayName && idIdx >= 0) {
          val docId = cursor.getString(idIdx)
          return DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        }
      }
    }
    return null
  }

  private fun guessMimeType(path: String, isBinary: Boolean): String {
    val lower = path.lowercase()
    return when {
      lower.endsWith(".png") -> "image/png"
      lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> "image/jpeg"
      lower.endsWith(".webp") -> "image/webp"
      lower.endsWith(".xml") -> "text/xml"
      lower.endsWith(".json") -> "application/json"
      isBinary -> "application/octet-stream"
      else -> "text/plain"
    }
  }
}
