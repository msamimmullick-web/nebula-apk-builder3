package com.example.security

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Encrypted vault backed by Android Keystore AES-GCM for GitHub credentials and Gemini API key.
 * Plaintext secrets are never stored on disk, never logged, and never exposed in normal Settings.
 */
class SecureVaultRepository(
  private val context: Context,
  private val cryptoEngine: CryptoEngine = AndroidKeystoreCryptoEngine(),
  private val envProvider: (String) -> String? = { System.getenv(it) },
) {
  private val vaultPrefs: SharedPreferences =
    context.getSharedPreferences(VAULT_PREFS_NAME, Context.MODE_PRIVATE)

  private val _githubStatus = MutableStateFlow(GitHubPublicStatus())
  val githubStatus: StateFlow<GitHubPublicStatus> = _githubStatus.asStateFlow()

  private val _hasGeminiKey = MutableStateFlow(false)
  val hasGeminiKey: StateFlow<Boolean> = _hasGeminiKey.asStateFlow()

  private val _discoveryNotice = MutableStateFlow<String?>(null)
  val discoveryNotice: StateFlow<String?> = _discoveryNotice.asStateFlow()

  init {
    refreshStatusFlags()
  }

  fun refreshStatusFlags() {
    val ghConfig = loadGitHubConfigSync()
    _githubStatus.value = ghConfig?.toPublicStatus() ?: GitHubPublicStatus()
    _hasGeminiKey.value = !loadGeminiApiKeySync().isNullOrBlank()
  }

  /**
   * Task 1 & 2: Inspect accessible legacy APK Builder / GitHub Builder stores and environment
   * configuration. Migrates real accessible settings into AES-GCM encrypted storage and wipes
   * plaintext legacy values. Never invents or fabricates missing credentials.
   */
  suspend fun discoverAndMigrateExistingConfig(): ConfigDiscoveryResult =
    withContext(Dispatchers.IO) {
      val existing = loadGitHubConfigSync()
      if (existing != null && existing.isComplete) {
        val status = existing.toPublicStatus()
        _githubStatus.value = status
        return@withContext ConfigDiscoveryResult.AlreadyConfigured(status)
      }

      // 1. Check legacy APK Builder SharedPreferences files if present from an earlier install
      val legacyPrefNames =
        listOf(
          "apk_builder_config",
          "github_builder_prefs",
          "github_config",
          "apk_builder_prefs",
          "builder_settings",
        )
      for (prefName in legacyPrefNames) {
        val legacyPrefs = context.getSharedPreferences(prefName, Context.MODE_PRIVATE)
        if (legacyPrefs.all.isNotEmpty()) {
          val candidate = extractFromMap(legacyPrefs.all.mapValues { it.value?.toString().orEmpty() })
          if (candidate != null && candidate.isComplete) {
            val migrated =
              candidate.copy(
                source = ConfigSource.MIGRATED_LEGACY_PREFS,
                tokenRotationRecommended = true,
              )
            saveGitHubConfigSync(migrated)
            // Wipe insecure legacy plaintext keys after verified encrypted migration
            legacyPrefs.edit().clear().apply()
            _discoveryNotice.value =
              "Migrated existing APK Builder GitHub configuration into Keystore AES-GCM vault. Token rotation is recommended."
            return@withContext ConfigDiscoveryResult.FoundAndMigrated(
              config = migrated,
              source = ConfigSource.MIGRATED_LEGACY_PREFS,
              rotationRecommended = true,
            )
          }
        }
      }

      // 2. Check environment / system properties if provided by build/runtime environment
      val envMap =
        mapOf(
          "GITHUB_TOKEN" to (envProvider("GITHUB_TOKEN") ?: envProvider("GH_TOKEN") ?: ""),
          "GITHUB_REPO_URI" to
            (envProvider("GITHUB_REPO_URI") ?: envProvider("APK_BUILDER_REPO_URI") ?: ""),
          "GITHUB_OWNER" to (envProvider("GITHUB_OWNER") ?: ""),
          "GITHUB_REPO" to (envProvider("GITHUB_REPO") ?: ""),
          "GITHUB_BRANCH" to (envProvider("GITHUB_BRANCH") ?: "main"),
          "GITHUB_STORAGE_URI" to (envProvider("GITHUB_STORAGE_URI") ?: ""),
          "GITHUB_WORKFLOW_URI" to (envProvider("GITHUB_WORKFLOW_URI") ?: ""),
        )
      val envCandidate = extractFromMap(envMap)
      if (envCandidate != null && envCandidate.isComplete) {
        val migrated =
          envCandidate.copy(
            source = ConfigSource.MIGRATED_ENVIRONMENT,
            tokenRotationRecommended = false,
          )
        saveGitHubConfigSync(migrated)
        _discoveryNotice.value =
          "Imported authorized APK Builder GitHub configuration from runtime environment into encrypted vault."
        return@withContext ConfigDiscoveryResult.FoundAndMigrated(
          config = migrated,
          source = ConfigSource.MIGRATED_ENVIRONMENT,
          rotationRecommended = false,
        )
      }

      // 3. Nothing accessible — report honestly what is missing without inventing values
      val missing =
        listOf(
          "GitHub Personal Access Token",
          "Repository URI / Owner & Name",
          "Branch Name",
          "Repository Storage URI",
          "GitHub Actions Workflow URI",
        )
      _discoveryNotice.value = null
      ConfigDiscoveryResult.NotFound(missing)
    }

  private fun extractFromMap(values: Map<String, String>): GitHubConfig? {
    fun firstNonBlank(vararg keys: String): String {
      for (k in keys) {
        val v = values[k]?.trim()
        if (!v.isNullOrBlank()) return v
      }
      return ""
    }

    val token = firstNonBlank("GITHUB_TOKEN", "github_token", "pat", "access_token", "token")
    val repoUri = firstNonBlank("GITHUB_REPO_URI", "repo_uri", "repository_uri", "repository_url")
    var owner = firstNonBlank("GITHUB_OWNER", "repo_owner", "owner")
    var repo = firstNonBlank("GITHUB_REPO", "repo_name", "repo", "repository")
    if ((owner.isBlank() || repo.isBlank()) && repoUri.isNotBlank()) {
      GitHubConfig.parseOwnerAndRepo(repoUri)?.let { (parsedOwner, parsedRepo) ->
        if (owner.isBlank()) owner = parsedOwner
        if (repo.isBlank()) repo = parsedRepo
      }
    }
    val branch = firstNonBlank("GITHUB_BRANCH", "repo_branch", "branch", "branch_name").ifBlank { "main" }
    val storageUri = firstNonBlank("GITHUB_STORAGE_URI", "storage_uri", "repository_storage_uri")
    val workflowUri =
      firstNonBlank("GITHUB_WORKFLOW_URI", "workflow_uri", "actions_workflow_uri", "workflow_id")

    if (token.isBlank() || owner.isBlank() || repo.isBlank() || workflowUri.isBlank()) {
      return null
    }
    val resolvedRepoUri = repoUri.ifBlank { "https://github.com/$owner/$repo" }
    val resolvedStorageUri = storageUri.ifBlank { "$resolvedRepoUri/tree/$branch" }

    return GitHubConfig(
      personalAccessToken = token,
      repositoryUri = resolvedRepoUri,
      repositoryOwner = owner,
      repositoryName = repo,
      branchName = branch,
      storageUri = resolvedStorageUri,
      workflowUri = workflowUri,
      lastValidatedEpochMs = System.currentTimeMillis(),
    )
  }

  suspend fun saveGitHubConfig(config: GitHubConfig) =
    withContext(Dispatchers.IO) { saveGitHubConfigSync(config) }

  private fun saveGitHubConfigSync(config: GitHubConfig) {
    val json =
      JSONObject().apply {
        put("pat", config.personalAccessToken)
        put("repoUri", config.repositoryUri)
        put("owner", config.repositoryOwner)
        put("repo", config.repositoryName)
        put("branch", config.branchName)
        put("storageUri", config.storageUri)
        put("workflowUri", config.workflowUri)
        put("source", config.source.name)
        put("validatedAt", config.lastValidatedEpochMs ?: 0L)
        put("rotationRec", config.tokenRotationRecommended)
      }
    val encrypted = cryptoEngine.encrypt(json.toString())
    vaultPrefs.edit().putString(KEY_GITHUB_CONFIG_ENC, encrypted.serialize()).apply()
    _githubStatus.value = config.toPublicStatus()
  }

  suspend fun getGitHubConfig(): GitHubConfig? =
    withContext(Dispatchers.IO) { loadGitHubConfigSync() }

  private fun loadGitHubConfigSync(): GitHubConfig? {
    val raw = vaultPrefs.getString(KEY_GITHUB_CONFIG_ENC, null) ?: return null
    val payload = EncryptedPayload.deserialize(raw) ?: return null
    return try {
      val decrypted = cryptoEngine.decrypt(payload)
      val json = JSONObject(decrypted)
      val sourceName = json.optString("source", ConfigSource.NONE.name)
      val source = runCatching { ConfigSource.valueOf(sourceName) }.getOrDefault(ConfigSource.NONE)
      val validated = json.optLong("validatedAt", 0L).takeIf { it > 0L }
      GitHubConfig(
        personalAccessToken = json.optString("pat", ""),
        repositoryUri = json.optString("repoUri", ""),
        repositoryOwner = json.optString("owner", ""),
        repositoryName = json.optString("repo", ""),
        branchName = json.optString("branch", "main"),
        storageUri = json.optString("storageUri", ""),
        workflowUri = json.optString("workflowUri", ""),
        source = source,
        lastValidatedEpochMs = validated,
        tokenRotationRecommended = json.optBoolean("rotationRec", false),
      )
    } catch (_: Exception) {
      null
    }
  }

  suspend fun clearGitHubConfig() =
    withContext(Dispatchers.IO) {
      vaultPrefs.edit().remove(KEY_GITHUB_CONFIG_ENC).apply()
      _githubStatus.value = GitHubPublicStatus()
    }

  suspend fun saveGeminiApiKey(apiKey: String) =
    withContext(Dispatchers.IO) {
      val trimmed = apiKey.trim()
      if (trimmed.isBlank()) return@withContext
      val encrypted = cryptoEngine.encrypt(trimmed)
      vaultPrefs.edit().putString(KEY_GEMINI_API_KEY_ENC, encrypted.serialize()).apply()
      _hasGeminiKey.value = true
    }

  suspend fun getGeminiApiKey(): String? =
    withContext(Dispatchers.IO) { loadGeminiApiKeySync() }

  private fun loadGeminiApiKeySync(): String? {
    val raw = vaultPrefs.getString(KEY_GEMINI_API_KEY_ENC, null) ?: return null
    val payload = EncryptedPayload.deserialize(raw) ?: return null
    return try {
      cryptoEngine.decrypt(payload).takeIf { it.isNotBlank() }
    } catch (_: Exception) {
      null
    }
  }

  suspend fun clearGeminiApiKey() =
    withContext(Dispatchers.IO) {
      vaultPrefs.edit().remove(KEY_GEMINI_API_KEY_ENC).apply()
      _hasGeminiKey.value = false
    }

  fun dismissDiscoveryNotice() {
    _discoveryNotice.value = null
  }

  companion object {
    private const val VAULT_PREFS_NAME = "nebula_ide_secure_vault"
    private const val KEY_GITHUB_CONFIG_ENC = "github_config_aes_gcm"
    private const val KEY_GEMINI_API_KEY_ENC = "gemini_api_key_aes_gcm"
  }
}
