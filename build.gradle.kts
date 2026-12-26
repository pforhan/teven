// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    // Apply common plugins here, without versions (versions come from libs.versions.toml)
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.ktor) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.dokka) apply false
}

allprojects {
    group = "alphainterplanetary.teven"
    version = "0.0.1"

    repositories {
        mavenCentral()
    }
}

subprojects {
    apply(plugin = "org.jetbrains.dokka")

    // The Docker build pins JDK 21 (eclipse-temurin:21-jdk-jammy). Match it on
    // the host so a newer default JDK can't break the build: Kotlin 2.4.20
    // tops out at JVM 26, so under Homebrew's default JDK 27, compileJava
    // targets 27 while compileKotlin falls back to 26 and Gradle fails with
    // "Inconsistent JVM Target Compatibility". Pinning both to 21 makes the
    // host and container builds agree.
    plugins.withId("org.jetbrains.kotlin.jvm") {
        configure<org.gradle.api.plugins.JavaPluginExtension> {
            toolchain {
                languageVersion.set(org.gradle.jvm.toolchain.JavaLanguageVersion.of(21))
            }
        }
        configure<org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension> {
            compilerOptions {
                jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
            }
        }
    }
}

tasks.register("generateApiDocs") {
    group = "documentation"
    description = "Generates docs/API.md from docs/API_TEMPLATE.md and Dokka output."

    dependsOn(":backend:api:dokkaGfm")
    shouldRunAfter(":backend:api:dokkaGfm")

    val dokkaOutput = project(":backend:api").layout.buildDirectory.dir("dokka-gfm")
    val apiTemplate = rootProject.file("docs/API_TEMPLATE.md")
    val apiOutput = rootProject.file("docs/API.md")

    inputs.file(apiTemplate)
    inputs.dir(dokkaOutput)
    outputs.file(apiOutput)

    doLast {
        val dataModelMap = dokkaOutput.get().asFile.walk()
            .filter { it.isFile && it.name.endsWith(".md") }
            .sortedBy { it.path }
            .mapNotNull { file ->
                val line = file.readLines().find { it.startsWith("data class") || it.startsWith("enum class") }
                if (line != null) {
                    val cleanedLine = line.replace(Regex("\\[(.*?)\\]\\(.*?\\)"), "$1") // Remove markdown links
                    val classNameMatch = Regex("(data|enum) class (\\w+)").find(cleanedLine)
                    val className = classNameMatch?.groupValues?.get(2)
                    if (className != null) {
                        // link to class name and split each var into a new line
                        val formattedClass = cleanedLine
                            .replace("val", "\n  val")
                            .replace(" = null", "")
                            .replace("&lt;","<")
                            .replace("&gt;",">")
                            .replace(Regex("""(?<!\()\)"""), "\n)")
                        className to formattedClass
                    } else {
                        null
                    }
                } else {
                    null
                }
            }
            .associate { it }
            .toSortedMap()

        var templateContent = apiTemplate.readText()

        // Perform inline replacements
        dataModelMap.forEach { (modelName, modelDefinition) ->
            val regex = Regex("(?m)^([ \t]*)<!-- DATA_MODEL_${modelName} -->")
            templateContent = templateContent.replace(regex) { match ->
                val indent = match.groupValues[1]
                val indentedModel = modelDefinition.lineSequence().map { if (it.isBlank()) it else indent + it }.joinToString("\n")
                "${indent}```kotlin\n$indentedModel\n${indent}```"
            }
        }

        // Inject all models at the end
        val allModelsContent = dataModelMap.values.joinToString(separator = "\n\n")
        val finalContent = templateContent.replace(
            "<!-- INJECT_API_MODELS_HERE -->",
            "### Data Models\n\n```kotlin\n" + allModelsContent + "\n```"
        )
        apiOutput.writeText(finalContent)
    }
}
