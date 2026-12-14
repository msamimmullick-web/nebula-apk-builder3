package com.example.security

enum class ConfigSource {
  NONE,
  MIGRATED_LEGACY_PREFS,
  MIGRATED_ENVIRONMENT,
  USER_CONFIGURED,
}

data class GitHubConfig(
  val personalAccessToken: String = "",
  val repositoryUri: String = "",
  val repositoryOwner: String = "",
  val repositoryName: String = "",
  val branchName: String = "main",
  val storageUri: String = "",
  val workflowUri: String = "",
  val source: ConfigSource = ConfigSource.NONE,
  val lastValidatedEpochMs: Long? = null,
  val tokenRotationRecommended: Boolean = false,
) {
  val isComplete: Boolean
    get() =
      personalAccessToken.isNotBlank() &&
        repositoryOwner.isNotBlank() &&
        repositoryName.isNotBlank() &&
        branchName.isNotBlank() &&
        workflowIdentifier.isNotBlank()

  /**
   * Extracts workflow file name or ID from either a full GitHub workflow URI
   * (e.g. https://github.com/owner/repo/actions/workflows/android-build.yml)
   * or a direct workflow filename (e.g. android-build.yml).
   */
  val workflowIdentifier: String
    get() {
      val trimmed = workflowUri.trim().trimEnd('/')
      if (trimmed.isBlank()) return ""
      val lastSegment = trimmed.substringAfterLast('/')
      return lastSegment.ifBlank { trimmed }
    }

  fun toPublicStatus(): GitHubPublicStatus =
    GitHubPublicStatus(
      isConnected = isComplete && lastValidatedEpochMs != null,
      isConfigured = isComplete,
      isRepositoryConfigured = repositoryOwner.isNotBlank() && repositoryName.isNotBlank(),
      isWorkflowConfigured = workflowIdentifier.isNotBlank(),
      isCredentialsSecurelyStored = personalAccessToken.isNotBlank(),
      source = source,
      tokenRotationRecommended = tokenRotationRecommended,
    )

  companion object {
    /**
     * Parses owner and repository name from a GitHub URI such as
     * https://github.com/owner/repo or https://github.com/owner/repo.git
     */
    fun parseOwnerAndRepo(uri: String): Pair<String, String>? {
      val cleaned = uri.trim().removeSuffix(".git").trimEnd('/')
      val regex = Regex("""^https?://github\.com/([^/]+)/([^/]+).*$""")
      val match = regex.matchEntire(cleaned) ?: return null
      return match.groupValues[1] to match.groupValues[2]
    }
  }
}

/**
 * Safe public projection of GitHub configuration for Settings UI.
 * Never holds or exposes tokens, URIs with credentials, or secret strings.
 */
data class GitHubPublicStatus(
  val isConnected: Boolean = false,
  val isConfigured: Boolean = false,
  val isRepositoryConfigured: Boolean = false,
  val isWorkflowConfigured: Boolean = false,
  val isCredentialsSecurelyStored: Boolean = false,
  val source: ConfigSource = ConfigSource.NONE,
  val tokenRotationRecommended: Boolean = false,
)

sealed class ConfigDiscoveryResult {
  data class FoundAndMigrated(
    val config: GitHubConfig,
    val source: ConfigSource,
    val rotationRecommended: Boolean,
  ) : ConfigDiscoveryResult()

  data class AlreadyConfigured(val status: GitHubPublicStatus) : ConfigDiscoveryResult()

  data class NotFound(val missingFields: List<String>) : ConfigDiscoveryResult()
}
