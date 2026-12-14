package com.example.project

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader

object ProjectScaffolder {

  fun createProjectFiles(
    appName: String,
    packageName: String,
    mode: ProjectMode,
    versionCode: Int = 1,
    versionName: String = "1.0.0",
    minSdk: Int = 24,
    targetSdk: Int = 35,
  ): List<ProjectFile> {
    val pkgPath = packageName.replace('.', '/')
    val mainJavaPath = "app/src/main/java/$pkgPath/MainActivity.java"
    val isSingle = mode == ProjectMode.SINGLE_JAVA

    val files =
      mutableListOf(
        ProjectFile(
          relativePath = mainJavaPath,
          content = generateMainActivityJava(appName, packageName, mode),
          isAutoManaged = false,
        ),
        ProjectFile(
          relativePath = "app/src/main/AndroidManifest.xml",
          content = generateManifestXml(packageName),
          isAutoManaged = isSingle,
        ),
        ProjectFile(
          relativePath = "app/src/main/res/layout/activity_main.xml",
          content = generateActivityMainXml(appName),
          isAutoManaged = isSingle,
        ),
        ProjectFile(
          relativePath = "app/src/main/res/values/strings.xml",
          content = generateStringsXml(appName),
          isAutoManaged = isSingle,
        ),
        ProjectFile(
          relativePath = "app/src/main/res/values/colors.xml",
          content = generateColorsXml(),
          isAutoManaged = isSingle,
        ),
        ProjectFile(
          relativePath = "app/src/main/res/values/themes.xml",
          content = generateThemesXml(),
          isAutoManaged = isSingle,
        ),
        ProjectFile(
          relativePath = "app/src/main/res/drawable/ic_launcher_background.xml",
          content = generateLauncherBgXml(),
          isAutoManaged = isSingle,
        ),
        ProjectFile(
          relativePath = "app/src/main/res/drawable/ic_launcher_foreground.xml",
          content = generateLauncherFgXml(),
          isAutoManaged = isSingle,
        ),
        ProjectFile(
          relativePath = "app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml",
          content = generateAdaptiveIconXml(),
          isAutoManaged = isSingle,
        ),
        ProjectFile(
          relativePath = "app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml",
          content = generateAdaptiveIconXml(),
          isAutoManaged = isSingle,
        ),
        ProjectFile(
          relativePath = "app/build.gradle",
          content = generateAppBuildGradle(packageName, versionCode, versionName, minSdk, targetSdk),
          isAutoManaged = isSingle,
        ),
        ProjectFile(
          relativePath = "build.gradle",
          content = generateRootBuildGradle(),
          isAutoManaged = isSingle,
        ),
        ProjectFile(
          relativePath = "settings.gradle",
          content = generateSettingsGradle(appName),
          isAutoManaged = isSingle,
        ),
        ProjectFile(
          relativePath = "gradle.properties",
          content = generateGradleProperties(),
          isAutoManaged = isSingle,
        ),
        ProjectFile(
          relativePath = "gradle/wrapper/gradle-wrapper.properties",
          content = generateGradleWrapperProperties(),
          isAutoManaged = isSingle,
        ),
      )

    if (mode == ProjectMode.FULL_PROJECT) {
      files.add(
        ProjectFile(
          relativePath = "app/src/main/java/$pkgPath/AppUtils.java",
          content = generateHelperJava(packageName),
          isAutoManaged = false,
        ),
      )
    }

    return files
  }

  /**
   * For Single Java Mode: guarantees all required Android manifest, Gradle, theme, launcher,
   * and resource files are generated and up-to-date around the user's MainActivity.java before
   * uploading to GitHub Actions.
   */
  fun ensureSingleJavaSupportFiles(project: AndroidProject): AndroidProject {
    if (project.mode != ProjectMode.SINGLE_JAVA) return project
    val scaffold =
      createProjectFiles(
        appName = project.name,
        packageName = project.packageName,
        mode = ProjectMode.SINGLE_JAVA,
        versionCode = project.versionCode,
        versionName = project.versionName,
        minSdk = project.minSdk,
        targetSdk = project.targetSdk,
      )
    val existingMain =
      project.files.firstOrNull { it.relativePath.endsWith("MainActivity.java") }
    val detectedPackage =
      existingMain?.let { extractPackageName(it.content) } ?: project.packageName
    val pkgPath = detectedPackage.replace('.', '/')
    val resolvedMainPath = "app/src/main/java/$pkgPath/MainActivity.java"

    val updatedScaffold =
      if (detectedPackage != project.packageName) {
        createProjectFiles(
          appName = project.name,
          packageName = detectedPackage,
          mode = ProjectMode.SINGLE_JAVA,
          versionCode = project.versionCode,
          versionName = project.versionName,
          minSdk = project.minSdk,
          targetSdk = project.targetSdk,
        )
      } else {
        scaffold
      }

    val merged =
      updatedScaffold.map { templateFile ->
        if (templateFile.relativePath == resolvedMainPath && existingMain != null) {
          existingMain.copy(relativePath = resolvedMainPath, isAutoManaged = false)
        } else {
          templateFile
        }
      }
    return project.copy(packageName = detectedPackage, files = merged)
  }

