package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiCodeValidator
import com.example.ai.AiCodingAction
import com.example.ai.AiProviderClient
import com.example.ai.ChangeKind
import com.example.ai.DiffLineType
import com.example.ai.GeminiCodingEngine
import com.example.ai.ProposedFileChange
import com.example.data.db.NebulaDatabase
import com.example.github.BuildLogParser
import com.example.github.ErrorCategory
import com.example.github.GitHubApiClient
import com.example.project.LauncherIconGenerator
import com.example.project.ProgrammingLanguage
import com.example.project.ProjectCreationConfig
import com.example.project.ProjectFile
import com.example.project.ProjectInsightsEngine
import com.example.project.ProjectMode
import com.example.project.ProjectRepository
import com.example.project.ProjectScaffolder
import com.example.project.ProjectTemplate
import com.example.project.SdkCatalogRepository
import com.example.security.AiProviderKind
import com.example.security.GitHubConfig
import com.example.ui.editor.CodeEditorHelpers
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NebulaIdeV2Test {

  @Test
  fun `room MIGRATION_1_2 preserves existing build history rows and initializes v2 tables`() =
    runBlocking {
      val context = ApplicationProvider.getApplicationContext<Context>()
      val dbName = "nebula_migration_test_${System.currentTimeMillis()}.db"
      context.deleteDatabase(dbName)

      // Create v1 SQLite database manually with an existing build_history row
      val v1Helper =
        object : SQLiteOpenHelper(context, dbName, null, 1) {
          override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
              """
              CREATE TABLE build_history (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                projectId TEXT NOT NULL,
                projectName TEXT NOT NULL,
                packageName TEXT NOT NULL,
                versionName TEXT NOT NULL,
                workflowRunId INTEGER NOT NULL,
                status TEXT NOT NULL,
                conclusion TEXT NOT NULL,
                artifactId INTEGER NOT NULL,
                artifactName TEXT NOT NULL,
                artifactSizeBytes INTEGER NOT NULL,
                localApkPath TEXT NOT NULL,
                webRunUrl TEXT NOT NULL,
                logSummary TEXT NOT NULL,
                timestampMs INTEGER NOT NULL
              )
              """.trimIndent(),
            )
            db.execSQL(
              """
              INSERT INTO build_history
              (projectId, projectName, packageName, versionName, workflowRunId, status, conclusion, artifactId, artifactName, artifactSizeBytes, localApkPath, webRunUrl, logSummary, timestampMs)
              VALUES
              ('p1', 'LegacyApp', 'com.legacy.app', '1.0', 42, 'completed', 'success', 99, 'app-debug', 12345, '', 'https://github.com/a/b/actions/runs/42', 'OK', 1700000000000)
              """.trimIndent(),
            )
          }

          override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
      v1Helper.writableDatabase.close()

      // Open with Room v2 + MIGRATION_1_2
      val migratedDb =
        Room.databaseBuilder(context, NebulaDatabase::class.java, dbName)
          .addMigrations(NebulaDatabase.MIGRATION_1_2)
          .allowMainThreadQueries()
          .build()

      try {
        val builds = migratedDb.buildHistoryDao().observeAllBuilds().first()
        assertEquals(1, builds.size)
        assertEquals("LegacyApp", builds.first().projectName)
        assertEquals(42L, builds.first().workflowRunId)
        assertEquals("debug", builds.first().buildVariant)

        // Verify v2 tables work seamlessly
        migratedDb.ideV2Dao().insertSnippets(ProjectInsightsEngine.defaultSnippets())
        assertTrue(migratedDb.ideV2Dao().countSnippets() >= 3)
      } finally {
        migratedDb.close()
        context.deleteDatabase(dbName)
      }
    }

  @Test
  fun `sdk catalog XML parsing and compatibility rules work accurately`() {
    val sampleXml =
      """
      <sdk-repository>
        <remotePackage path="platforms;android-36"><revision><major>1</major></revision></remotePackage>
        <remotePackage path="platforms;android-35"><revision><major>1</major></revision></remotePackage>
        <remotePackage path="platforms;android-24"><revision><major>1</major></revision></remotePackage>
        <remotePackage path="build-tools;36.0.0"></remotePackage>
      </sdk-repository>
      """.trimIndent()
    val parsed = SdkCatalogRepository.parseSdkRepositoryXml(sampleXml)
    assertEquals(listOf(36, 35, 24), parsed.map { it.apiLevel })
    assertTrue(parsed.first { it.apiLevel == 36 }.isRecommended)
    assertFalse(parsed.first { it.apiLevel == 24 }.isPreinstalledOnCloudRunner)

    // Invalid combination: minSdk > targetSdk
    val errs = SdkCatalogRepository.validateSdkCombination(minSdk = 34, compileSdk = 35, targetSdk = 30)
    assertTrue(errs.any { it.isError })

    // Valid custom SDK where compileSdk == 37 triggers cloud auto-install notice without blocking
    val notices = SdkCatalogRepository.validateSdkCombination(minSdk = 24, compileSdk = 37, targetSdk = 37)
    assertFalse(notices.any { it.isError })
    assertTrue(notices.any { it.message.contains("Actions", ignoreCase = true) })
  }

  @Test
  fun `kotlin project templates, adaptive app icon generation, binary git commit, and insights engine`() =
    runBlocking {
      val context = ApplicationProvider.getApplicationContext<Context>()
      val repo = ProjectRepository(context)

      // Generate sample PNG bytes in memory
      val srcBitmap = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
      Canvas(srcBitmap).drawColor(Color.CYAN)
      val pngBytes =
        ByteArrayOutputStream().use { bos ->
          srcBitmap.compress(Bitmap.CompressFormat.PNG, 100, bos)
          bos.toByteArray()
        }

      val generatedIcon = LauncherIconGenerator.generateFromPngBytes(pngBytes, "#0A0F1D", 1.1f)
      assertNotNull(generatedIcon)
      assertTrue(generatedIcon!!.files.any { it.relativePath == "app/src/main/res/drawable/ic_launcher_foreground.png" && it.isBinary })
      assertTrue(generatedIcon.files.any { it.relativePath == "app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml" })
      assertTrue(generatedIcon.files.any { it.relativePath == "app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png" && it.isBinary })

      val kotlinProj =
        repo.createProject(
          config =
            ProjectCreationConfig(
              name = "NebulaWeather",
              packageName = "com.weather.nebula",
              applicationId = "com.weather.nebula",
              mode = ProjectMode.FULL_PROJECT,
              language = ProgrammingLanguage.KOTLIN,
              template = ProjectTemplate.API_CLIENT,
              minSdk = 24,
              compileSdk = 36,
              targetSdk = 36,
            ),
          iconResources = generatedIcon,
        )

      assertEquals(ProgrammingLanguage.KOTLIN, kotlinProj.programmingLanguage)
      assertTrue(kotlinProj.hasCustomIcon)
      assertTrue(kotlinProj.files.any { it.relativePath.endsWith("MainActivity.kt") })
      // Must have removed conflicting ic_launcher_foreground.xml when ic_launcher_foreground.png is present
      assertFalse(kotlinProj.files.any { it.relativePath == "app/src/main/res/drawable/ic_launcher_foreground.xml" })
      assertNotNull(repo.loadProjectIconPreviewBytes(kotlinProj.id))

      // Verify all templates generate valid projects
      ProjectTemplate.entries.forEach { tpl ->
        val files =
          ProjectScaffolder.createProjectFiles(
            ProjectCreationConfig(
              name = "Tpl${tpl.name}",
              packageName = "com.tpl.app",
              applicationId = "com.tpl.app",
              language = if (tpl == ProjectTemplate.JAVA_APP) ProgrammingLanguage.JAVA else ProgrammingLanguage.KOTLIN,
              template = tpl,
            ),
          )
        assertTrue("Template $tpl should produce MainActivity", files.any { it.fileName.startsWith("MainActivity.") })
      }

      // Insights Engine: Health score, symbols, dependencies, permissions, search
      val health = ProjectInsightsEngine.computeHealthReport(kotlinProj)
      assertTrue("Health score should be high for clean project", health.score >= 80)
      assertTrue(ProjectInsightsEngine.inspectDependencies(kotlinProj).isNotEmpty())
      assertTrue(ProjectInsightsEngine.inspectManifestPermissions(kotlinProj).isNotEmpty())
      assertTrue(ProjectInsightsEngine.extractProjectSymbols(kotlinProj).any { it.name == "MainActivity" })
      assertTrue(ProjectInsightsEngine.searchAcrossProject(kotlinProj, "MainActivity").isNotEmpty())

      // Verify GitHub binary blob commit payload preserves base64 PNG content
      val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
      var sawBinaryBlob = false
      server.createContext("/repos/u/r/git/ref/heads/main") { ex ->
        val b = """{"object":{"sha":"c1"}}""".toByteArray()
        ex.sendResponseHeaders(200, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }
      server.createContext("/repos/u/r/git/commits/c1") { ex ->
        val b = """{"tree":{"sha":"t1"}}""".toByteArray()
        ex.sendResponseHeaders(200, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }
      server.createContext("/repos/u/r/git/blobs") { ex ->
        val reqBody = ex.requestBody.bufferedReader().readText()
        if (reqBody.contains("iVBOR")) sawBinaryBlob = true // PNG magic header in base64
        val b = """{"sha":"b1"}""".toByteArray()
        ex.sendResponseHeaders(201, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }
      server.createContext("/repos/u/r/git/trees") { ex ->
        val b = """{"sha":"t2"}""".toByteArray()
        ex.sendResponseHeaders(201, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }
      server.createContext("/repos/u/r/git/commits") { ex ->
        val b = """{"sha":"c2"}""".toByteArray()
        ex.sendResponseHeaders(201, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }
      server.createContext("/repos/u/r/git/refs/heads/main") { ex ->
        val b = """{"ref":"refs/heads/main"}""".toByteArray()
        ex.sendResponseHeaders(200, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }
      server.start()
      try {
        val gh = GitHubApiClient(apiBaseUrl = "http://127.0.0.1:${server.address.port}")
        val cfg = GitHubConfig(personalAccessToken = "tok", repositoryOwner = "u", repositoryName = "r", branchName = "main")
        val commitRes = gh.uploadProjectCommit(cfg, kotlinProj.files, "Upload binary icon test")
        assertTrue(commitRes.isSuccess)
        assertTrue("PNG binary icon base64 must be uploaded in Git blob", sawBinaryBlob)
      } finally {
        server.stop(0)
      }
    }

  @Test
  fun `ai auto-discovery across providers, honest paid reporting, sse streaming, and validator`() =
    runBlocking {
      val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
      // 1. OpenRouter mock with 1 free coding model & 1 paid model
      server.createContext("/openrouter/models") { ex ->
        val b =
          """
          {
            "data": [
              {"id":"qwen/qwen-2.5-coder-32b-instruct:free","name":"Qwen 2.5 Coder Free","context_length":32768,"pricing":{"prompt":"0","completion":"0"}},
              {"id":"anthropic/claude-sonnet-4","name":"Claude Sonnet 4","context_length":200000,"pricing":{"prompt":"0.000003","completion":"0.000015"}}
            ]
          }
          """.trimIndent().toByteArray()
        ex.sendResponseHeaders(200, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }
      // 2. Paid-only OpenAI-compatible mock -> must honestly say no free model available
      server.createContext("/paidonly/models") { ex ->
        val b =
          """
          {
            "data": [
              {"id":"gpt-4o","name":"GPT-4o","pricing":{"prompt":"0.000005"}}
            ]
          }
          """.trimIndent().toByteArray()
        ex.sendResponseHeaders(200, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }
      // 3. Gemini SSE streaming mock
      server.createContext("/v1beta/models/gemini-2.5-flash:streamGenerateContent") { ex ->
        val ssePayload =
          """
          data: {"candidates":[{"content":{"parts":[{"text":"{\"explanation\":\"Updated Activity\",\"changes\":[{\"path\":\"app/src/main/java/com/a/MainActivity.kt\","}]}}]}
          
          data: {"candidates":[{"content":{"parts":[{"text":"\"kind\":\"MODIFIED\",\"summary\":\"Add greeting\",\"content\":\"package com.a\nclass MainActivity {}\"}]}"}]}}],"usageMetadata":{"promptTokenCount":40,"candidatesTokenCount":25}}
          
          """.trimIndent().toByteArray()
        ex.responseHeaders.add("Content-Type", "text/event-stream")
        ex.sendResponseHeaders(200, ssePayload.size.toLong())
        ex.responseBody.use { it.write(ssePayload) }
      }
      server.start()

      try {
        val base = "http://127.0.0.1:${server.address.port}"
        val client =
          AiProviderClient(
            geminiBaseUrl = "$base/v1beta",
            openRouterBaseUrl = "$base/openrouter",
          )

        // OpenRouter auto-selects the free coding model
        val orRes = client.discoverAndAutoSelect("sk-or-v1-test123", AiProviderKind.OPENROUTER).getOrThrow()
        assertEquals("qwen/qwen-2.5-coder-32b-instruct:free", orRes.selectedModel?.id)
        assertFalse(orRes.noFreeModelAvailable)

        // Paid-only provider reports noFreeModelAvailable truthfully
        val paidRes =
          client.discoverAndAutoSelect(
            apiKey = "sk-paidtest",
            providerOverride = AiProviderKind.OPENAI_COMPATIBLE,
            customOpenAiBaseUrl = "$base/paidonly",
          ).getOrThrow()
        assertTrue(paidRes.noFreeModelAvailable)
        assertEquals(null, paidRes.selectedModel)

        // Streaming engine + Pre-apply validator
        val engine = GeminiCodingEngine(com.example.ai.GeminiApiClient(), client)
        val project =
          ProjectRepository(ApplicationProvider.getApplicationContext()).createProject(
            ProjectCreationConfig(name = "StreamTest", packageName = "com.a", applicationId = "com.a"),
          )
        val chunks = mutableListOf<String>()
        val streamRes =
          engine.runStreamingCodingTask(
            provider = AiProviderKind.GOOGLE_GEMINI,
            apiKey = "AIzaTestKey",
            candidateModelIds = listOf("gemini-2.5-flash"),
            customBaseUrl = "$base/paidonly",
            action = AiCodingAction.GENERATE_CODE,
            userInstruction = "Update MainActivity",
            project = project,
            activeFilePath = project.mainActivityPath,
            onStreamChunk = { partial, _ -> chunks.add(partial) },
          )
        assertTrue(streamRes.isSuccess)
        assertTrue(chunks.isNotEmpty())
        assertEquals(1, streamRes.getOrThrow().proposedChanges.size)
        assertNotNull(streamRes.getOrThrow().validationReport)

        // Pre-apply validator rejects path traversal & computes clean line diff
        val unsafeValidation =
          AiCodeValidator.validateProposedChanges(
            project,
            listOf(ProposedFileChange("../secret", null, "hack", "bad", ChangeKind.NEW)),
          )
        assertFalse(unsafeValidation.isReadyToApply)

        val diff = AiCodeValidator.computeLineDiff("line1\nline2", "line1\nline2_mod\nline3")
        assertTrue(diff.any { it.type == DiffLineType.REMOVED && it.text == "line2" })
        assertTrue(diff.any { it.type == DiffLineType.ADDED && it.text == "line3" })
      } finally {
        server.stop(0)
      }
    }

  @Test
  fun `build log parser extracts categorized errors, stack traces, and editor code helpers work`() {
    val rawLogs =
      """
      === 1_Compile Release.txt ===
      2026-12-14T10:00:01Z e: file:///work/app/src/main/java/com/demo/MainActivity.kt:14:9 Unresolved reference 'missingFn'.
      2026-12-14T10:00:02Z app/src/main/java/com/demo/Helper.java:8: error: ';' expected
      2026-12-14T10:00:03Z app/src/main/res/layout/activity_main.xml:5: error: resource color/missing_bg not found.
      2026-12-14T10:00:04Z Could not resolve com.fake:missing:1.0.0.
      2026-12-14T10:00:05Z Failed to find target with hash string 'android-39'
      2026-12-14T10:00:06Z > Task :app:compileDebugKotlin FAILED
      Caused by: java.lang.IllegalStateException: Build failed
          at com.android.build.Task.run(Task.java:42)
      """.trimIndent()

    val parsed = BuildLogParser.parseBuildLogs(rawLogs)
    assertTrue(parsed.any { it.category == ErrorCategory.KOTLIN && it.lineNumber == 14 })
    assertTrue(parsed.any { it.category == ErrorCategory.JAVA && it.lineNumber == 8 })
    assertTrue(parsed.any { it.category == ErrorCategory.XML && it.lineNumber == 5 })
    assertTrue(parsed.any { it.category == ErrorCategory.DEPENDENCY })
    assertTrue(parsed.any { it.category == ErrorCategory.SDK })
    assertTrue(BuildLogParser.formatAllErrorsForCopy(parsed).contains("Kotlin"))
    assertTrue(BuildLogParser.extractStackTraces(rawLogs).contains("IllegalStateException"))

    val json = BuildLogParser.toJson(parsed)
    val restored = BuildLogParser.fromJson(json)
    assertEquals(parsed.size, restored.size)

    // Gradle file/line + ::error annotation + raw fallback + 2-before/2-after code snippet extraction
    val gradleAndAnnotationLogs =
      """
      Build file '/home/runner/work/app/repo/app/build.gradle.kts' line: 4
      * What went wrong:
      > Could not compile build file.
      ::error file=app/src/main/java/com/demo/MainActivity.kt,line=4,col=7::Broken call
      """.trimIndent()
    val parsedGradle = BuildLogParser.parseBuildLogs(gradleAndAnnotationLogs)
    assertTrue(parsedGradle.any { it.category == ErrorCategory.GRADLE && it.filePath == "app/build.gradle.kts" && it.lineNumber == 4 })
    assertTrue(parsedGradle.any { it.filePath == "app/src/main/java/com/demo/MainActivity.kt" && it.lineNumber == 4 && it.columnNumber == 7 })

    val rawFallback = BuildLogParser.parseBuildLogs("Random unexpected crash without file or line info")
    assertEquals(1, rawFallback.size)
    assertTrue(rawFallback.first().message.contains("Random unexpected crash"))

    // Exit code 1 noise must be suppressed whenever real Gradle/AAPT2 errors exist
    val realPlusExitCodeLogs =
      """
      2026-12-14T18:00:01Z /home/runner/work/repo/app/src/main/AndroidManifest.xml:10:5-20:19: AAPT: error: attribute android:name not found.
      2026-12-14T18:00:02Z * What went wrong:
      2026-12-14T18:00:03Z Execution failed for task ':app:processDebugResources'.
      2026-12-14T18:00:04Z > Android resource linking failed
      2026-12-14T18:00:05Z ##[error]Process completed with exit code 1.
      """.trimIndent()
    val suppressedParsed = BuildLogParser.parseBuildLogs(realPlusExitCodeLogs)
    assertFalse(suppressedParsed.any { it.message.contains("Process completed with exit code") })
    assertTrue(suppressedParsed.any { it.filePath == "app/src/main/AndroidManifest.xml" && it.lineNumber == 10 })
    assertTrue(suppressedParsed.any { it.message.contains("Execution failed for task") || it.message.contains("Android resource linking failed") })

    val projectFiles =
      listOf(
        ProjectFile(
          relativePath = "app/src/main/java/com/demo/MainActivity.kt",
          content = "line1\nline2\nline3\nline4Broken()\nline5\nline6\nline7",
        ),
      )
    val snippet = BuildLogParser.extractCodeSnippet(projectFiles, "app/src/main/java/com/demo/MainActivity.kt", 4, contextLines = 2)
    assertEquals(listOf(2, 3, 4, 5, 6), snippet.map { it.lineNumber })
    assertEquals(4, snippet.single { it.isErrorLine }.lineNumber)

    val workflowYaml = ProjectScaffolder.generateGitHubActionsWorkflowYaml()
    assertTrue(workflowYaml.contains("if: failure()"))
    assertTrue(workflowYaml.contains("::error file="))
    assertFalse(Regex("gemini-[0-9]|models/gemini").containsMatchIn(workflowYaml))

    // Code folding & bracket matching helper check
    val code = "class Demo {\n  fun hello() {\n    println(\"hi\")\n  }\n}"
    val folds = CodeEditorHelpers.findFoldableRegions(code)
    assertEquals(2, folds.size)
    val match = CodeEditorHelpers.findMatchingBracket(code, code.indexOf('{'))
    assertNotNull(match)
    assertEquals(1, match!!.openLine)
    assertEquals(5, match.closeLine)
  }

  @Test
  fun `github upload and dispatch isolate cloud projects via subpath override and stage mapper distinguishes dispatch vs build failure`() =
    runBlocking {
      val uploadedPaths = mutableMapOf<String, Boolean>()
      var dispatchedProjectPath = ""
      val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
      server.createContext("/repos/u/r/git/ref/heads/main") { ex ->
        val b = """{"object":{"sha":"c1"}}""".toByteArray()
        ex.sendResponseHeaders(200, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }
      server.createContext("/repos/u/r/git/commits/c1") { ex ->
        val b = """{"tree":{"sha":"t1"}}""".toByteArray()
        ex.sendResponseHeaders(200, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }
      server.createContext("/repos/u/r/git/blobs") { ex ->
        val b = """{"sha":"b1"}""".toByteArray()
        ex.sendResponseHeaders(201, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }
      server.createContext("/repos/u/r/git/trees/t1") { ex ->
        val b = """{"tree":[{"path":"nebula_projects/demo/old_stale.txt","type":"blob","sha":"s1"}]}""".toByteArray()
        ex.sendResponseHeaders(200, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }
      server.createContext("/repos/u/r/git/trees") { ex ->
        val bodyText = ex.requestBody.bufferedReader().readText()
        val treeArr = org.json.JSONObject(bodyText).getJSONArray("tree")
        for (i in 0 until treeArr.length()) {
          val entry = treeArr.getJSONObject(i)
          uploadedPaths[entry.getString("path")] = entry.isNull("sha")
        }
        val b = """{"sha":"t2"}""".toByteArray()
        ex.sendResponseHeaders(201, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }
      server.createContext("/repos/u/r/git/commits") { ex ->
        val b = """{"sha":"c2"}""".toByteArray()
        ex.sendResponseHeaders(201, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }
      server.createContext("/repos/u/r/git/refs/heads/main") { ex ->
        val b = """{"ref":"refs/heads/main"}""".toByteArray()
        ex.sendResponseHeaders(200, b.size.toLong())
        ex.responseBody.use { it.write(b) }
      }
      server.createContext("/repos/u/r/actions/workflows/android-build.yml/dispatches") { ex ->
        val bodyText = ex.requestBody.bufferedReader().readText()
        dispatchedProjectPath = org.json.JSONObject(bodyText).getJSONObject("inputs").getString("project_path")
        ex.sendResponseHeaders(204, -1)
        ex.close()
      }
      server.start()

      try {
        val gh = GitHubApiClient(apiBaseUrl = "http://127.0.0.1:${server.address.port}")
        val cfg = GitHubConfig(personalAccessToken = "tok", repositoryOwner = "u", repositoryName = "r", branchName = "main", workflowUri = "android-build.yml")
        val files = listOf(ProjectFile("settings.gradle", "include ':app'"))

        val commitRes = gh.uploadProjectCommit(cfg, files, "Isolated upload", subPathOverride = "nebula_projects/demo")
        assertTrue(commitRes.isSuccess)
        assertEquals(false, uploadedPaths["nebula_projects/demo/settings.gradle"])
        assertEquals(true, uploadedPaths["nebula_projects/demo/old_stale.txt"])

        val dispatchRes = gh.triggerWorkflowDispatch(cfg, "Demo", 36, "debug", projectPathOverride = "nebula_projects/demo")
        assertTrue(dispatchRes.isSuccess)
        assertEquals("nebula_projects/demo", dispatchedProjectPath)

        val failedSnap =
          com.example.github.GitHubRunSnapshot(
            runId = 55L,
            status = "completed",
            conclusion = "failure",
            htmlUrl = "https://github.com/u/r/actions/runs/55",
            steps =
              listOf(
                com.example.github.GitHubWorkflowStep("Checkout repository", "completed", "success", 1),
                com.example.github.GitHubWorkflowStep("Build Debug APK", "completed", "failure", 2),
              ),
          )
        val stages = GitHubApiClient.mapRunSnapshotToMonitorStages(failedSnap, uploadDone = true)
        assertEquals(com.example.github.StageState.COMPLETED, stages.workflowStatus)
        assertEquals(com.example.github.StageState.FAILED, stages.apkGeneration)
        assertEquals(com.example.github.StageState.FAILED, stages.buildCompletion)
      } finally {
        server.stop(0)
      }
    }

  @Test
  fun `huge 6000-line Java MainActivity validates without false semicolon errors and multi-line return chains pass`() {
    val hugeBody =
      buildString {
        appendLine("package com.samim.aiteacherpro;")
        appendLine()
        appendLine("import android.app.Activity;")
        appendLine("import android.os.Bundle;")
        appendLine("import android.widget.TextView;")
        appendLine()
        appendLine("public class MainActivity extends Activity {")
        appendLine("    private String buildGreeting() {")
        appendLine("        return new StringBuilder()")
        appendLine("            .append(\"Hello\")")
        appendLine("            .append(\" World\")")
        appendLine("            .toString();")
        appendLine("    }")
        appendLine("    @Override protected void onCreate(Bundle savedInstanceState) {")
        appendLine("        super.onCreate(savedInstanceState);")
        for (i in 1..6000) {
          appendLine("        String item$i = \"entry-$i\";")
        }
        appendLine("        TextView tv = new TextView(this);")
        appendLine("        tv.setText(buildGreeting());")
        appendLine("        setContentView(tv);")
        appendLine("    }")
        appendLine("}")
      }

    val javaFile = ProjectFile("app/src/main/java/com/samim/aiteacherpro/MainActivity.java", hugeBody)
    val diagnostics = ProjectScaffolder.analyzeFile(javaFile)
    assertFalse(
      diagnostics.any {
        it.message.contains("Expected ';'") ||
          it.severity == com.example.project.DiagnosticSeverity.ERROR
      },
    )

    val project =
      com.example.project.AndroidProject(
        id = "huge-java",
        name = "AiTeacherPro",
        packageName = "com.samim.aiteacherpro",
        mode = ProjectMode.FULL_PROJECT,
        programmingLanguage = ProgrammingLanguage.JAVA,
        files =
          ProjectScaffolder.createProjectFiles(
            ProjectCreationConfig(
              name = "AiTeacherPro",
              packageName = "com.samim.aiteacherpro",
              applicationId = "com.samim.aiteacherpro",
              language = ProgrammingLanguage.JAVA,
              initialFiles = listOf(javaFile),
            ),
          ),
      )
    val blockers = ProjectScaffolder.validateProject(project)
    assertTrue("Expected zero validation blockers for valid 6000-line Java project, got: $blockers", blockers.isEmpty())
    assertTrue(CodeEditorHelpers.countLines(hugeBody) >= 6015)
  }

  @Test
  fun `dedicated phone storage folder mirrors project files and syncs external modifications two-way`() =
    runBlocking {
      val context = ApplicationProvider.getApplicationContext<Context>()
      val repo = ProjectRepository(context)
      val project =
        repo.createProject(
          ProjectCreationConfig(
            name = "External Sync Demo",
            packageName = "com.demo.extsync",
            applicationId = "com.demo.extsync",
            language = ProgrammingLanguage.JAVA,
          ),
        )

      assertTrue(project.folderName.isNotBlank())
      val dedicatedDir = java.io.File(repo.externalProjectsRootDir, project.folderName)
      assertTrue(dedicatedDir.exists() && dedicatedDir.isDirectory)

      val extMain = java.io.File(dedicatedDir, "app/src/main/java/com/demo/extsync/MainActivity.java")
      assertTrue(extMain.exists())

      // Simulate external edit in phone storage with newer timestamp (> project.updatedAt + 1000ms)
      val modifiedContent = extMain.readText() + "\n// Modified externally on storage\n"
      extMain.writeText(modifiedContent)
      val futureTs = project.updatedAt + 5_000L
      extMain.setLastModified(futureTs)

      // Add a new helper file externally as well
      val extExtra = java.io.File(dedicatedDir, "app/src/main/java/com/demo/extsync/ExtraHelper.java")
      extExtra.parentFile?.mkdirs()
      extExtra.writeText("package com.demo.extsync;\npublic class ExtraHelper {}\n")
      extExtra.setLastModified(futureTs)

      val syncRes = repo.syncProjectWithExternalStorage(project)
      assertTrue(syncRes.updatedCount >= 1)
      assertTrue(syncRes.addedCount >= 1)
      val syncedMain =
        syncRes.project.files.first { it.relativePath == "app/src/main/java/com/demo/extsync/MainActivity.java" }
      assertTrue(syncedMain.content.contains("Modified externally on storage"))
      assertTrue(
        syncRes.project.files.any { it.relativePath == "app/src/main/java/com/demo/extsync/ExtraHelper.java" },
      )
    }

  @Test
  fun `custom compileSdk 38 updates Gradle config cleanly and passes project validation`() {
    val baseConfig =
      ProjectCreationConfig(
        name = "CustomSdkApp",
        packageName = "com.demo.customsdk",
        applicationId = "com.demo.customsdk",
        language = ProgrammingLanguage.KOTLIN,
        minSdk = 24,
        compileSdk = 36,
        targetSdk = 36,
      )
    val initialProject =
      com.example.project.AndroidProject(
        id = "sdk-test",
        name = baseConfig.name,
        packageName = baseConfig.packageName,
        mode = ProjectMode.FULL_PROJECT,
        minSdk = 24,
        compileSdk = 36,
        targetSdk = 36,
        files = ProjectScaffolder.createProjectFiles(baseConfig),
      )

    val upgraded = ProjectScaffolder.updateProjectGradleSdks(initialProject, minSdk = 26, compileSdk = 38, targetSdk = 37)
    assertEquals(38, upgraded.compileSdk)
    assertEquals(37, upgraded.targetSdk)
    assertEquals(26, upgraded.minSdk)

    val gradleContent = upgraded.files.first { it.relativePath == "app/build.gradle" }.content
    assertTrue(gradleContent.contains("compileSdk 38"))
    assertTrue(gradleContent.contains("targetSdk 37"))
    assertTrue(gradleContent.contains("minSdk 26"))
    assertTrue(ProjectScaffolder.validateProject(upgraded).isEmpty())
  }

  @Test
  fun `ai smart project architect parses blueprint json and scaffolds custom initialFiles`() =
    runBlocking {
      val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
      server.createContext("/v1beta/models/gemini-2.5-pro:streamGenerateContent") { ex ->
        val payload =
          """
          data: {"candidates":[{"content":{"parts":[{"text":"{\"name\":\"ExpenseBuddy\",\"packageName\":\"com.samim.expensebuddy\",\"language\":\"JAVA\",\"template\":\"JAVA_APP\",\"description\":\"Track daily expenses cleanly\",\"minSdk\":24,\"compileSdk\":37,\"targetSdk\":36,\"summary\":\"Created Java MainActivity and layout\",\"files\":[{\"path\":\"app/src/main/java/com/samim/expensebuddy/MainActivity.java\",\"content\":\"package com.samim.expensebuddy;\nimport android.app.Activity;\nimport android.os.Bundle;\npublic class MainActivity extends Activity { @Override protected void onCreate(Bundle b){ super.onCreate(b); } }\"}]}"}]}}]}
          
          """.trimIndent().toByteArray()
        ex.responseHeaders.add("Content-Type", "text/event-stream")
        ex.sendResponseHeaders(200, payload.size.toLong())
        ex.responseBody.use { it.write(payload) }
      }
      server.start()
      try {
        val base = "http://127.0.0.1:${server.address.port}"
        val client = AiProviderClient(geminiBaseUrl = "$base/v1beta")
        val engine = GeminiCodingEngine(com.example.ai.GeminiApiClient(), client)
        val blueprint =
          engine.generateSmartProjectBlueprint(
            provider = AiProviderKind.GOOGLE_GEMINI,
            apiKey = "AIzaTestKey",
            candidateModelIds = listOf("gemini-2.5-pro"),
            customBaseUrl = "",
            ideaPrompt = "Build a fast offline expense tracker in Java",
            preferredLanguage = ProgrammingLanguage.JAVA,
            minSdk = 24,
            compileSdk = 37,
            targetSdk = 36,
          ).getOrThrow()

        assertEquals("ExpenseBuddy", blueprint.name)
        assertEquals("com.samim.expensebuddy", blueprint.packageName)
        assertEquals(ProgrammingLanguage.JAVA, blueprint.language)
        assertEquals(37, blueprint.compileSdk)
        assertEquals(1, blueprint.initialFiles.size)

        val scaffolded =
          ProjectScaffolder.createProjectFiles(
            ProjectCreationConfig(
              name = blueprint.name,
              packageName = blueprint.packageName,
              applicationId = blueprint.applicationId,
              language = blueprint.language,
              template = blueprint.template,
              minSdk = blueprint.minSdk,
              compileSdk = blueprint.compileSdk,
              targetSdk = blueprint.targetSdk,
              initialFiles = blueprint.initialFiles,
            ),
          )
        val mainJava = scaffolded.first { it.relativePath == "app/src/main/java/com/samim/expensebuddy/MainActivity.java" }
        assertTrue(mainJava.content.contains("package com.samim.expensebuddy;"))
      } finally {
        server.stop(0)
      }
    }

  @Test
  fun `model ranker prefers fast flash model over heavy pro within same version and validator catches truncated or broken AI code`() {
    val models =
      listOf(
        com.example.ai.DiscoveredGeminiModel(
          id = "gemini-2.5-pro",
          fullName = "models/gemini-2.5-pro",
          displayName = "Gemini 2.5 Pro",
          description = "",
          version = "2.5",
          supportedGenerationMethods = listOf("generateContent"),
          inputTokenLimit = 1_000_000,
          outputTokenLimit = 65_536,
          supportsContentGeneration = true,
          isGeminiFamily = true,
          tierStatus = com.example.ai.ModelTierStatus.UNVERIFIED,
          isPreview = false,
          parsedVersion = com.example.ai.GeminiApiClient.parseModelVersion("gemini-2.5-pro"),
        ),
        com.example.ai.DiscoveredGeminiModel(
          id = "gemini-2.5-flash",
          fullName = "models/gemini-2.5-flash",
          displayName = "Gemini 2.5 Flash",
          description = "",
          version = "2.5",
          supportedGenerationMethods = listOf("generateContent"),
          inputTokenLimit = 1_000_000,
          outputTokenLimit = 65_536,
          supportsContentGeneration = true,
          isGeminiFamily = true,
          tierStatus = com.example.ai.ModelTierStatus.FREE_TIER_ELIGIBLE,
          isPreview = false,
          parsedVersion = com.example.ai.GeminiApiClient.parseModelVersion("gemini-2.5-flash"),
        ),
      )
    val ranked = com.example.ai.GeminiApiClient.filterAndRankTextChatModels(models)
    assertEquals("gemini-2.5-flash", ranked.first().id)

    val project =
      com.example.project.AndroidProject(
        id = "ai-val-test",
        name = "Demo",
        packageName = "com.demo.valtest",
        mode = ProjectMode.FULL_PROJECT,
        files =
          ProjectScaffolder.createProjectFiles(
            ProjectCreationConfig(
              name = "Demo",
              packageName = "com.demo.valtest",
              applicationId = "com.demo.valtest",
              language = ProgrammingLanguage.JAVA,
            ),
          ),
      )

    val badReport =
      AiCodeValidator.validateProposedChanges(
        project = project,
        changes =
          listOf(
            ProposedFileChange(
              relativePath = "app/src/main/java/com/demo/valtest/MainActivity.java",
              originalContent = null,
              proposedContent =
                "package com.demo.valtest;\nimport androidx.appcompat.app.AppCompatActivity;\nfun broken() {}\n// ... existing code ...\n",
              summary = "Broken AI output",
              kind = ChangeKind.MODIFIED,
            ),
          ),
      )
    assertFalse(badReport.isReadyToApply)
    assertTrue(badReport.errors.any { it.contains("truncated placeholder") })
    assertTrue(badReport.errors.any { it.contains("Kotlin syntax") })
    assertTrue(badReport.warnings.any { it.contains("androidx.appcompat") })
  }

  @Test
  fun `network health helper retries transient failures, formats diagnostics, and scaffolder auto-adds internet permissions`() =
    runBlocking {
      // 1. Offline interface diagnostic message
      val offlineMsg =
        com.example.network.NetworkHealthHelper.formatReadableNetworkError(
          error = java.net.UnknownHostException("api.github.com"),
          serviceName = "GitHub",
          hasInternetInterface = false,
        )
      assertTrue(offlineMsg.contains("No internet connection", ignoreCase = true))

      // 2. Online DNS diagnostic message
      val dnsMsg =
        com.example.network.NetworkHealthHelper.formatReadableNetworkError(
          error = java.net.UnknownHostException("api.github.com"),
          serviceName = "GitHub",
          hasInternetInterface = true,
        )
      assertTrue(dnsMsg.contains("DNS", ignoreCase = true))

      // 3. GitHubApiClient returns failure Result instead of throwing uncaught IOException
      val gh = GitHubApiClient(apiBaseUrl = "http://127.0.0.1:1")
      val ghCfg =
        GitHubConfig(
          personalAccessToken = "tok",
          repositoryOwner = "u",
          repositoryName = "r",
          branchName = "main",
        )
      val dispatchRes = gh.triggerWorkflowDispatch(ghCfg, "DemoApp")
      assertTrue(dispatchRes.isFailure)

      // 4. ProjectScaffolder auto-injects INTERNET & ACCESS_NETWORK_STATE when WebView/HTTP is used
      val baseFiles =
        ProjectScaffolder.createProjectFiles(
          ProjectCreationConfig(
            name = "WebDemo",
            packageName = "com.web.demo",
            applicationId = "com.web.demo",
            mode = ProjectMode.SINGLE_JAVA,
            language = ProgrammingLanguage.JAVA,
          ),
        ).map { f ->
          if (f.relativePath.endsWith("MainActivity.java")) {
            f.copy(
              content =
                "package com.web.demo;\nimport android.webkit.WebView;\npublic class MainActivity { WebView w; }",
            )
          } else {
            f
          }
        }
      val proj =
        com.example.project.AndroidProject(
          id = "net-perm-test",
          name = "WebDemo",
          packageName = "com.web.demo",
          mode = ProjectMode.SINGLE_JAVA,
          files = baseFiles,
        )
      val enriched = ProjectScaffolder.ensureNetworkPermissionsIfUsed(proj)
      val manifest =
        enriched.files.first { it.relativePath == "app/src/main/AndroidManifest.xml" }.content
      assertTrue(manifest.contains("android.permission.INTERNET"))
      assertTrue(manifest.contains("android.permission.ACCESS_NETWORK_STATE"))

      // 5. ProjectCreationConfig internet & cleartext flags configure manifest during creation
      val configuredFiles =
        ProjectScaffolder.createProjectFiles(
          ProjectCreationConfig(
            name = "NetReadyApp",
            packageName = "com.net.ready",
            applicationId = "com.net.ready",
            includeInternetPermission = true,
            allowCleartextTraffic = true,
          ),
        )
      val cfgManifest =
        configuredFiles.first { it.relativePath == "app/src/main/AndroidManifest.xml" }.content
      assertTrue(cfgManifest.contains("android.permission.INTERNET"))
      assertTrue(cfgManifest.contains("android.permission.ACCESS_NETWORK_STATE"))
      assertTrue(cfgManifest.contains("android:usesCleartextTraffic=\"true\""))
    }

  @Test
  fun `smart uploader parses standalone sources and zip with progress, backfills scaffold, and injects gson or json into any project`() =
    runBlocking {
      val context = ApplicationProvider.getApplicationContext<Context>()
      val repo = ProjectRepository(context)

      // 1. Standalone raw source files uploaded from My Files without directory hierarchy
      val rawSourceFiles =
        listOf(
          ProjectFile(
            relativePath = "MainActivity.kt",
            content =
              """
              package com.custom.uploaded
              import android.app.Activity
              import android.os.Bundle
              import android.webkit.WebView
              class MainActivity : Activity() {
                  override fun onCreate(savedInstanceState: Bundle?) {
                      super.onCreate(savedInstanceState)
                      val w = WebView(this)
                      setContentView(w)
                  }
              }
              """.trimIndent(),
          ),
          ProjectFile(
            relativePath = "strings.xml",
            content = "<resources><string name=\"app_name\">UploadedDemo</string></resources>",
          ),
          ProjectFile(
            relativePath = "activity_main.xml",
            content = "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\" android:layout_width=\"match_parent\" android:layout_height=\"match_parent\" />",
          ),
          ProjectFile(
            relativePath = "google-services.json",
            content = "{\"project_info\":{\"project_id\":\"demo-123\"}}",
          ),
          ProjectFile(
            relativePath = "feed_items.json",
            content = "[{\"id\":1,\"name\":\"Alpha\"}]",
          ),
        )

      val smartProject =
        com.example.project.SmartProjectImporter.buildSmartProject(
          fallbackName = "FallbackName",
          rawFiles = rawSourceFiles,
          externalProjectsRootDir = repo.externalProjectsRootDir,
          allocateFolderName = { repo.sanitizeFolderName(it) },
        )

      assertEquals("UploadedDemo", smartProject.name)
      assertEquals("com.custom.uploaded", smartProject.packageName)
      assertEquals(ProgrammingLanguage.KOTLIN, smartProject.programmingLanguage)
      assertTrue(smartProject.files.any { it.relativePath == "app/src/main/java/com/custom/uploaded/MainActivity.kt" })
      assertTrue(smartProject.files.any { it.relativePath == "app/src/main/res/layout/activity_main.xml" })
      assertTrue(smartProject.files.any { it.relativePath == "app/google-services.json" })
      assertTrue(smartProject.files.any { it.relativePath == "app/src/main/assets/feed_items.json" })
      // Backfilled missing core files + auto internet permission for WebView usage
      assertTrue(smartProject.files.any { it.relativePath == "app/build.gradle" })
      val autoManifest = smartProject.files.first { it.relativePath == "app/src/main/AndroidManifest.xml" }.content
      assertTrue(autoManifest.contains("android.permission.INTERNET"))
      assertTrue(ProjectScaffolder.validateProject(smartProject).isEmpty())

      // 2. Inject Gson dependency into both Groovy and Kotlin DSL projects (and confirm idempotence)
      val (withGsonGroovy, addedGroovy) =
        com.example.project.SmartProjectImporter.injectGsonDependency(smartProject, includeRetrofitGsonConverter = true)
      assertTrue(addedGroovy)
      val groovyGradle = withGsonGroovy.files.first { it.relativePath == "app/build.gradle" }.content
      assertTrue(groovyGradle.contains("com.google.code.gson:gson:2.11.0"))
      assertTrue(groovyGradle.contains("com.squareup.retrofit2:converter-gson:2.11.0"))

      val (_, addedAgain) =
        com.example.project.SmartProjectImporter.injectGsonDependency(withGsonGroovy, includeRetrofitGsonConverter = true)
      assertFalse("Duplicate Gson injection should be skipped cleanly", addedAgain)

      val ktsProject =
        withGsonGroovy.copy(
          files =
            listOf(
              ProjectFile(
                relativePath = "app/build.gradle.kts",
                content =
                  """
                  android { compileSdk = 36 }
                  dependencies {
                      implementation("androidx.core:core-ktx:1.15.0")
                  }
                  """.trimIndent(),
              ),
            ),
        )
      val (withGsonKts, addedKts) = com.example.project.SmartProjectImporter.injectGsonDependency(ktsProject)
      assertTrue(addedKts)
      assertTrue(
        withGsonKts.files.first { it.relativePath == "app/build.gradle.kts" }.content
          .contains("implementation(\"com.google.code.gson:gson:2.11.0\")"),
      )

      // 3. Add custom JSON file via SmartProjectImporter
      val withCustomJson =
        com.example.project.SmartProjectImporter.addOrReplaceJsonFile(
          project = withGsonGroovy,
          rawFileName = "users_config",
          jsonContent = "{\"role\":\"admin\"}",
          placeInAssets = true,
        )
      assertTrue(withCustomJson.files.any { it.relativePath == "app/src/main/assets/users_config.json" })

      // 4. Repository ZIP upload emits progress callbacks and persists into Projects list
      val zipBytes =
        ByteArrayOutputStream().use { bos ->
          java.util.zip.ZipOutputStream(bos).use { zos ->
            zos.putNextEntry(java.util.zip.ZipEntry("CoolArchive/app/src/main/java/com/zip/app/MainActivity.java"))
            zos.write("package com.zip.app;\npublic class MainActivity {}\n".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(java.util.zip.ZipEntry("CoolArchive/app/src/main/res/values/strings.xml"))
            zos.write("<resources><string name=\"app_name\">ZipUploadedApp</string></resources>".toByteArray())
            zos.closeEntry()
          }
          bos.toByteArray()
        }

      val progressStages = mutableListOf<Float>()
      val zipResult =
        repo.importProjectFromZipWithProgress(
          projectName = "CoolArchive",
          inputStream = zipBytes.inputStream(),
          estimatedTotalBytes = zipBytes.size.toLong(),
          onProgress = { progressStages.add(it.progress) },
        )
      assertTrue(zipResult.isSuccess)
      val uploadedProj = zipResult.getOrThrow()
      assertEquals("ZipUploadedApp", uploadedProj.name)
      assertEquals("com.zip.app", uploadedProj.packageName)
      assertTrue(progressStages.isNotEmpty())
      assertEquals(1f, progressStages.last(), 0.001f)
      assertTrue(repo.projects.value.any { it.id == uploadedProj.id && it.name == "ZipUploadedApp" })
    }
}
