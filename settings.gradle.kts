pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }
rootProject.name = "DataPulse"
include(":app")
// Decode stable debug keystore before any project is configured, so AGP
// signing validation sees the final file (workflow-decode equivalent).
val ksB64 = java.io.File(rootDir, "app/debug.keystore.b64")
if (ksB64.exists()) {
    val bytes = java.util.Base64.getMimeDecoder().decode(ksB64.readBytes())
    java.io.File(rootDir, "app/debug.keystore").writeBytes(bytes)
    val homeKs = java.io.File(System.getProperty("user.home"), ".android/debug.keystore")
    homeKs.parentFile.mkdirs()
    homeKs.writeBytes(bytes)
}
