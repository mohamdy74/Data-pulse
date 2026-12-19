pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }
rootProject.name = "DataPulse"
include(":app")

println("::notice::DIAG gradle=" + gradle.gradleVersion + " java=" + System.getProperty("java.version"))
gradle.buildFinished {
    result.failure?.let { f ->
        var c: Throwable? = f
        val sb = StringBuilder()
        while (c != null) { sb.append(c.javaClass.simpleName).append(": ").append(c.message).append(" || "); c = c.cause }
        val msg = "BUILDFAIL " + sb.toString().replace("\n", " | ").take(3000)
        println(msg)
        System.getenv("GITHUB_STEP_SUMMARY")?.let { java.io.File(it).appendText(msg + "\n") }
    }
}
