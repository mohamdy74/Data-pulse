pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }
rootProject.name = "DataPulse"
include(":app")




gradle.taskGraph.whenReady {
    allTasks.forEach { task -> task.doFirst { println("::notice::TASK " + task.path) } }
}
