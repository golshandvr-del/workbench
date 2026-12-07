package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

/**
 * Project-aware GitHub Actions CI Workflow Generator (v5.5.0).
 *
 * Inspects real project workspace files to detect the project stack (Android Gradle,
 * Python, Node/Web, or Generic) and generates a clean, least-privilege, valid YAML
 * workflow (`.github/workflows/ci.yml`) that builds & tests the project remotely in
 * GitHub Actions (including Debug APK artifact upload for Android projects).
 */
enum class ProjectStack(val label: String) {
    ANDROID_GRADLE("Android (Gradle)"),
    PYTHON("Python"),
    NODE_WEB("Node.js / Web"),
    GENERIC("Generic Workspace"),
}

data class GeneratedCiWorkflow(
    val stack: ProjectStack,
    val relativePath: String,
    val yamlContent: String,
    val summary: String,
)

object CiWorkflowGenerator {
    const val DEFAULT_WORKFLOW_PATH = ".github/workflows/ci.yml"

    fun detectStack(workspaceFiles: List<String>): ProjectStack {
        val lower = workspaceFiles.map { it.replace('\\', '/').lowercase(Locale.US) }
        val hasGradle = lower.any {
            it.endsWith("build.gradle") || it.endsWith("build.gradle.kts") || it.endsWith("androidmanifest.xml")
        }
        if (hasGradle) return ProjectStack.ANDROID_GRADLE

        val hasNode = lower.any { it == "package.json" || it.endsWith("/package.json") }
        if (hasNode) return ProjectStack.NODE_WEB

        val hasPython = lower.any {
            it == "pyproject.toml" || it == "requirements.txt" || it.endsWith(".py")
        }
        if (hasPython) return ProjectStack.PYTHON

        return ProjectStack.GENERIC
    }

    fun generate(workspaceFiles: List<String>, projectName: String): GeneratedCiWorkflow {
        val stack = detectStack(workspaceFiles)
        val safeName = projectName.trim().replace(Regex("[^A-Za-z0-9 _.-]"), "").ifEmpty { "Workbench Project" }
        val yaml = when (stack) {
            ProjectStack.ANDROID_GRADLE -> androidWorkflow(safeName, workspaceFiles)
            ProjectStack.PYTHON -> pythonWorkflow(safeName)
            ProjectStack.NODE_WEB -> nodeWorkflow(safeName)
            ProjectStack.GENERIC -> genericWorkflow(safeName)
        }
        val summary = when (stack) {
            ProjectStack.ANDROID_GRADLE -> "Android CI workflow (JDK 17, unit tests, assembleDebug + APK artifact upload)"
            ProjectStack.PYTHON -> "Python CI workflow (Python 3.11, dependency install, unittest/pytest)"
            ProjectStack.NODE_WEB -> "Node.js CI workflow (Node 20, npm install, build & test)"
            ProjectStack.GENERIC -> "Generic CI workflow (repository checkout & structure verification)"
        }
        return GeneratedCiWorkflow(
            stack = stack,
            relativePath = DEFAULT_WORKFLOW_PATH,
            yamlContent = yaml,
            summary = summary,
        )
    }

    private fun androidWorkflow(name: String, files: List<String>): String {
        val gradleDir = files.firstOrNull { it.endsWith("gradlew") }
            ?.substringBeforeLast('/', "")
            .orEmpty()
        val workingDirLine = if (gradleDir.isNotEmpty()) "        working-directory: $gradleDir\n" else ""
        val apkGlob = if (gradleDir.isNotEmpty()) "$gradleDir/**/build/outputs/apk/debug/*.apk" else "**/build/outputs/apk/debug/*.apk"
        return """
name: CI — $name (Android)

on:
  push:
    branches: [ "**" ]
  workflow_dispatch:

permissions:
  contents: read

jobs:
  android-build:
    runs-on: ubuntu-latest
    steps:
      - name: Checkout repository
        uses: actions/checkout@v4

      - name: Set up JDK 17
        uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: "17"

      - name: Setup Gradle
        uses: gradle/actions/setup-gradle@v4

      - name: Run unit tests and assemble Debug APK
${workingDirLine}        run: |
          chmod +x ./gradlew
          ./gradlew testDebugUnitTest assembleDebug --no-daemon

      - name: Upload Debug APK artifact
        uses: actions/upload-artifact@v4
        with:
          name: debug-apk
          path: $apkGlob
          if-no-files-found: error
""".trimStart()
    }

    private fun pythonWorkflow(name: String): String = """
name: CI — $name (Python)

on:
  push:
    branches: [ "**" ]
  workflow_dispatch:

permissions:
  contents: read

jobs:
  python-test:
    runs-on: ubuntu-latest
    steps:
      - name: Checkout repository
        uses: actions/checkout@v4

      - name: Set up Python 3.11
        uses: actions/setup-python@v5
        with:
          python-version: "3.11"

      - name: Install dependencies
        run: |
          python -m pip install --upgrade pip
          if [ -f requirements.txt ]; then pip install -r requirements.txt; fi

      - name: Run tests
        run: |
          if command -v pytest >/dev/null 2>&1; then pytest -q; else python -m unittest discover -v; fi
""".trimStart()

    private fun nodeWorkflow(name: String): String = """
name: CI — $name (Node.js)

on:
  push:
    branches: [ "**" ]
  workflow_dispatch:

permissions:
  contents: read

jobs:
  node-build:
    runs-on: ubuntu-latest
    steps:
      - name: Checkout repository
        uses: actions/checkout@v4

      - name: Set up Node.js 20
        uses: actions/setup-node@v4
        with:
          node-version: "20"

      - name: Install dependencies
        run: npm install

      - name: Run tests
        run: npm test --if-present
""".trimStart()

    private fun genericWorkflow(name: String): String = """
name: CI — $name

on:
  push:
    branches: [ "**" ]
  workflow_dispatch:

permissions:
  contents: read

jobs:
  verify:
    runs-on: ubuntu-latest
    steps:
      - name: Checkout repository
        uses: actions/checkout@v4

      - name: Verify workspace files
        run: find . -maxdepth 3 -not -path '*/.*'
""".trimStart()
}