  fun extractPackageName(javaSource: String): String? {
    val match = Regex("""^\s*package\s+([a-zA-Z_][a-zA-Z0-9_.]*)\s*;""", RegexOption.MULTILINE)
      .find(javaSource)
    return match?.groupValues?.get(1)
  }

  /**
   * Validates project readiness before GitHub Actions upload.
   */
  fun validateProject(project: AndroidProject): List<String> {
    val errors = mutableListOf<String>()
    if (project.files.isEmpty()) {
      errors.add("Project contains no files.")
      return errors
    }
    val hasManifest = project.files.any { it.relativePath.endsWith("AndroidManifest.xml") }
    val hasAppGradle =
      project.files.any {
        it.relativePath == "app/build.gradle" || it.relativePath == "app/build.gradle.kts"
      }
    val javaFiles = project.files.filter { it.relativePath.endsWith(".java") }
    if (!hasManifest) errors.add("Missing app/src/main/AndroidManifest.xml")
    if (!hasAppGradle) errors.add("Missing app/build.gradle")
    if (javaFiles.isEmpty()) errors.add("Project has no Java source files.")

    for (file in project.files) {
      val diags = analyzeFile(file).filter { it.severity == DiagnosticSeverity.ERROR }
      for (d in diags.take(3)) {
        errors.add("${file.relativePath}:${d.line}: ${d.message}")
      }
    }
    return errors
  }

  /**
   * Static syntax analyzer for Java, XML, and Gradle files inside the editor.
   */
  fun analyzeFile(file: ProjectFile): List<CodeDiagnostic> {
    return when (file.language) {
      FileLanguage.JAVA -> analyzeJava(file.content)
      FileLanguage.XML -> analyzeXml(file.content)
      FileLanguage.GRADLE -> analyzeBraces(file.content)
      else -> emptyList()
    }
  }

  private fun analyzeJava(source: String): List<CodeDiagnostic> {
    val diagnostics = mutableListOf<CodeDiagnostic>()
    val lines = source.lines()
    if (source.isNotBlank() && !Regex("""^\s*package\s+[a-zA-Z0-9_.]+\s*;""", RegexOption.MULTILINE).containsMatchIn(source)) {
      diagnostics.add(CodeDiagnostic(1, "Missing package declaration", DiagnosticSeverity.WARNING))
    }
    diagnostics.addAll(analyzeBraces(source))

    // Check obvious missing semicolons on standalone statements (heuristic outside strings/comments)
    var inBlockComment = false
    lines.forEachIndexed { idx, rawLine ->
      val line = rawLine.trim()
      if (line.startsWith("/*")) inBlockComment = true
      if (inBlockComment) {
        if (line.contains("*/")) inBlockComment = false
        return@forEachIndexed
      }
      if (line.isEmpty() || line.startsWith("//") || line.startsWith("@") || line.startsWith("*")) {
        return@forEachIndexed
      }
      val stripped = line.substringBefore("//").trim()
      val needsSemi =
        (stripped.startsWith("import ") ||
          stripped.startsWith("package ") ||
          stripped.startsWith("return ") ||
          stripped.startsWith("throw ")) &&
          !stripped.endsWith(";") &&
          !stripped.endsWith("{")
      if (needsSemi) {
        diagnostics.add(CodeDiagnostic(idx + 1, "Expected ';' at end of statement", DiagnosticSeverity.ERROR))
      }
    }
    return diagnostics
  }

  private fun analyzeXml(source: String): List<CodeDiagnostic> {
    if (source.isBlank()) return listOf(CodeDiagnostic(1, "XML file is empty", DiagnosticSeverity.ERROR))
    return try {
      val factory = XmlPullParserFactory.newInstance()
      factory.isNamespaceAware = true
      val parser = factory.newPullParser()
      parser.setInput(StringReader(source))
      var event = parser.eventType
      while (event != XmlPullParser.END_DOCUMENT) {
        event = parser.next()
      }
      emptyList()
    } catch (e: Exception) {
      val lineMatch = Regex("""line[:\s#]+(\d+)""", RegexOption.IGNORE_CASE).find(e.message.orEmpty())
      val line = lineMatch?.groupValues?.get(1)?.toIntOrNull() ?: 1
      listOf(CodeDiagnostic(line, e.message?.substringBefore("\n") ?: "Malformed XML", DiagnosticSeverity.ERROR))
    }
  }

