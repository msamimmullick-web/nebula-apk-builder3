package com.example.security

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject

enum class AiProviderKind(val label: String) {
  GOOGLE_GEMINI("Google Gemini"),
  OPENROUTER("OpenRouter"),
  OPENAI_COMPATIBLE("OpenAI-Compatible"),
  ;

  companion object {
    fun detectFromKey(apiKey: String): AiProviderKind {
      val trimmed = apiKey.trim()
      return when {
        trimmed.startsWith("AIza") -> GOOGLE_GEMINI
        trimmed.startsWith("sk-or-") -> OPENROUTER
        else -> OPENAI_COMPATIBLE
      }
    }
  }
}

data class ReleaseSigningConfig(
  val keystoreBase64: String = "",
  val storePassword: String = "",
  val keyAlias: String = "",
  val keyPassword: String = "",
) {
  val isComplete: Boolean
    get() =
      keystoreBase64.isNotBlank() &&
        storePassword.isNotBlank() &&
        keyAlias.isNotBlank() &&
        keyPassword.isNotBlank()
}

/**
 * Encrypted vault backed by Android Keystore AES-GCM for GitHub credentials,
 * multi-provider AI API keys, and optional release keystore signing credentials.
 * Plaintext secrets are never stored on disk, never logged, and never exposed in Settings.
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

  private val _configuredAiProviders = MutableStateFlow<Set<AiProviderKind>>(emptySet())
  val configuredAiProviders: StateFlow<Set<AiProviderKind>> = _configuredAiProviders.asStateFlow()

  private val _hasReleaseSigning = MutableStateFlow(false)
  val hasReleaseSigning: StateFlow<Boolean> = _hasReleaseSigning.asStateFlow()

  private val _discoveryNotice = MutableStateFlow<String?>(null)
  val discoveryNotice: StateFlow<String?> = _discoveryNotice.asStateFlow()

  init {
    refreshStatusFlags()
  }

  fun refreshStatusFlags() {
    val ghConfig = loadGitHubConfigSync()
    _githubStatus.value = ghConfig?.toPublicStatus() ?: GitHubPublicStatus()
    val aiMap = loadAiKeysMapSync()
    val legacyGemini = loadGeminiApiKeySync()
    val providers = mutableSetOf<AiProviderKind>()
    if (!legacyGemini.isNullOrBlank() || !aiMap[AiProviderKind.GOOGLE_GEMINI].isNullOrBlank()) {
      providers.add(AiProviderKind.GOOGLE_GEMINI)
    }
    if (!aiMap[AiProviderKind.OPENROUTER].isNullOrBlank()) {
      providers.add(AiProviderKind.OPENROUTER)
    }
    if (!aiMap[AiProviderKind.OPENAI_COMPATIBLE].isNullOrBlank()) {
      providers.add(AiProviderKind.OPENAI_COMPATIBLE)
    }
    _configuredAiProviders.value = providers
    _hasGeminiKey.value = providers.isNotEmpty()
    _hasReleaseSigning.value = loadReleaseSigningSync()?.isComplete == true
  }

  suspend fun discoverAndMigrateExistingConfig(): ConfigDiscoveryResult =
    withContext(Dispatchers.IO) {
      val existing = loadGitHubConfigSync()
      if (existing != null && existing.isComplete) {
        val status = existing.toPublicStatus()
        _githubStatus.value = status
        return@withContext ConfigDiscoveryResult.AlreadyConfigured(status)
      }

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
    saveAiProviderKey(AiProviderKind.GOOGLE_GEMINI, apiKey)

  suspend fun getGeminiApiKey(): String? =
    getAiProviderKey(AiProviderKind.GOOGLE_GEMINI)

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
      vaultPrefs.edit().remove(KEY_GEMINI_API_KEY_ENC).remove(KEY_AI_KEYS_MAP_ENC).apply()
      refreshStatusFlags()
    }

  suspend fun saveAiProviderKey(provider: AiProviderKind, apiKey: String) =
    withContext(Dispatchers.IO) {
      val trimmed = apiKey.trim()
      if (trimmed.isBlank()) return@withContext
      val currentMap = loadAiKeysMapSync().toMutableMap()
      currentMap[provider] = trimmed
      saveAiKeysMapSync(currentMap)
      if (provider == AiProviderKind.GOOGLE_GEMINI) {
        val enc = cryptoEngine.encrypt(trimmed)
        vaultPrefs.edit().putString(KEY_GEMINI_API_KEY_ENC, enc.serialize()).apply()
      }
      refreshStatusFlags()
    }

  suspend fun getAiProviderKey(provider: AiProviderKind): String? =
    withContext(Dispatchers.IO) {
      val map = loadAiKeysMapSync()
      val fromMap = map[provider]?.takeIf { it.isNotBlank() }
      if (fromMap != null) return@withContext fromMap
      if (provider == AiProviderKind.GOOGLE_GEMINI) loadGeminiApiKeySync() else null
    }

  suspend fun getAllAiProviderKeys(): Map<AiProviderKind, String> =
    withContext(Dispatchers.IO) {
      val map = loadAiKeysMapSync().toMutableMap()
      val legacyGemini = loadGeminiApiKeySync()
      if (!legacyGemini.isNullOrBlank() && !map.containsKey(AiProviderKind.GOOGLE_GEMINI)) {
        map[AiProviderKind.GOOGLE_GEMINI] = legacyGemini
      }
      map
    }

  suspend fun clearAiProviderKey(provider: AiProviderKind) =
    withContext(Dispatchers.IO) {
      val map = loadAiKeysMapSync().toMutableMap()
      map.remove(provider)
      saveAiKeysMapSync(map)
      if (provider == AiProviderKind.GOOGLE_GEMINI) {
        vaultPrefs.edit().remove(KEY_GEMINI_API_KEY_ENC).apply()
      }
      refreshStatusFlags()
    }

  private fun loadAiKeysMapSync(): Map<AiProviderKind, String> {
    val raw = vaultPrefs.getString(KEY_AI_KEYS_MAP_ENC, null) ?: return emptyMap()
    val payload = EncryptedPayload.deserialize(raw) ?: return emptyMap()
    return try {
      val json = JSONObject(cryptoEngine.decrypt(payload))
      val result = mutableMapOf<AiProviderKind, String>()
      AiProviderKind.entries.forEach { kind ->
        val value = json.optString(kind.name, "").trim()
        if (value.isNotBlank()) result[kind] = value
      }
      result
    } catch (_: Exception) {
      emptyMap()
    }
  }

  private fun saveAiKeysMapSync(map: Map<AiProviderKind, String>) {
    val json = JSONObject()
    map.forEach { (kind, value) -> json.put(kind.name, value) }
    val enc = cryptoEngine.encrypt(json.toString())
    vaultPrefs.edit().putString(KEY_AI_KEYS_MAP_ENC, enc.serialize()).apply()
  }

  suspend fun saveReleaseSigningConfig(config: ReleaseSigningConfig) =
    withContext(Dispatchers.IO) {
      val json =
        JSONObject().apply {
          put("keystoreBase64", config.keystoreBase64)
          put("storePassword", config.storePassword)
          put("keyAlias", config.keyAlias)
          put("keyPassword", config.keyPassword)
        }
      val enc = cryptoEngine.encrypt(json.toString())
      vaultPrefs.edit().putString(KEY_RELEASE_SIGNING_ENC, enc.serialize()).apply()
      refreshStatusFlags()
    }

  suspend fun getReleaseSigningConfig(): ReleaseSigningConfig? =
    withContext(Dispatchers.IO) { loadReleaseSigningSync() }

  private fun loadReleaseSigningSync(): ReleaseSigningConfig? {
    val raw = vaultPrefs.getString(KEY_RELEASE_SIGNING_ENC, null) ?: return null
    val payload = EncryptedPayload.deserialize(raw) ?: return null
    return try {
      val json = JSONObject(cryptoEngine.decrypt(payload))
      ReleaseSigningConfig(
        keystoreBase64 = json.optString("keystoreBase64", ""),
        storePassword = json.optString("storePassword", ""),
        keyAlias = json.optString("keyAlias", ""),
        keyPassword = json.optString("keyPassword", ""),
      )
    } catch (_: Exception) {
      null
    }
  }

  suspend fun clearReleaseSigningConfig() =
    withContext(Dispatchers.IO) {
      vaultPrefs.edit().remove(KEY_RELEASE_SIGNING_ENC).apply()
      refreshStatusFlags()
    }

  fun dismissDiscoveryNotice() {
    _discoveryNotice.value = null
  }

  companion object {
    private const val VAULT_PREFS_NAME = "nebula_ide_secure_vault"
    private const val KEY_GITHUB_CONFIG_ENC = "github_config_aes_gcm"
    private const val KEY_GEMINI_API_KEY_ENC = "gemini_api_key_aes_gcm"
    private const val KEY_AI_KEYS_MAP_ENC = "ai_provider_keys_map_aes_gcm"
    private const val KEY_RELEASE_SIGNING_ENC = "release_signing_aes_gcm"
  }
}
