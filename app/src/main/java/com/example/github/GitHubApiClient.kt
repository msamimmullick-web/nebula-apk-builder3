package com.example.github

import android.util.Base64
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
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

sealed class GitHubValidationResult {
  data class Valid(val detail: String) : GitHubValidationResult()
  data class Invalid(val reason: String, val httpCode: Int? = null) : GitHubValidationResult()
}

class GitHubApiClient(
  private val httpClient: OkHttpClient =
    OkHttpClient.Builder()
      .connectTimeout(25, TimeUnit.SECONDS)
      .readTimeout(60, TimeUnit.SECONDS)
      .writeTimeout(60, TimeUnit.SECONDS)
      .build(),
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

      // Fallback: list workflows and match by path suffix or name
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

  /**
   * Automatically creates .github/workflows/<workflowFileName> if missing (and initializes
   * empty repositories on the target branch) so users only need repo + access token.
   */
  suspend fun ensureRepoAndWorkflowReady(
    token: String,
    owner: String,
    repo: String,
    branch: String,
    workflowFileName: String,
    workflowYaml: String,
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

      // Check if workflow file already exists on the branch
      val existingFile =
        getJson("$apiBaseUrl/repos/$owner/$repo/contents/$wfPath?ref=$cleanBranch", token)
      if (existingFile.isSuccess) {
        return@withContext GitHubValidationResult.Valid("Workflow '$wfPath' already configured.")
      }

      // Check if branch exists; if repo is empty, PUT contents creates the initial commit on branch
      val branchExists =
        getJson("$apiBaseUrl/repos/$owner/$repo/branches/$cleanBranch", token).isSuccess
      val putBody =
        JSONObject().apply {
          put("message", "Initialize Nebula IDE Android APK build workflow")
          put(
            "content",
            Base64.encodeToString(workflowYaml.toByteArray(Charsets.UTF_8), Base64.NO_WRAP),
          )
          if (branchExists) {
            put("branch", cleanBranch)
          }
        }
      val putRes = putJson("$apiBaseUrl/repos/$owner/$repo/contents/$wfPath", token, putBody)
      putRes.fold(
        onSuccess = {
          GitHubValidationResult.Valid("Auto-created '$wfPath' on $owner/$repo ($cleanBranch).")
        },
        onFailure = { err ->
          GitHubValidationResult.Invalid(
            err.message ?: "Failed to create workflow file (ensure token has 'workflow' scope).",
          )
        },
      )
    }

  /**
   * Uploads all project files to the configured GitHub repository branch in one atomic Git commit
   * via the Git Data API (ref -> commit -> blobs -> tree -> commit -> update ref).
   */
  suspend fun uploadProjectCommit(
    config: GitHubConfig,
    files: List<ProjectFile>,
    commitMessage: String,
  ): Result<String> =
    withContext(Dispatchers.IO) {
      try {
        val owner = config.repositoryOwner
        val repo = config.repositoryName
        val branch = config.branchName
        val token = config.personalAccessToken

        // Optional subdirectory prefix if storageUri uses .../tree/{branch}/{subdir}
        val subPathPrefix = extractStorageSubPath(config.storageUri, branch)

        // 1. Get current head ref SHA
        val refJson =
          getJson("$apiBaseUrl/repos/$owner/$repo/git/ref/heads/$branch", token)
            .getOrElse { return@withContext Result.failure(it) }
        val baseCommitSha = refJson.getJSONObject("object").getString("sha")

        // 2. Get base commit's tree SHA
        val commitJson =
          getJson("$apiBaseUrl/repos/$owner/$repo/git/commits/$baseCommitSha", token)
            .getOrElse { return@withContext Result.failure(it) }
        val baseTreeSha = commitJson.getJSONObject("tree").getString("sha")

        // 3. Create blobs and build tree entries
        val treeEntries = JSONArray()
        for (file in files) {
          val cleanPath = file.relativePath.trimStart('/')
          val fullRepoPath =
            if (subPathPrefix.isNotBlank()) "$subPathPrefix/$cleanPath" else cleanPath
          val blobBody =
            JSONObject().apply {
              put(
                "content",
                Base64.encodeToString(file.content.toByteArray(Charsets.UTF_8), Base64.NO_WRAP),
              )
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

        // 4. Create new tree based on existing base tree (preserves .github/workflows/*)
        val treeBody =
          JSONObject().apply {
            put("base_tree", baseTreeSha)
            put("tree", treeEntries)
          }
        val newTreeRes =
          postJson("$apiBaseUrl/repos/$owner/$repo/git/trees", token, treeBody)
            .getOrElse { return@withContext Result.failure(it) }
        val newTreeSha = newTreeRes.getString("sha")

        // 5. Create commit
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

        // 6. Fast-forward branch ref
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
  ): Result<Unit> =
    withContext(Dispatchers.IO) {
      val owner = config.repositoryOwner
      val repo = config.repositoryName
      val workflowId = config.workflowIdentifier
      val subPath = extractStorageSubPath(config.storageUri, config.branchName).ifBlank { "." }
      val url = "$apiBaseUrl/repos/$owner/$repo/actions/workflows/$workflowId/dispatches"

      val withInputs =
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
      val firstTry = postEmpty("$url", config.personalAccessToken, withInputs)
      if (firstTry.isSuccess) return@withContext Result.success(Unit)

      // Fallback if target workflow defines no workflow_dispatch inputs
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
        // Match runs created near or after dispatch (allowing 15s clock skew)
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

  /**
   * Downloads the authorized GitHub Actions artifact ZIP and extracts the .apk binary.
   * Never exposes the Personal Access Token in URLs or logs.
   */
  suspend fun downloadAndExtractApkArtifact(
    config: GitHubConfig,
    artifactId: Long,
    outputDir: File,
    preferredFileName: String,
  ): Result<File> =
    withContext(Dispatchers.IO) {
      val owner = config.repositoryOwner
      val repo = config.repositoryName
      val url = "$apiBaseUrl/repos/$owner/$repo/actions/artifacts/$artifactId/zip"
      try {
        val request = buildAuthorizedRequest(url, config.personalAccessToken).get().build()
        httpClient.newCall(request).execute().use { response ->
          if (!response.isSuccessful) {
            return@withContext Result.failure(
              IllegalStateException("Artifact download failed with HTTP ${response.code}"),
            )
          }
          val zipBytes =
            response.body?.bytes()
              ?: return@withContext Result.failure(IllegalStateException("Empty artifact payload."))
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
                return@withContext Result.success(outFile)
              }
              zis.closeEntry()
              entry = zis.nextEntry
            }
          }

          // If artifact archive didn't contain a nested .apk entry, save the zip safely
          val fallback = File(outputDir, "$preferredFileName.zip")
          fallback.writeBytes(zipBytes)
          Result.success(fallback)
        }
      } catch (e: Exception) {
        Result.failure(e)
      }
    }

  suspend fun fetchRunLogs(config: GitHubConfig, runId: Long): Result<String> =
    withContext(Dispatchers.IO) {
      val owner = config.repositoryOwner
      val repo = config.repositoryName
      val url = "$apiBaseUrl/repos/$owner/$repo/actions/runs/$runId/logs"
      try {
        val request = buildAuthorizedRequest(url, config.personalAccessToken).get().build()
        httpClient.newCall(request).execute().use { response ->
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
        Result.failure(e)
      }
    }

  private fun executeGet(
    url: String,
    token: String,
    onSuccess: (Int, String) -> GitHubValidationResult,
  ): GitHubValidationResult {
    return try {
      val req = buildAuthorizedRequest(url, token).get().build()
      httpClient.newCall(req).execute().use { resp ->
        val body = resp.body?.string().orEmpty()
        if (resp.isSuccessful) {
          onSuccess(resp.code, body)
        } else {
          GitHubValidationResult.Invalid(parseGitHubError(body, resp.code), resp.code)
        }
      }
    } catch (e: Exception) {
      GitHubValidationResult.Invalid(e.message ?: "Network connection failed.")
    }
  }

  private fun getJson(url: String, token: String): Result<JSONObject> {
    val req = buildAuthorizedRequest(url, token).get().build()
    httpClient.newCall(req).execute().use { resp ->
      val body = resp.body?.string().orEmpty()
      if (!resp.isSuccessful) {
        return Result.failure(IllegalStateException(parseGitHubError(body, resp.code)))
      }
      return Result.success(JSONObject(body))
    }
  }

  private fun postJson(url: String, token: String, payload: JSONObject): Result<JSONObject> {
    val req =
      buildAuthorizedRequest(url, token)
        .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
        .build()
    httpClient.newCall(req).execute().use { resp ->
      val body = resp.body?.string().orEmpty()
      if (!resp.isSuccessful) {
        return Result.failure(IllegalStateException(parseGitHubError(body, resp.code)))
      }
      return Result.success(if (body.isBlank()) JSONObject() else JSONObject(body))
    }
  }

  private fun postEmpty(url: String, token: String, payload: JSONObject): Result<Unit> {
    val req =
      buildAuthorizedRequest(url, token)
        .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
        .build()
    httpClient.newCall(req).execute().use { resp ->
      val body = resp.body?.string().orEmpty()
      return if (resp.isSuccessful) {
        Result.success(Unit)
      } else {
        Result.failure(IllegalStateException(parseGitHubError(body, resp.code)))
      }
    }
  }

  private fun patchJson(url: String, token: String, payload: JSONObject): Result<JSONObject> {
    val req =
      buildAuthorizedRequest(url, token)
        .patch(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
        .build()
    httpClient.newCall(req).execute().use { resp ->
      val body = resp.body?.string().orEmpty()
      if (!resp.isSuccessful) {
        return Result.failure(IllegalStateException(parseGitHubError(body, resp.code)))
      }
      return Result.success(if (body.isBlank()) JSONObject() else JSONObject(body))
    }
  }

  private fun putJson(url: String, token: String, payload: JSONObject): Result<JSONObject> {
    val req =
      buildAuthorizedRequest(url, token)
        .put(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
        .build()
    httpClient.newCall(req).execute().use { resp ->
      val body = resp.body?.string().orEmpty()
      if (!resp.isSuccessful) {
        return Result.failure(IllegalStateException(parseGitHubError(body, resp.code)))
      }
      return Result.success(if (body.isBlank()) JSONObject() else JSONObject(body))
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
      )
    }
  }
}