  private fun analyzeBraces(source: String): List<CodeDiagnostic> {
    val diagnostics = mutableListOf<CodeDiagnostic>()
    val stack = ArrayDeque<Pair<Char, Int>>()
    var line = 1
    var inString = false
    var inChar = false
    var inLineComment = false
    var inBlockComment = false
    var i = 0
    while (i < source.length) {
      val c = source[i]
      val next = source.getOrNull(i + 1)
      if (c == '\n') {
        line++
        inLineComment = false
        i++
        continue
      }
      if (inLineComment) {
        i++
        continue
      }
      if (inBlockComment) {
        if (c == '*' && next == '/') {
          inBlockComment = false
          i += 2
        } else {
          i++
        }
        continue
      }
      if (!inString && !inChar) {
        if (c == '/' && next == '/') {
          inLineComment = true
          i += 2
          continue
        }
        if (c == '/' && next == '*') {
          inBlockComment = true
          i += 2
          continue
        }
      }
      if (c == '"' && !inChar && source.getOrNull(i - 1) != '\\') {
        inString = !inString
      } else if (c == '\'' && !inString && source.getOrNull(i - 1) != '\\') {
        inChar = !inChar
      } else if (!inString && !inChar) {
        when (c) {
          '{', '(', '[' -> stack.addLast(c to line)
          '}', ')', ']' -> {
            val expected =
              when (c) {
                '}' -> '{'
                ')' -> '('
                else -> '['
              }
            if (stack.isEmpty() || stack.last().first != expected) {
              diagnostics.add(CodeDiagnostic(line, "Unmatched '$c'", DiagnosticSeverity.ERROR))
            } else {
              stack.removeLast()
            }
          }
        }
      }
      i++
    }
    for ((ch, openLine) in stack) {
      diagnostics.add(CodeDiagnostic(openLine, "Unclosed '$ch'", DiagnosticSeverity.ERROR))
    }
    return diagnostics
  }

  fun formatCode(content: String, language: FileLanguage, tabSize: Int = 4): String {
    val indentUnit = " ".repeat(tabSize)
    return when (language) {
      FileLanguage.JAVA, FileLanguage.GRADLE -> {
        var level = 0
        val out = mutableListOf<String>()
        for (raw in content.lines()) {
          val trimmed = raw.trim()
          if (trimmed.isEmpty()) {
            out.add("")
            continue
          }
          if (trimmed.startsWith("}")) {
            level = (level - 1).coerceAtLeast(0)
          }
          out.add(indentUnit.repeat(level) + trimmed)
          val opens = trimmed.count { it == '{' }
          val closes = trimmed.count { it == '}' }
          val net = opens - closes
          if (trimmed.startsWith("}")) {
            level = (level + (opens - (closes - 1))).coerceAtLeast(0)
          } else {
            level = (level + net).coerceAtLeast(0)
          }
        }
        out.joinToString("\n")
      }
      FileLanguage.XML -> {
        var level = 0
        val out = mutableListOf<String>()
        for (raw in content.lines()) {
          val trimmed = raw.trim()
          if (trimmed.isEmpty()) {
            out.add("")
            continue
          }
          if (trimmed.startsWith("</")) {
            level = (level - 1).coerceAtLeast(0)
          }
          out.add(indentUnit.repeat(level) + trimmed)
          val isSelfClosing = trimmed.endsWith("/>") || trimmed.startsWith("<?") || trimmed.startsWith("<!--")
          val isOpenAndCloseSameLine = trimmed.startsWith("<") && trimmed.contains("</")
          if (trimmed.startsWith("<") && !trimmed.startsWith("</") && !isSelfClosing && !isOpenAndCloseSameLine && !trimmed.endsWith("-->")) {
            level++
          }
        }
        out.joinToString("\n")
      }
      else -> content
    }
  }

