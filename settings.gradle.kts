pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }
rootProject.name = "DataPulse"
include(":app")


gradle.beforeProject {
    println("::notice::DIAG project=" + name + " gradle=" + gradle.gradleVersion)
    System.getenv("GITHUB_STEP_SUMMARY")?.let { java.io.File(it).appendText("DIAG project=" + name + "\n") }
}
