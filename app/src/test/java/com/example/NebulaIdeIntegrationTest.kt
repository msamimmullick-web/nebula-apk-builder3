package com.example

import android.content.Context
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiCodingAction
import com.example.ai.DiscoveredGeminiModel
import com.example.ai.GeminiApiClient
import com.example.ai.GeminiCodingEngine
import com.example.ai.GeminiDiscoveryResult
import com.example.ai.GeminiGenerationResult
import com.example.ai.ModelTierStatus
import com.example.github.GitHubApiClient
import com.example.github.GitHubValidationResult
import com.example.github.StageState
import com.example.project.ProjectMode
import com.example.project.ProjectRepository
import com.example.project.ProjectScaffolder
import com.example.security.ConfigDiscoveryResult
import com.example.security.ConfigSource
import com.example.security.CryptoEngine
import com.example.security.EncryptedPayload
import com.example.security.GitHubConfig
import com.example.security.SecureVaultRepository
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NebulaIdeIntegrationTest {

  private class TestAesGcmCryptoEngine : CryptoEngine {
    private val key: SecretKey =
      KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val random = SecureRandom()

    override fun encrypt(plaintext: String): EncryptedPayload {
      val iv = ByteArray(12).also { random.nextBytes(it) }
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
      val bytes = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
      return EncryptedPayload(
        ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP),
        cipherTextBase64 = Base64.encodeToString(bytes, Base64.NO_WRAP),
      )
    }

    override fun decrypt(payload: EncryptedPayload): String {
      val iv = Base64.decode(payload.ivBase64, Base64.NO_WRAP)
      val bytes = Base64.decode(payload.cipherTextBase64, Base64.NO_WRAP)
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
      return String(cipher.doFinal(bytes), StandardCharsets.UTF_8)
    }
  }

  @Test
  fun `tests 1 to 3 - discovery, legacy credential migration, and AES-GCM encrypted storage`() =
    runBlocking {
      val context = ApplicationProvider.getApplicationContext<Context>()
      val crypto = TestAesGcmCryptoEngine()

      // Clean state -> honest NotFound (never invents credentials)
      val cleanVault = SecureVaultRepository(context, crypto) { null }
      val emptyRes = cleanVault.discoverAndMigrateExistingConfig()
      assertTrue(emptyRes is ConfigDiscoveryResult.NotFound)
      assertFalse(cleanVault.githubStatus.value.isConfigured)

      // Seed legacy APK Builder SharedPreferences
      val legacyPrefs = context.getSharedPreferences("apk_builder_config", Context.MODE_PRIVATE)
      legacyPrefs
        .edit()
        .putString("github_token", "legacy_pat_token_value")
        .putString("repository_uri", "https://github.com/acme/apk-builder")
        .putString("branch", "main")
        .putString("workflow_uri", "android-build.yml")
        .commit()

      val migratedVault = SecureVaultRepository(context, crypto) { null }
      val res = migratedVault.discoverAndMigrateExistingConfig()
      assertTrue(res is ConfigDiscoveryResult.FoundAndMigrated)
      val found = res as ConfigDiscoveryResult.FoundAndMigrated
      assertEquals(ConfigSource.MIGRATED_LEGACY_PREFS, found.source)
      assertTrue(found.rotationRecommended)
      assertEquals("acme", found.config.repositoryOwner)
      assertEquals("apk-builder", found.config.repositoryName)

      // Verify legacy plaintext prefs were wiped and encrypted vault has ciphertext (not plaintext)
      assertTrue(legacyPrefs.all.isEmpty())
      val rawVaultStored =
        context
          .getSharedPreferences("nebula_ide_secure_vault", Context.MODE_PRIVATE)
          .getString("github_config_aes_gcm", "")
          .orEmpty()
      assertFalse(rawVaultStored.contains("legacy_pat_token_value"))

      // Public status exposes zero secrets
      val status = migratedVault.githubStatus.value
      assertTrue(status.isConfigured)
      assertTrue(status.isCredentialsSecurelyStored)
    }

  @Test
  fun `tests 4, 5, 8, 12 - Gemini API connection, model discovery, AI coding, and build error fixing`() =
    runBlocking {
      val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
      server.createContext("/v1beta/models") { ex ->
        val json =
          """
          {
            "models": [
              {
                "name": "models/gemini-2.5-flash",
                "displayName": "Gemini 2.5 Flash",
                "version": "001",
                "inputTokenLimit": 1048576,
                "outputTokenLimit": 65536,
                "supportedGenerationMethods": ["generateContent", "countTokens"]
              },
              {
                "name": "models/imagen-3.0-generate-002",
                "displayName": "Imagen 3",
                "version": "002",
                "inputTokenLimit": 4096,
                "outputTokenLimit": 0,
                "supportedGenerationMethods": ["predict"]
              }
            ]
          }
          """.trimIndent()
        val bytes = json.toByteArray()
        ex.sendResponseHeaders(200, bytes.size.toLong())
        ex.responseBody.use { it.write(bytes) }
      }
      server.createContext("/v1beta/models/gemini-2.5-flash:generateContent") { ex ->
        val responseJson =
          """
          {
            "candidates": [{
              "content": {
                "parts": [{
                  "text": "{\"explanation\":\"Fixed missing semicolon in MainActivity.java\",\"changes\":[{\"path\":\"app/src/main/java/com/test/app/MainActivity.java\",\"summary\":\"Add semicolon\",\"content\":\"package com.test.app;\\npublic class MainActivity {}\\n\"}]}"
                }]
              }
            }],
            "usageMetadata": { "promptTokenCount": 120, "candidatesTokenCount": 45 }
          }
          """.trimIndent()
        val bytes = responseJson.toByteArray()
        ex.sendResponseHeaders(200, bytes.size.toLong())
        ex.responseBody.use { it.write(bytes) }
      }
      server.start()

      try {
        val baseUrl = "http://127.0.0.1:${server.address.port}/v1beta"
        val client = GeminiApiClient(baseUrl = baseUrl)
        val discovery = client.discoverModels("test-api-key")
        assertTrue(discovery is GeminiDiscoveryResult.Success)
        val models = (discovery as GeminiDiscoveryResult.Success).models
        // Non-generateContent / image-only models (imagen) are filtered out automatically
        assertEquals(1, models.size)

        val flash = models.first { it.id == "gemini-2.5-flash" }
        assertEquals(ModelTierStatus.FREE_TIER_ELIGIBLE, flash.tierStatus)
        assertTrue(flash.isEligibleForBuildRole)

        val syntheticImagen =
          DiscoveredGeminiModel(
            id = "imagen-3.0-generate-002",
            fullName = "models/imagen-3.0-generate-002",
            displayName = "Imagen 3",
            description = "",
            version = "002",
            supportedGenerationMethods = listOf("predict"),
            inputTokenLimit = 4096,
            outputTokenLimit = 0,
            supportsContentGeneration = false,
            isGeminiFamily = false,
            tierStatus = ModelTierStatus.UNVERIFIED,
          )

        val engine = GeminiCodingEngine(client)
        // Enforce non-Gemini model blocked from Build Role
        assertTrue(engine.validateBuildModelEligibility("imagen-3.0-generate-002", models + syntheticImagen).isFailure)
        assertTrue(engine.validateBuildModelEligibility("gemini-2.5-flash", models).isSuccess)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = ProjectRepository(context)
        val project = repo.createProject("TestApp", "com.test.app", ProjectMode.SINGLE_JAVA)

        val aiRes =
          engine.runGeneralCodingTask(
            apiKey = "test-api-key",
            modelId = "gemini-2.5-flash",
            action = AiCodingAction.FIX_ERRORS,
            userInstruction = "Fix MainActivity",
            project = project,
            activeFilePath = project.mainActivityPath,
          )
        assertTrue(aiRes.isSuccess)
        assertEquals(1, aiRes.getOrThrow().proposedChanges.size)

        val fixRes =
          engine.analyzeBuildFailureAndProposeFixes(
            apiKey = "test-api-key",
            buildModel = flash,
            project = project,
            buildLogs = "error: ';' expected",
          )
        assertTrue(fixRes.isSuccess)
        assertEquals(1, fixRes.getOrThrow().proposedChanges.size)
      } finally {
        server.stop(0)
      }
    }

  @Test
  fun `tests 6 and 7 - Single Java Mode, Full Project Mode, and Zip-Slip import safety`() =
    runBlocking {
      val context = ApplicationProvider.getApplicationContext<Context>()
      val repo = ProjectRepository(context)

      // Single Java Mode generates full Android project structure automatically
      val single = repo.createProject("SingleDemo", "com.demo.single", ProjectMode.SINGLE_JAVA)
      assertTrue(single.files.any { it.relativePath.endsWith("MainActivity.java") })
      assertTrue(single.files.any { it.relativePath == "app/src/main/AndroidManifest.xml" })
      assertTrue(single.files.any { it.relativePath == "app/build.gradle" })
      assertTrue(ProjectScaffolder.validateProject(single).isEmpty())

      // Full Project Mode supports multi-file Java + XML + unlimited files
      val full = repo.createProject("FullDemo", "com.demo.full", ProjectMode.FULL_PROJECT)
      assertTrue(full.files.count { it.relativePath.endsWith(".java") } >= 2)
      assertTrue(full.files.any { it.relativePath == "app/src/main/res/layout/activity_main.xml" })

      // Zip Slip path traversal entry must be rejected while valid entry imports cleanly
      val zipBytes =
        ByteArrayOutputStream().use { bos ->
          ZipOutputStream(bos).use { zos ->
            zos.putNextEntry(ZipEntry("../../evil.txt"))
            zos.write("malicious".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("app/src/main/java/com/safe/MainActivity.java"))
            zos.write("package com.safe;\npublic class MainActivity {}\n".toByteArray())
            zos.closeEntry()
          }
          bos.toByteArray()
        }
      val imported = repo.importProjectFromZip("SafeImport", ByteArrayInputStream(zipBytes)).getOrThrow()
      assertEquals(1, imported.files.size)
      assertFalse(imported.files.any { it.relativePath.contains("..") })
    }

  @Test
  fun `tests 9 to 17 - GitHub upload, Actions dispatch, monitoring, artifact download, and Change Configuration`() =
    runBlocking {
      val apkPayload = "PK_FAKE_APK_BINARY_CONTENT".toByteArray()
      val artifactZip =
        ByteArrayOutputStream().use { bos ->
          ZipOutputStream(bos).use { zos ->
            zos.putNextEntry(ZipEntry("app-debug.apk"))
            zos.write(apkPayload)
            zos.closeEntry()
          }
          bos.toByteArray()
        }

      val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
      server.createContext("/user") { ex ->
        val auth = ex.requestHeaders.getFirst("Authorization").orEmpty()
        if (auth == "Bearer bad_token") {
          val b = """{"message":"Bad credentials"}""".toByteArray()
          ex.sendResponseHeaders(401, b.size.toLong())
          ex.responseBody.use { it.write(b) }
        } else {
          val b = """{"login":"nebula-dev"}""".toByteArray()
          ex.sendResponseHeaders(200, b.size.toLong())
          ex.responseBody.use { it.write(b) }
        }
      }
      server.createContext("/repos/acme/builder/branches/main") { ex ->
        val b = """{"name":"main"}""".toByteArray()
        ex.sendResponseHeaders(200, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }
      server.createContext("/repos/acme/builder/git/ref/heads/main") { ex ->
        val b = """{"object":{"sha":"commit_sha_1"}}""".toByteArray()
        ex.sendResponseHeaders(200, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }
      server.createContext("/repos/acme/builder/git/commits/commit_sha_1") { ex ->
        val b = """{"tree":{"sha":"tree_sha_1"}}""".toByteArray()
        ex.sendResponseHeaders(200, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }
      server.createContext("/repos/acme/builder/git/blobs") { ex ->
        val b = """{"sha":"blob_sha_1"}""".toByteArray()
        ex.sendResponseHeaders(201, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }
      server.createContext("/repos/acme/builder/git/trees") { ex ->
        val b = """{"sha":"new_tree_sha"}""".toByteArray()
        ex.sendResponseHeaders(201, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }
      server.createContext("/repos/acme/builder/git/commits") { ex ->
        val b = """{"sha":"new_commit_sha"}""".toByteArray()
        ex.sendResponseHeaders(201, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }
      server.createContext("/repos/acme/builder/git/refs/heads/main") { ex ->
        val b = """{"ref":"refs/heads/main"}""".toByteArray()
        ex.sendResponseHeaders(200, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }
      server.createContext("/repos/acme/builder/actions/workflows/android-build.yml/dispatches") { ex ->
        ex.sendResponseHeaders(204, -1)
        ex.close()
      }
      server.createContext("/repos/acme/builder/actions/workflows/android-build.yml/runs") { ex ->
        val b = """{"workflow_runs":[{"id":9001,"created_at":"2026-12-13T23:00:00Z"}]}""".toByteArray()
        ex.sendResponseHeaders(200, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }
      server.createContext("/repos/acme/builder/actions/workflows/android-build.yml") { ex ->
        val b = """{"name":"Android APK Build","state":"active"}""".toByteArray()
        ex.sendResponseHeaders(200, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }
      server.createContext("/repos/acme/builder/actions/runs/9001/jobs") { ex ->
        val b =
          """
          {
            "jobs": [{
              "steps": [
                {"name": "Set up JDK 17", "status": "completed", "conclusion": "success", "number": 1},
                {"name": "Build Debug APK", "status": "completed", "conclusion": "success", "number": 2},
                {"name": "Upload APK Artifact", "status": "completed", "conclusion": "success", "number": 3}
              ]
            }]
          }
          """.trimIndent().toByteArray()
        ex.sendResponseHeaders(200, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }
      server.createContext("/repos/acme/builder/actions/runs/9001/artifacts") { ex ->
        val b =
          """{"artifacts":[{"id":777,"name":"app-debug-apk","size_in_bytes":${apkPayload.size},"expired":false}]}"""
            .toByteArray()
        ex.sendResponseHeaders(200, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }
      server.createContext("/repos/acme/builder/actions/runs/9001") { ex ->
        val b =
          """{"id":9001,"status":"completed","conclusion":"success","html_url":"https://github.com/acme/builder/actions/runs/9001"}"""
            .toByteArray()
        ex.sendResponseHeaders(200, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }
      server.createContext("/repos/acme/builder/actions/artifacts/777/zip") { ex ->
        ex.sendResponseHeaders(200, artifactZip.size.toLong())
        ex.responseBody.use { it.write(artifactZip) }
      }
      server.createContext("/repos/acme/builder/contents/.github/workflows/android-build.yml") { ex ->
        if (ex.requestMethod.equals("GET", ignoreCase = true)) {
          val b = """{"message":"Not Found"}""".toByteArray()
          ex.sendResponseHeaders(404, b.size.toLong())
          ex.responseBody.use { it.write(b) }
        } else {
          val b = """{"content":{"path":".github/workflows/android-build.yml"}}""".toByteArray()
          ex.sendResponseHeaders(201, b.size.toLong())
          ex.responseBody.use { it.write(b) }
        }
      }
      server.createContext("/repos/acme/builder") { ex ->
        val b = """{"full_name":"acme/builder","permissions":{"push":true}}""".toByteArray()
        ex.sendResponseHeaders(200, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }
      server.start()

      try {
        val baseUrl = "http://127.0.0.1:${server.address.port}"
        val ghClient = GitHubApiClient(apiBaseUrl = baseUrl)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vault = SecureVaultRepository(context, TestAesGcmCryptoEngine()) { null }

        // Save initial working configuration
        val initialCfg =
          GitHubConfig(
            personalAccessToken = "good_initial_token",
            repositoryUri = "https://github.com/acme/builder",
            repositoryOwner = "acme",
            repositoryName = "builder",
            branchName = "main",
            storageUri = "https://github.com/acme/builder/tree/main",
            workflowUri = "android-build.yml",
            source = ConfigSource.USER_CONFIGURED,
            lastValidatedEpochMs = System.currentTimeMillis(),
          )
        vault.saveGitHubConfig(initialCfg)

        // Failed replacement must preserve initial config
        val badTest = ghClient.testTokenConnection("bad_token")
        assertTrue(badTest is GitHubValidationResult.Invalid)
        assertEquals("good_initial_token", vault.getGitHubConfig()?.personalAccessToken)

        // Owner/repo shorthand parsing
        val parsedShort = GitHubConfig.parseOwnerAndRepo("acme/builder")
        assertEquals("acme" to "builder", parsedShort)

        // Successful validation + auto-workflow provisioning + replacement
        assertTrue(ghClient.testTokenConnection("new_good_token") is GitHubValidationResult.Valid)
        val autoProvision =
          ghClient.ensureRepoAndWorkflowReady(
            token = "new_good_token",
            owner = "acme",
            repo = "builder",
            branch = "main",
            workflowFileName = "android-build.yml",
            workflowYaml = ProjectScaffolder.generateGitHubActionsWorkflowYaml(),
          )
        assertTrue(autoProvision is GitHubValidationResult.Valid)
        assertTrue(ghClient.validateRepository("new_good_token", "acme", "builder", "main") is GitHubValidationResult.Valid)
        assertTrue(ghClient.validateWorkflow("new_good_token", "acme", "builder", "android-build.yml") is GitHubValidationResult.Valid)

        val replacedCfg = initialCfg.copy(personalAccessToken = "new_good_token")
        vault.saveGitHubConfig(replacedCfg)
        assertEquals("new_good_token", vault.getGitHubConfig()?.personalAccessToken)
        assertNotEquals("good_initial_token", vault.getGitHubConfig()?.personalAccessToken)

        // Upload + Dispatch + Monitor + Artifact Retrieval + Real Download
        val files = ProjectScaffolder.createProjectFiles("CloudDemo", "com.cloud.demo", ProjectMode.SINGLE_JAVA)
        val commitSha = ghClient.uploadProjectCommit(replacedCfg, files, "Test commit").getOrThrow()
        assertEquals("new_commit_sha", commitSha)

        assertTrue(ghClient.triggerWorkflowDispatch(replacedCfg, "CloudDemo").isSuccess)
        val run = ghClient.getWorkflowRunDetails(replacedCfg, 9001L).getOrThrow()
        val stages = GitHubApiClient.mapRunSnapshotToMonitorStages(run, uploadDone = true)
        assertEquals(StageState.COMPLETED, stages.uploadStatus)
        assertEquals(StageState.COMPLETED, stages.dependencyInstallation)
        assertEquals(StageState.COMPLETED, stages.apkGeneration)
        assertEquals(StageState.COMPLETED, stages.artifactUpload)
        assertEquals(StageState.COMPLETED, stages.buildCompletion)

        val artifacts = ghClient.fetchRunArtifacts(replacedCfg, 9001L, run.htmlUrl).getOrThrow()
        assertEquals(1, artifacts.size)
        assertEquals(777L, artifacts.first().artifactId)

        val outDir = File(context.cacheDir, "test_apks")
        val downloadedApk =
          ghClient.downloadAndExtractApkArtifact(replacedCfg, 777L, outDir, "CloudDemo.apk").getOrThrow()
        assertTrue(downloadedApk.exists())
        assertEquals("PK_FAKE_APK_BINARY_CONTENT", downloadedApk.readText())
      } finally {
        server.stop(0)
      }
    }

  @Test
  fun `gemini paginated discovery ranking automatic fallback 404 429 403 and clean error messages`() =
    runBlocking {
      val attemptedModels = mutableListOf<String>()
      val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
      server.createContext("/v1beta/models") { ex ->
        val query = ex.requestURI.query.orEmpty()
        if (query.contains("key=bad-key-403")) {
          val err = """{"error":{"code":403,"message":"API key invalid or forbidden"}}""".toByteArray()
          ex.sendResponseHeaders(403, err.size.toLong())
          ex.responseBody.use { it.write(err) }
          return@createContext
        }
        if (query.contains("key=empty-key")) {
          val empty =
            """
            {
              "models": [
                {
                  "name": "models/text-embedding-004",
                  "displayName": "Text Embedding 004",
                  "supportedGenerationMethods": ["embedContent"]
                }
              ]
            }
            """.trimIndent().toByteArray()
          ex.sendResponseHeaders(200, empty.size.toLong())
          ex.responseBody.use { it.write(empty) }
          return@createContext
        }

        val json =
          if (!query.contains("pageToken=page2")) {
            """
            {
              "models": [
                {
                  "name": "models/gemini-embedding-001",
                  "displayName": "Gemini Embedding",
                  "supportedGenerationMethods": ["embedContent"]
                },
                {
                  "name": "models/gemini-2.5-flash-preview-tts",
                  "displayName": "Gemini 2.5 Flash TTS",
                  "supportedGenerationMethods": ["generateContent"]
                },
                {
                  "name": "models/gemini-3.0-pro-preview",
                  "displayName": "Gemini 3.0 Pro Preview",
                  "supportedGenerationMethods": ["generateContent"]
                },
                {
                  "name": "models/gemini-2.5-flash",
                  "displayName": "Gemini 2.5 Flash",
                  "supportedGenerationMethods": ["generateContent"]
                }
              ],
              "nextPageToken": "page2"
            }
            """.trimIndent()
          } else {
            """
            {
              "models": [
                {
                  "name": "models/gemini-3.5-flash",
                  "displayName": "Gemini 3.5 Flash",
                  "supportedGenerationMethods": ["generateContent"]
                },
                {
                  "name": "models/gemini-2.0-flash",
                  "displayName": "Gemini 2.0 Flash",
                  "supportedGenerationMethods": ["generateContent"]
                },
                {
                  "name": "models/imagen-3.0-generate-002",
                  "displayName": "Imagen 3",
                  "supportedGenerationMethods": ["generateContent"]
                }
              ]
            }
            """.trimIndent()
          }
        val b = json.toByteArray()
        ex.sendResponseHeaders(200, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }

      server.createContext("/v1beta/models/gemini-3.5-flash:generateContent") { ex ->
        val err = """{"error":{"code":404,"message":"This model is no longer available to new users."}}""".toByteArray()
        ex.sendResponseHeaders(404, err.size.toLong())
        ex.responseBody.use { it.write(err) }
      }
      server.createContext("/v1beta/models/gemini-2.5-flash:generateContent") { ex ->
        val err = """{"error":{"code":429,"message":"Quota exceeded"}}""".toByteArray()
        ex.sendResponseHeaders(429, err.size.toLong())
        ex.responseBody.use { it.write(err) }
      }
      server.createContext("/v1beta/models/gemini-2.0-flash:generateContent") { ex ->
        val ok =
          """{"candidates":[{"content":{"parts":[{"text":"OK"}]}}],"usageMetadata":{"promptTokenCount":5,"candidatesTokenCount":2}}"""
            .toByteArray()
        ex.sendResponseHeaders(200, ok.size.toLong())
        ex.responseBody.use { it.write(ok) }
      }
      server.start()

      try {
        val client = GeminiApiClient(baseUrl = "http://127.0.0.1:${server.address.port}/v1beta")

        // 1. Pagination + filtering + newest stable before preview ranking
        val res = client.discoverModels("valid-key")
        assertTrue(res is GeminiDiscoveryResult.Success)
        val rankedIds = (res as GeminiDiscoveryResult.Success).models.map { it.id }
        assertEquals(
          listOf("gemini-3.5-flash", "gemini-2.5-flash", "gemini-2.0-flash", "gemini-3.0-pro-preview"),
          rankedIds,
        )

        // JSON cache round-trip preserves order & version metadata
        val cachedJson = DiscoveredGeminiModel.listToJson((res).models)
        val restored = DiscoveredGeminiModel.listFromJson(cachedJson)
        assertEquals(rankedIds, restored.map { it.id })
        assertTrue(restored.last().isPreview)

        // 2. Automatic fallback: 404 (gemini-3.5-flash) -> 429 (gemini-2.5-flash) -> 200 (gemini-2.0-flash)
        val genRes =
          client.generateContentWithFallback(
            apiKey = "valid-key",
            rankedModelIds = rankedIds,
            systemInstruction = "Be concise",
            userPrompt = "Hi",
            onAttemptingModel = { attemptedModels.add(it) },
          )
        assertTrue(genRes is GeminiGenerationResult.Success)
        assertEquals("gemini-2.0-flash", (genRes as GeminiGenerationResult.Success).modelUsed)
        assertEquals(listOf("gemini-3.5-flash", "gemini-2.5-flash", "gemini-2.0-flash"), attemptedModels)
        assertTrue(client.isModelUnavailableForSession("gemini-3.5-flash"))
        assertTrue(client.isModelUnavailableForSession("gemini-2.5-flash"))

        // Second call skips session-unavailable models immediately
        val secondAttempts = mutableListOf<String>()
        val genRes2 =
          client.generateContentWithFallback(
            apiKey = "valid-key",
            rankedModelIds = rankedIds,
            systemInstruction = "Be concise",
            userPrompt = "Hi again",
            onAttemptingModel = { secondAttempts.add(it) },
          )
        assertTrue(genRes2 is GeminiGenerationResult.Success)
        assertEquals(listOf("gemini-2.0-flash"), secondAttempts)

        // 3. Human-readable errors (no raw JSON braces) for 403 & empty filtered list
        val err403 = client.discoverModels("bad-key-403") as GeminiDiscoveryResult.Failure
        assertFalse(err403.message.contains("{"))
        assertTrue(err403.message.contains("API key", ignoreCase = true))

        val emptyErr = client.discoverModels("empty-key") as GeminiDiscoveryResult.Failure
        assertTrue(emptyErr.message.contains("No text or chat Gemini models", ignoreCase = true))
      } finally {
        server.stop(0)
      }
    }
}