  fun generateGitHubActionsWorkflowYaml(): String =
    """
    name: Nebula Cloud Android APK Build

    on:
      workflow_dispatch:
        inputs:
          project_name:
            description: 'Project Name'
            required: false
            default: 'NebulaApp'
          project_path:
            description: 'Project root subdirectory inside repository'
            required: false
            default: '.'

    jobs:
      build-apk:
        runs-on: ubuntu-latest
        steps:
          - name: Checkout repository
            uses: actions/checkout@v4

          - name: Set up JDK 17
            uses: actions/setup-java@v4
            with:
              java-version: '17'
              distribution: 'temurin'

          - name: Prepare Android SDK Licenses
            run: |
              if [ -n "${'$'}{ANDROID_HOME:-}" ] && [ -x "${'$'}ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" ]; then
                yes | "${'$'}ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --licenses >/dev/null 2>&1 || true
              fi

          - name: Setup Gradle
            uses: gradle/actions/setup-gradle@v4
            with:
              gradle-version: '8.9'

          - name: Build Debug APK
            working-directory: ${'$'}{{ inputs.project_path || '.' }}
            run: gradle assembleDebug --no-daemon --stacktrace

          - name: Upload APK Artifact
            uses: actions/upload-artifact@v4
            with:
              name: app-debug-apk
              path: ${'$'}{{ inputs.project_path || '.' }}/app/build/outputs/apk/debug/*.apk
              if-no-files-found: error
    """.trimIndent()

  private fun generateMainActivityJava(appName: String, packageName: String, mode: ProjectMode): String =
    """
    package $packageName;

    import android.app.Activity;
    import android.graphics.Color;
    import android.os.Bundle;
    import android.view.Gravity;
    import android.widget.Button;
    import android.widget.LinearLayout;
    import android.widget.TextView;

    public class MainActivity extends Activity {

        private int tapCount = 0;

        @Override
        protected void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            ${if (mode == ProjectMode.FULL_PROJECT) "setContentView(R.layout.activity_main);" else "buildDynamicUi();"}
        }

        ${if (mode == ProjectMode.FULL_PROJECT) {
      """
        @Override
        protected void onStart() {
            super.onStart();
            TextView title = findViewById(R.id.tvTitle);
            TextView status = findViewById(R.id.tvStatus);
            Button actionBtn = findViewById(R.id.btnAction);
            if (title != null) {
                title.setText("$appName");
            }
            if (actionBtn != null && status != null) {
                actionBtn.setOnClickListener(v -> {
                    tapCount++;
                    status.setText(AppUtils.formatLaunchStatus(tapCount));
                });
            }
        }
      """.trimIndent()
    } else {
      """
        private void buildDynamicUi() {
            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setGravity(Gravity.CENTER);
            root.setPadding(48, 48, 48, 48);
            root.setBackgroundColor(Color.parseColor("#0A0F1D"));

            TextView title = new TextView(this);
            title.setText("$appName");
            title.setTextSize(26f);
            title.setTextColor(Color.parseColor("#00FF9D"));
            title.setGravity(Gravity.CENTER);

            TextView subtitle = new TextView(this);
            subtitle.setText("Built in Java with Nebula IDE");
            subtitle.setTextSize(14f);
            subtitle.setTextColor(Color.parseColor("#B0C4DE"));
            subtitle.setPadding(0, 16, 0, 32);

            Button button = new Button(this);
            button.setText("Tap Counter: 0");
            button.setOnClickListener(v -> {
                tapCount++;
                button.setText("Tap Counter: " + tapCount);
            });

            root.addView(title);
            root.addView(subtitle);
            root.addView(button);
            setContentView(root);
        }
      """.trimIndent()
    }}
    }
    """.trimIndent()

  private fun generateHelperJava(packageName: String): String =
    """
    package $packageName;

    public final class AppUtils {
        private AppUtils() {}

        public static String formatLaunchStatus(int taps) {
            return "Interactive actions triggered: " + taps;
        }
    }
    """.trimIndent()

  private fun generateManifestXml(packageName: String): String =
    """
    <?xml version="1.0" encoding="utf-8"?>
    <manifest xmlns:android="http://schemas.android.com/apk/res/android">

        <application
            android:allowBackup="true"
            android:icon="@mipmap/ic_launcher"
            android:label="@string/app_name"
            android:roundIcon="@mipmap/ic_launcher_round"
            android:supportsRtl="true"
            android:theme="@style/Theme.NebulaApp">

            <activity
                android:name="$packageName.MainActivity"
                android:exported="true">
                <intent-filter>
                    <action android:name="android.intent.action.MAIN" />
                    <category android:name="android.intent.category.LAUNCHER" />
                </intent-filter>
            </activity>
        </application>

    </manifest>
    """.trimIndent()

