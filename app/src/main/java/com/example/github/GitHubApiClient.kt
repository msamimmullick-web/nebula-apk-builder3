package com.example.github

import android.util.Base64
import com.example.network.NetworkHealthHelper
import com.example.project.ProjectFile
import com.example.security.GitHubConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.ConnectException
import java.net.UnknownHostException
import java.util.zip.ZipInputStream

sealed class GitHubValidationResult {
  data class Valid(val detail: String) : GitHubValidationResult()
  data class Invalid(val reason: String, val httpCode: Int? = null) : GitHubValidationResult()
}

class GitHubApiClient(
  private val httpClient: OkHttpClient =
    NetworkHealthHelper.buildResilientOkHttpClient(
      connectTimeoutSeconds = 25L,
      readTimeoutSeconds = 60L,
      writeTimeoutSeconds = 60L,
      callTimeoutSeconds = 120L,
    ),
  private val apiBaseUrl: String = "https://api.github.com",
) {

  suspend fun testTokenConnection(token: String): GitHubValidationResult =
    withContext(Dispatchers.IO) {
      if (token.isBlank()) return@withContext GitHubValidationResult.Invalid("Access token is required.")
      executeGet("$apiBaseUrl/user", token) { _, body ->
        val json = JSONObject(body)
        val login = json.optString("login", "authenticated")
        GitHubValidationResult.Valid("Connected as @$login")
      }
    }

  suspend fun listUserRepositories(token: String): Result<List<GitHubRepoSummary>> =
    withContext(Dispatchers.IO) {
      if (token.isBlank()) return@withContext Result.failure(IllegalArgumentException("Token required"))
      try {
        val req =
          buildAuthorizedRequest("$apiBaseUrl/user/repos?sort=updated&per_page=30", token)
            .get()
            .build()
        NetworkHealthHelper.executeWithTransientRetry(httpClient, req).use { resp ->
          val body = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) {
            return@withContext Result.failure(IllegalStateException(parseGitHubError(body, resp.code)))
          }
          val arr = JSONArray(body)
          val repos =
            buildList {
              for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val full = obj.optString("full_name", "")
                val owner = obj.optJSONObject("owner")?.optString("login", full.substringBefore('/')) ?: ""
                val name = obj.optString("name", full.substringAfter('/'))
                add(
                  GitHubRepoSummary(
                    fullName = full,
                    owner = owner,
                    name = name,
                    defaultBranch = obj.optString("default_branch", "main"),
                    isPrivate = obj.optBoolean("private", false),
                    htmlUrl = obj.optString("html_url", "https://github.com/$full"),
                  ),
                )
              }
            }
          Result.success(repos)
        }
      } catch (e: Exception) {
        Result.failure(IllegalStateException(NetworkHealthHelper.formatReadableNetworkError(e, "GitHub")))
      }
    }

  suspend fun createRepository(
    token: String,
    repoName: String,
    isPrivate: Boolean = true,
    description: String = "Android project created with Nebula IDE 2.0",
  ): Result<GitHubRepoSummary> =
    withContext(Dispatchers.IO) {
      val cleanName = repoName.trim().replace(Regex("[^a-zA-Z0-9._-]"), "-")
      if (cleanName.isBlank()) {
        return@withContext Result.failure(IllegalArgumentException("Repository name is required."))
      }
      val payload =
        JSONObject().apply {
          put("name", cleanName)
          put("private", isPrivate)
          put("description", description)
          put("auto_init", true)
        }
      postJson("$apiBaseUrl/user/repos", token, payload).map { obj ->
        val full = obj.optString("full_name", cleanName)
        val owner = obj.optJSONObject("owner")?.optString("login", full.substringBefore('/')) ?: ""
        GitHubRepoSummary(
          fullName = full,
          owner = owner,
          name = obj.optString("name", cleanName),
          defaultBranch = obj.optString("default_branch", "main"),
          isPrivate = obj.optBoolean("private", isPrivate),
          htmlUrl = obj.optString("html_url", "https://github.com/$full"),
        )
      }
    }

  suspend fun validateRepository(
    token: String,
    owner: String,
    repo: String,
    branch: String,
  ): GitHubValidationResult =
    withContext(Dispatchers.IO) {
      if (owner.isBlank() || repo.isBlank()) {
        return@withContext GitHubValidationResult.Invalid("Repository owner and name are required.")
      }
      val repoRes =
        executeGet("$apiBaseUrl/repos/$owner/$repo", token) { _, body ->
          val json = JSONObject(body)
          val perms = json.optJSONObject("permissions")
          val canPush = perms?.optBoolean("push", true) ?: true
          if (!canPush) {
            GitHubValidationResult.Invalid("Token lacks push permission for $owner/$repo.")
          } else {
            GitHubValidationResult.Valid("Repository $owner/$repo verified.")
          }
        }
      if (repoRes is GitHubValidationResult.Invalid) return@withContext repoRes

      val cleanBranch = branch.trim().ifBlank { "main" }
      executeGet("$apiBaseUrl/repos/$owner/$repo/branches/$cleanBranch", token) { _, _ ->
        GitHubValidationResult.Valid("Repository $owner/$repo (branch: $cleanBranch) verified.")
      }
    }

  suspend fun validateWorkflow(
    token: String,
    owner: String,
    repo: String,
    workflowIdentifier: String,
  ): GitHubValidationResult =
    withContext(Dispatchers.IO) {
      val cleanId = workflowIdentifier.trim()
      if (cleanId.isBlank()) {
        return@withContext GitHubValidationResult.Invalid("Workflow file name or URI is required.")
      }
      val direct =
        executeGet("$apiBaseUrl/repos/$owner/$repo/actions/workflows/$cleanId", token) { _, body ->
          val json = JSONObject(body)
          val name = json.optString("name", cleanId)
          val state = json.optString("state", "active")
          GitHubValidationResult.Valid("Workflow '$name' ($state) verified.")
        }
      if (direct is GitHubValidationResult.Valid) return@withContext direct

      executeGet("$apiBaseUrl/repos/$owner/$repo/actions/workflows", token) { _, body ->
        val arr = JSONObject(body).optJSONArray("workflows") ?: JSONArray()
        for (i in 0 until arr.length()) {
          val wf = arr.optJSONObject(i) ?: continue
          val path = wf.optString("path", "")
          val name = wf.optString("name", "")
          if (path.endsWith("/$cleanId") || path == cleanId || name.equals(cleanId, ignoreCase = true)) {
            return@executeGet GitHubValidationResult.Valid("Workflow '$name' ($path) verified.")
          }
        }
        GitHubValidationResult.Invalid(
          "Workflow '$cleanId' not found in $owner/$repo/.github/workflows.",
          404,
        )
      }
    }

  suspend fun ensureRepoAndWorkflowReady(
    token: String,
    owner: String,
    repo: String,
    branch: String,
    workflowFileName: String,
    workflowYaml: String,
    forceUpdate: Boolean = false,
  ): GitHubValidationResult =
    withContext(Dispatchers.IO) {
      if (owner.isBlank() || repo.isBlank()) {
        return@withContext GitHubValidationResult.Invalid("Repository owner and name are required.")
      }
      val repoCheck =
        executeGet("$apiBaseUrl/repos/$owner/$repo", token) { _, body ->
          val json = JSONObject(body)
          val perms = json.optJSONObject("permissions")
          val canPush = perms?.optBoolean("push", true) ?: true
          if (!canPush) {
            GitHubValidationResult.Invalid("Token lacks push permission for $owner/$repo.")
          } else {
            GitHubValidationResult.Valid("Repository accessible")
          }
        }
      if (repoCheck is GitHubValidationResult.Invalid) return@withContext repoCheck

      val cleanBranch = branch.trim().ifBlank { "main" }
      val cleanWf =
        workflowFileName.trim().substringAfterLast('/').ifBlank { "android-build.yml" }
      val wfPath = ".github/workflows/$cleanWf"

      val existingFile =
        getJson("$apiBaseUrl/repos/$owner/$repo/contents/$wfPath?ref=$cleanBranch", token)
      if (existingFile.isSuccess && !forceUpdate) {
        val rawB64 =
          existingFile.getOrNull()?.optString("content", "")
            ?.replace("\n", "")
            ?.replace("\r", "")
            ?.trim()
            .orEmpty()
        if (rawB64.isBlank()) {
          return@withContext GitHubValidationResult.Valid("Workflow '$wfPath' already configured.")
        }
        val decodedYaml =
          runCatching { String(Base64.decode(rawB64, Base64.DEFAULT), Charsets.UTF_8) }.getOrDefault("")
        val hasRequiredFeatures =
          decodedYaml.contains("Annotate Failure Locations") &&
            decodedYaml.contains("Publish APK to GitHub Release") &&
            decodedYaml.contains("project_path")
        if (hasRequiredFeatures) {
          return@withContext GitHubValidationResult.Valid("Workflow '$wfPath' already configured.")
        }
      }

      val existingSha = existingFile.getOrNull()?.optString("sha", "")?.takeIf { it.isNotBlank() }
      val branchExists =
        getJson("$apiBaseUrl/repos/$owner/$repo/branches/$cleanBranch", token).isSuccess
      val putBody =
        JSONObject().apply {
          put("message", if (existingSha != null) "Update Nebula IDE build workflow" else "Initialize Nebula IDE Android APK build workflow")
          put(
            "content",
            Base64.encodeToString(workflowYaml.toByteArray(Charsets.UTF_8), Base64.NO_WRAP),
          )
          if (branchExists) put("branch", cleanBranch)
          if (existingSha != null) put("sha", existingSha)
        }
      val putRes = putJson("$apiBaseUrl/repos/$owner/$repo/contents/$wfPath", token, putBody)
      putRes.fold(
        onSuccess = {
          GitHubValidationResult.Valid("Configured '$wfPath' on $owner/$repo ($cleanBranch).")
        },
        onFailure = { err ->
          GitHubValidationResult.Invalid(
            err.message ?: "Failed to create workflow file (ensure token has 'workflow' scope).",
          )
        },
      )
    }

  /**
   * Uploads all project files (including binary PNG icons, fonts, and raw assets) in one
   * atomic Git Data API commit while preserving the `.github/workflows/` folder.
   */
  suspend fun uploadProjectCommit(
    config: GitHubConfig,
    files: List<ProjectFile>,
    commitMessage: String,
    subPathOverride: String? = null,
  ): Result<String> =
    withContext(Dispatchers.IO) {
      try {
        val owner = config.repositoryOwner
        val repo = config.repositoryName
        val branch = config.branchName
        val token = config.personalAccessToken
        val subPathPrefix =
          subPathOverride?.trim('/') ?: extractStorageSubPath(config.storageUri, branch)

        val refJson =
          getJson("$apiBaseUrl/repos/$owner/$repo/git/ref/heads/$branch", token)
            .getOrElse { return@withContext Result.failure(it) }
        val baseCommitSha = refJson.getJSONObject("object").getString("sha")

        val commitJson =
          getJson("$apiBaseUrl/repos/$owner/$repo/git/commits/$baseCommitSha", token)
            .getOrElse { return@withContext Result.failure(it) }
        val baseTreeSha = commitJson.getJSONObject("tree").getString("sha")

        val uploadedRepoPaths = mutableSetOf<String>()
        val treeEntries = JSONArray()
        for (file in files) {
          val cleanPath = file.relativePath.trimStart('/')
          val fullRepoPath =
            if (subPathPrefix.isNotBlank()) "$subPathPrefix/$cleanPath" else cleanPath
          uploadedRepoPaths.add(fullRepoPath)
          val encodedPayload =
            if (file.isBinary && file.base64Content.isNotBlank()) {
              file.base64Content
            } else {
              Base64.encodeToString(file.content.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            }
          val blobBody =
            JSONObject().apply {
              put("content", encodedPayload)
              put("encoding", "base64")
            }
          val blobRes =
            postJson("$apiBaseUrl/repos/$owner/$repo/git/blobs", token, blobBody)
              .getOrElse { return@withContext Result.failure(it) }
          val blobSha = blobRes.getString("sha")

          treeEntries.put(
            JSONObject().apply {
              put("path", fullRepoPath)
              put("mode", "100644")
              put("type", "blob")
              put("sha", blobSha)
            },
          )
        }

        // Remove stale files from previous builds inside an isolated project subfolder
        if (subPathPrefix.isNotBlank()) {
          val existingTree =
            getJson("$apiBaseUrl/repos/$owner/$repo/git/trees/$baseTreeSha?recursive=1", token)
              .getOrNull()
          val existingEntries = existingTree?.optJSONArray("tree")
          if (existingEntries != null) {
            val folderPrefix = "$subPathPrefix/"
            for (i in 0 until existingEntries.length()) {
              val item = existingEntries.optJSONObject(i) ?: continue
              if (item.optString("type") == "blob") {
                val p = item.optString("path", "")
                if (p.startsWith(folderPrefix) && p !in uploadedRepoPaths) {
                  treeEntries.put(
                    JSONObject().apply {
                      put("path", p)
                      put("mode", "100644")
                      put("type", "blob")
                      put("sha", JSONObject.NULL)
                    },
                  )
                }
              }
            }
          }
        }

        val treeBody =
          JSONObject().apply {
            put("base_tree", baseTreeSha)
            put("tree", treeEntries)
          }
        val newTreeRes =
          postJson("$apiBaseUrl/repos/$owner/$repo/git/trees", token, treeBody)
            .getOrElse { return@withContext Result.failure(it) }
        val newTreeSha = newTreeRes.getString("sha")

        val newCommitBody =
          JSONObject().apply {
            put("message", commitMessage)
            put("tree", newTreeSha)
            put("parents", JSONArray().put(baseCommitSha))
          }
        val newCommitRes =
          postJson("$apiBaseUrl/repos/$owner/$repo/git/commits", token, newCommitBody)
            .getOrElse { return@withContext Result.failure(it) }
        val newCommitSha = newCommitRes.getString("sha")

        val updateRefBody =
          JSONObject().apply {
            put("sha", newCommitSha)
            put("force", false)
          }
        patchJson("$apiBaseUrl/repos/$owner/$repo/git/refs/heads/$branch", token, updateRefBody)
          .getOrElse { return@withContext Result.failure(it) }

        Result.success(newCommitSha)
      } catch (e: Exception) {
        Result.failure(e)
      }
    }

  suspend fun triggerWorkflowDispatch(
    config: GitHubConfig,
    projectName: String,
    compileSdk: Int = 36,
    buildType: String = "debug",
    projectPathOverride: String? = null,
  ): Result<Unit> =
    withContext(Dispatchers.IO) {
      val owner = config.repositoryOwner
      val repo = config.repositoryName
      val workflowId = config.workflowIdentifier
      val subPath =
        projectPathOverride?.trim('/')?.ifBlank { "." }
          ?: extractStorageSubPath(config.storageUri, config.branchName).ifBlank { "." }
      val url = "$apiBaseUrl/repos/$owner/$repo/actions/workflows/$workflowId/dispatches"

      val withV2Inputs =
        JSONObject().apply {
          put("ref", config.branchName)
          put(
            "inputs",
            JSONObject().apply {
              put("project_name", projectName)
              put("project_path", subPath)
              put("compile_sdk", compileSdk.toString())
              put("build_type", buildType.lowercase())
            },
          )
        }
      val v2Try = postEmpty(url, config.personalAccessToken, withV2Inputs)
      if (v2Try.isSuccess) return@withContext Result.success(Unit)

      val v1Inputs =
        JSONObject().apply {
          put("ref", config.branchName)
          put(
            "inputs",
            JSONObject().apply {
              put("project_name", projectName)
              put("project_path", subPath)
            },
          )
        }
      val v1Try = postEmpty(url, config.personalAccessToken, v1Inputs)
      if (v1Try.isSuccess) return@withContext Result.success(Unit)

      val minimalBody = JSONObject().put("ref", config.branchName)
      postEmpty(url, config.personalAccessToken, minimalBody)
    }

  suspend fun findLatestWorkflowRun(
    config: GitHubConfig,
    afterEpochMs: Long,
  ): Result<GitHubRunSnapshot?> =
    withContext(Dispatchers.IO) {
      val owner = config.repositoryOwner
      val repo = config.repositoryName
      val workflowId = config.workflowIdentifier
      val url =
        "$apiBaseUrl/repos/$owner/$repo/actions/workflows/$workflowId/runs?branch=${config.branchName}&per_page=5"
      val json =
        getJson(url, config.personalAccessToken)
          .getOrElse { return@withContext Result.failure(it) }
      val runs = json.optJSONArray("workflow_runs") ?: JSONArray()
      for (i in 0 until runs.length()) {
        val r = runs.optJSONObject(i) ?: continue
        val createdAt = parseIsoTimestamp(r.optString("created_at", ""))
        if (createdAt == 0L || createdAt >= afterEpochMs - 15_000L) {
          val runId = r.getLong("id")
          return@withContext getWorkflowRunDetails(config, runId).map { it }
        }
      }
      Result.success(null)
    }

  suspend fun getWorkflowRunDetails(
    config: GitHubConfig,
    runId: Long,
  ): Result<GitHubRunSnapshot> =
    withContext(Dispatchers.IO) {
      val owner = config.repositoryOwner
      val repo = config.repositoryName
      val runJson =
        getJson("$apiBaseUrl/repos/$owner/$repo/actions/runs/$runId", config.personalAccessToken)
          .getOrElse { return@withContext Result.failure(it) }
      val jobsJson =
        getJson(
          "$apiBaseUrl/repos/$owner/$repo/actions/runs/$runId/jobs",
          config.personalAccessToken,
        )
          .getOrNull()

      val steps = mutableListOf<GitHubWorkflowStep>()
      val jobsArr = jobsJson?.optJSONArray("jobs") ?: JSONArray()
      for (j in 0 until jobsArr.length()) {
        val stepsArr = jobsArr.optJSONObject(j)?.optJSONArray("steps") ?: JSONArray()
        for (s in 0 until stepsArr.length()) {
          val st = stepsArr.optJSONObject(s) ?: continue
          steps.add(
            GitHubWorkflowStep(
              name = st.optString("name", ""),
              status = st.optString("status", ""),
              conclusion = st.optString("conclusion", ""),
              number = st.optInt("number", s + 1),
            ),
          )
        }
      }

      Result.success(
        GitHubRunSnapshot(
          runId = runId,
          status = runJson.optString("status", "queued"),
          conclusion = runJson.optString("conclusion", ""),
          htmlUrl = runJson.optString("html_url", ""),
          steps = steps,
          createdAtIso = runJson.optString("created_at", ""),
          updatedAtIso = runJson.optString("updated_at", ""),
        ),
      )
    }

  suspend fun fetchRunArtifacts(
    config: GitHubConfig,
    runId: Long,
    webRunUrl: String,
  ): Result<List<GitHubArtifactInfo>> =
    withContext(Dispatchers.IO) {
      val owner = config.repositoryOwner
      val repo = config.repositoryName
      val json =
        getJson(
          "$apiBaseUrl/repos/$owner/$repo/actions/runs/$runId/artifacts",
          config.personalAccessToken,
        )
          .getOrElse { return@withContext Result.failure(it) }
      val arr = json.optJSONArray("artifacts") ?: JSONArray()
      val list = buildList {
        for (i in 0 until arr.length()) {
          val obj = arr.optJSONObject(i) ?: continue
          add(
            GitHubArtifactInfo(
              artifactId = obj.getLong("id"),
              name = obj.optString("name", "app-debug-apk"),
              sizeInBytes = obj.optLong("size_in_bytes", 0L),
              expired = obj.optBoolean("expired", false),
              webRunUrl = webRunUrl,
            ),
          )
        }
      }
      Result.success(list)
    }

  suspend fun downloadAndExtractApkArtifact(
    config: GitHubConfig,
    artifactId: Long,
    outputDir: File,
    preferredFileName: String,
    onProgress: (Float) -> Unit = {},
  ): Result<File> =
    withContext(Dispatchers.IO) {
      val owner = config.repositoryOwner
      val repo = config.repositoryName
      val url = "$apiBaseUrl/repos/$owner/$repo/actions/artifacts/$artifactId/zip"
      try {
        val request = buildAuthorizedRequest(url, config.personalAccessToken).get().build()
        NetworkHealthHelper.executeWithTransientRetry(httpClient, request).use { response ->
          if (!response.isSuccessful) {
            return@withContext Result.failure(
              IllegalStateException("Artifact download failed with HTTP ${response.code}"),
            )
          }
          val body =
            response.body
              ?: return@withContext Result.failure(IllegalStateException("Empty artifact payload."))
          val totalBytes = body.contentLength()
          val zipBytes =
            body.byteStream().use { inp ->
              val buffer = ByteArray(16 * 1024)
              val out = java.io.ByteArrayOutputStream()
              var downloaded = 0L
              while (true) {
                val read = inp.read(buffer)
                if (read == -1) break
                out.write(buffer, 0, read)
                downloaded += read
                if (totalBytes > 0) {
                  onProgress((downloaded.toFloat() / totalBytes).coerceIn(0f, 0.95f))
                }
              }
              out.toByteArray()
            }
          outputDir.mkdirs()

          ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
              if (!entry.isDirectory && entry.name.endsWith(".apk", ignoreCase = true)) {
                val safeName =
                  entry.name.substringAfterLast('/').ifBlank { preferredFileName }
                    .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val outFile = File(outputDir, safeName)
                FileOutputStream(outFile).use { fos -> zis.copyTo(fos) }
                onProgress(1f)
                return@withContext Result.success(outFile)
              }
              zis.closeEntry()
              entry = zis.nextEntry
            }
          }

          val fallback = File(outputDir, "$preferredFileName.zip")
          fallback.writeBytes(zipBytes)
          onProgress(1f)
          Result.success(fallback)
        }
      } catch (e: Exception) {
        Result.failure(IllegalStateException(NetworkHealthHelper.formatReadableNetworkError(e, "GitHub")))
      }
    }

  suspend fun fetchRunLogs(config: GitHubConfig, runId: Long): Result<String> =
    withContext(Dispatchers.IO) {
      val owner = config.repositoryOwner
      val repo = config.repositoryName
      val url = "$apiBaseUrl/repos/$owner/$repo/actions/runs/$runId/logs"
      try {
        val request = buildAuthorizedRequest(url, config.personalAccessToken).get().build()
        NetworkHealthHelper.executeWithTransientRetry(httpClient, request).use { response ->
          if (!response.isSuccessful) {
            return@withContext Result.failure(
              IllegalStateException("Failed fetching logs (HTTP ${response.code})"),
            )
          }
          val zipBytes = response.body?.bytes() ?: return@withContext Result.success("")
          val sb = StringBuilder()
          ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
              if (!entry.isDirectory && entry.name.endsWith(".txt")) {
                val text = zis.readBytes().toString(Charsets.UTF_8)
                sb.append("=== ").append(entry.name).append(" ===\n")
                sb.append(text).append('\n')
              }
              zis.closeEntry()
              entry = zis.nextEntry
            }
          }
          Result.success(sb.toString())
        }
      } catch (e: Exception) {
        Result.failure(IllegalStateException(NetworkHealthHelper.formatReadableNetworkError(e, "GitHub")))
      }
    }

  private fun executeGet(
    url: String,
    token: String,
    onSuccess: (Int, String) -> GitHubValidationResult,
  ): GitHubValidationResult {
    return try {
      val req = buildAuthorizedRequest(url, token).get().build()
      NetworkHealthHelper.executeWithTransientRetry(httpClient, req).use { resp ->
        val body = resp.body?.string().orEmpty()
        if (resp.isSuccessful) {
          onSuccess(resp.code, body)
        } else {
          GitHubValidationResult.Invalid(parseGitHubError(body, resp.code), resp.code)
        }
      }
    } catch (e: Exception) {
      GitHubValidationResult.Invalid(NetworkHealthHelper.formatReadableNetworkError(e, "GitHub"))
    }
  }

  private fun executeMutationWithPreConnectRetry(req: Request): okhttp3.Response {
    return try {
      httpClient.newCall(req).execute()
    } catch (e: Exception) {
      if (e is UnknownHostException || e is ConnectException) {
        Thread.sleep(450L)
        httpClient.newCall(req).execute()
      } else {
        throw e
      }
    }
  }

  private fun getJson(url: String, token: String): Result<JSONObject> {
    return try {
      val req = buildAuthorizedRequest(url, token).get().build()
      NetworkHealthHelper.executeWithTransientRetry(httpClient, req).use { resp ->
        val body = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
          return Result.failure(IllegalStateException(parseGitHubError(body, resp.code)))
        }
        Result.success(if (body.isBlank()) JSONObject() else JSONObject(body))
      }
    } catch (e: Exception) {
      Result.failure(IllegalStateException(NetworkHealthHelper.formatReadableNetworkError(e, "GitHub")))
    }
  }

  private fun postJson(url: String, token: String, payload: JSONObject): Result<JSONObject> {
    return try {
      val req =
        buildAuthorizedRequest(url, token)
          .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
          .build()
      executeMutationWithPreConnectRetry(req).use { resp ->
        val body = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
          return Result.failure(IllegalStateException(parseGitHubError(body, resp.code)))
        }
        Result.success(if (body.isBlank()) JSONObject() else JSONObject(body))
      }
    } catch (e: Exception) {
      Result.failure(IllegalStateException(NetworkHealthHelper.formatReadableNetworkError(e, "GitHub")))
    }
  }

  private fun postEmpty(url: String, token: String, payload: JSONObject): Result<Unit> {
    return try {
      val req =
        buildAuthorizedRequest(url, token)
          .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
          .build()
      executeMutationWithPreConnectRetry(req).use { resp ->
        val body = resp.body?.string().orEmpty()
        if (resp.isSuccessful) {
          Result.success(Unit)
        } else {
          Result.failure(IllegalStateException(parseGitHubError(body, resp.code)))
        }
      }
    } catch (e: Exception) {
      Result.failure(IllegalStateException(NetworkHealthHelper.formatReadableNetworkError(e, "GitHub")))
    }
  }

  private fun patchJson(url: String, token: String, payload: JSONObject): Result<JSONObject> {
    return try {
      val req =
        buildAuthorizedRequest(url, token)
          .patch(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
          .build()
      executeMutationWithPreConnectRetry(req).use { resp ->
        val body = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
          return Result.failure(IllegalStateException(parseGitHubError(body, resp.code)))
        }
        Result.success(if (body.isBlank()) JSONObject() else JSONObject(body))
      }
    } catch (e: Exception) {
      Result.failure(IllegalStateException(NetworkHealthHelper.formatReadableNetworkError(e, "GitHub")))
    }
  }

  private fun putJson(url: String, token: String, payload: JSONObject): Result<JSONObject> {
    return try {
      val req =
        buildAuthorizedRequest(url, token)
          .put(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
          .build()
      executeMutationWithPreConnectRetry(req).use { resp ->
        val body = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
          return Result.failure(IllegalStateException(parseGitHubError(body, resp.code)))
        }
        Result.success(if (body.isBlank()) JSONObject() else JSONObject(body))
      }
    } catch (e: Exception) {
      Result.failure(IllegalStateException(NetworkHealthHelper.formatReadableNetworkError(e, "GitHub")))
    }
  }

  private fun buildAuthorizedRequest(url: String, token: String): Request.Builder =
    Request.Builder()
      .url(url)
      .addHeader("Authorization", "Bearer ${token.trim()}")
      .addHeader("Accept", "application/vnd.github+json")
      .addHeader("X-GitHub-Api-Version", "2022-11-28")

  private fun parseGitHubError(body: String, code: Int): String {
    return try {
      val msg = JSONObject(body).optString("message", "")
      if (msg.isNotBlank()) "GitHub HTTP $code: $msg" else "GitHub HTTP $code"
    } catch (_: Exception) {
      "GitHub HTTP $code"
    }
  }

  private fun extractStorageSubPath(storageUri: String, branch: String): String {
    val cleaned = storageUri.trim().trimEnd('/')
    val marker = "/tree/$branch/"
    val idx = cleaned.indexOf(marker)
    return if (idx >= 0) cleaned.substring(idx + marker.length).trim('/') else ""
  }

  private fun parseIsoTimestamp(iso: String): Long {
    if (iso.isBlank()) return 0L
    return try {
      java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US)
        .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
        .parse(iso)
        ?.time
        ?: 0L
    } catch (_: Exception) {
      0L
    }
  }

  companion object {
    fun mapRunSnapshotToMonitorStages(
      snapshot: GitHubRunSnapshot,
      uploadDone: Boolean,
    ): BuildMonitorStages {
      val steps = snapshot.steps
      fun stepState(vararg keywords: String): StageState {
        val matched =
          steps.filter { st -> keywords.any { kw -> st.name.contains(kw, ignoreCase = true) } }
        if (matched.isEmpty()) {
          return when {
            snapshot.conclusion == "success" -> StageState.COMPLETED
            snapshot.conclusion == "failure" -> StageState.SKIPPED
            snapshot.status == "in_progress" -> StageState.IDLE
            else -> StageState.IDLE
          }
        }
        return when {
          matched.any { it.conclusion == "failure" } -> StageState.FAILED
          matched.all { it.status == "completed" && it.conclusion == "success" } ->
            StageState.COMPLETED
          matched.any { it.status == "in_progress" } -> StageState.IN_PROGRESS
          else -> StageState.IDLE
        }
      }

      val wfState =
        when {
          snapshot.status == "completed" && snapshot.conclusion == "success" -> StageState.COMPLETED
          snapshot.status == "completed" && (snapshot.steps.isNotEmpty() || snapshot.runId > 0L) -> StageState.COMPLETED
          snapshot.status == "completed" -> StageState.FAILED
          snapshot.status == "in_progress" || snapshot.status == "queued" -> StageState.IN_PROGRESS
          else -> StageState.IDLE
        }

      val activeStep = steps.firstOrNull { it.status == "in_progress" }?.name.orEmpty()
      val completionState =
        when {
          snapshot.status == "completed" && snapshot.conclusion == "success" -> StageState.COMPLETED
          snapshot.status == "completed" -> StageState.FAILED
          else -> StageState.IDLE
        }

      return BuildMonitorStages(
        uploadStatus = if (uploadDone) StageState.COMPLETED else StageState.IN_PROGRESS,
        workflowStatus = wfState,
        dependencyInstallation = stepState("setup", "jdk", "java", "sdk", "gradle", "dependencies", "checkout"),
        javaCompilation = stepState("compile", "build", "assemble"),
        resourceProcessing = stepState("resource", "aapt", "merge", "build", "assemble"),
        apkGeneration = stepState("apk", "assemble", "package", "build"),
        artifactUpload = stepState("artifact", "upload"),
        buildCompletion = completionState,
        rawWorkflowStatus = snapshot.status,
        rawConclusion = snapshot.conclusion,
        activeStepName = activeStep,
        sdkInstallState = stepState("sdk", "android"),
      )
    }
  }
}
