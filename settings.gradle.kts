pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }
rootProject.name = "DataPulse"
include(":app")





gradle.taskGraph.whenReady {
    allTasks.filter { it.path == ":app:parseDebugLocalResources" }.forEach { task ->
        val orig = task.actions.toList()
        task.actions.clear()
        task.doLast {
            try { orig.forEach { it.execute(task) } } catch (e: Exception) {
                var c: Throwable? = e; val sb = StringBuilder()
                while (c != null) { sb.append(c.javaClass.simpleName).append(": ").append(c.message).append(" || "); c = c.cause }
                println("::error::TASKFAIL " + sb.toString().replace("\n", " | ").take(3000))
                throw e
            }
        }
    }
}
