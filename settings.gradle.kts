pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }
rootProject.name = "DataPulse"
include(":app")



gradle.afterProject { println("::notice::DIAG afterProject " + name) }
gradle.projectsEvaluated { println("::notice::DIAG projectsEvaluated") }
gradle.taskGraph.whenReady { println("::notice::DIAG taskGraph " + allTasks.map { it.path }.joinToString(",")) }