  private fun generateActivityMainXml(appName: String): String =
    """
    <?xml version="1.0" encoding="utf-8"?>
    <LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
        android:layout_width="match_parent"
        android:layout_height="match_parent"
        android:background="#0A0F1D"
        android:gravity="center"
        android:orientation="vertical"
        android:padding="24dp">

        <TextView
            android:id="@+id/tvTitle"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:text="$appName"
            android:textColor="#00FF9D"
            android:textSize="26sp"
            android:textStyle="bold" />

        <TextView
            android:id="@+id/tvStatus"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:layout_marginTop="12dp"
            android:text="Ready for Java Android execution"
            android:textColor="#9BB2D1"
            android:textSize="14sp" />

        <Button
            android:id="@+id/btnAction"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:layout_marginTop="24dp"
            android:text="Run Action" />

    </LinearLayout>
    """.trimIndent()

  private fun generateStringsXml(appName: String): String =
    """
    <resources>
        <string name="app_name">$appName</string>
    </resources>
    """.trimIndent()

  private fun generateColorsXml(): String =
    """
    <?xml version="1.0" encoding="utf-8"?>
    <resources>
        <color name="primary">#00FF9D</color>
        <color name="secondary">#00E5FF</color>
        <color name="surface_dark">#0A0F1D</color>
    </resources>
    """.trimIndent()

  private fun generateThemesXml(): String =
    """
    <?xml version="1.0" encoding="utf-8"?>
    <resources>
        <style name="Theme.NebulaApp" parent="android:Theme.Material.NoActionBar">
            <item name="android:statusBarColor">#0A0F1D</item>
            <item name="android:navigationBarColor">#0A0F1D</item>
        </style>
    </resources>
    """.trimIndent()

  private fun generateLauncherBgXml(): String =
    """
    <?xml version="1.0" encoding="utf-8"?>
    <shape xmlns:android="http://schemas.android.com/apk/res/android"
        android:shape="rectangle">
        <solid android:color="#0A0F1D" />
    </shape>
    """.trimIndent()

  private fun generateLauncherFgXml(): String =
    """
    <?xml version="1.0" encoding="utf-8"?>
    <vector xmlns:android="http://schemas.android.com/apk/res/android"
        android:width="108dp"
        android:height="108dp"
        android:viewportWidth="108"
        android:viewportHeight="108">
        <path
            android:fillColor="#00FF9D"
            android:pathData="M42,32L24,54L42,76L48,70L34,54L48,38Z" />
        <path
            android:fillColor="#00E5FF"
            android:pathData="M66,32L84,54L66,76L60,70L74,54L60,38Z" />
    </vector>
    """.trimIndent()

  private fun generateAdaptiveIconXml(): String =
    """
    <?xml version="1.0" encoding="utf-8"?>
    <adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
        <background android:drawable="@drawable/ic_launcher_background" />
        <foreground android:drawable="@drawable/ic_launcher_foreground" />
    </adaptive-icon>
    """.trimIndent()

  private fun generateAppBuildGradle(
    packageName: String,
    versionCode: Int,
    versionName: String,
    minSdk: Int,
    targetSdk: Int,
  ): String =
    """
    plugins {
        id 'com.android.application'
    }

    android {
        namespace '$packageName'
        compileSdk $targetSdk

        defaultConfig {
            applicationId "$packageName"
            minSdk $minSdk
            targetSdk $targetSdk
            versionCode $versionCode
            versionName "$versionName"
        }

        buildTypes {
            release {
                minifyEnabled false
            }
        }

        compileOptions {
            sourceCompatibility JavaVersion.VERSION_17
            targetCompatibility JavaVersion.VERSION_17
        }
    }

    dependencies {
    }
    """.trimIndent()

  private fun generateRootBuildGradle(): String =
    """
    plugins {
        id 'com.android.application' version '8.7.2' apply false
    }
    """.trimIndent()

  private fun generateSettingsGradle(appName: String): String =
    """
    pluginManagement {
        repositories {
            google()
            mavenCentral()
            gradlePluginPortal()
        }
    }
    dependencyResolutionManagement {
        repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
        repositories {
            google()
            mavenCentral()
        }
    }
    rootProject.name = "${appName.replace("\"", "")}"
    include ':app'
    """.trimIndent()

  private fun generateGradleProperties(): String =
    """
    org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8
    android.useAndroidX=true
    android.nonTransitiveRClass=true
    """.trimIndent()

  private fun generateGradleWrapperProperties(): String =
    """
    distributionBase=GRADLE_USER_HOME
    distributionPath=wrapper/dists
    distributionUrl=https\://services.gradle.org/distributions/gradle-8.9-bin.zip
    zipStoreBase=GRADLE_USER_HOME
    zipStorePath=wrapper/dists
    """.trimIndent()
}
