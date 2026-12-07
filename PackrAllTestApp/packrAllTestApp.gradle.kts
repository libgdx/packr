/*
 * Copyright 2020 See AUTHORS file
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

import com.libgdx.gradle.gitHubRepositoryForPackr
import org.apache.tools.ant.taskdefs.condition.Os
import org.apache.tools.ant.taskdefs.condition.Os.FAMILY_MAC
import org.apache.tools.ant.taskdefs.condition.Os.FAMILY_UNIX
import org.apache.tools.ant.taskdefs.condition.Os.FAMILY_WINDOWS
import org.apache.tools.ant.taskdefs.condition.Os.isFamily
import org.gradle.process.ExecOperations
import java.io.ByteArrayOutputStream
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.*
import java.util.concurrent.CopyOnWriteArrayList
import javax.inject.Inject

group = rootProject.group
version = rootProject.version

plugins {
   application
}

/**
 * Gives build script code access to [ExecOperations], replacing `Project.exec`, which Gradle 9 removed.
 */
abstract class ExecOperationsHolder @Inject constructor(val execOperations: ExecOperations)

val execOperations: ExecOperations = objects.newInstance<ExecOperationsHolder>().execOperations

repositories {
   mavenCentral()
   gitHubRepositoryForPackr(project)

   for (repositoryIndex in 0..10) {
      if (project.hasProperty("maven.repository.url.$repositoryIndex") && project.findProperty("maven.repository.isdownload.$repositoryIndex")
            .toString()
            .toBoolean()) {
         maven {
            url = uri(project.findProperty("maven.repository.url.$repositoryIndex") as String)
            if (project.hasProperty("maven.repository.username.$repositoryIndex")) {
               credentials {
                  username = project.findProperty("maven.repository.username.$repositoryIndex") as String
                  password = project.findProperty("maven.repository.password.$repositoryIndex") as String
               }
            }
         }
      }
   }
}

buildscript {
   dependencies {
      classpath("com.google.guava:guava:33.8.0-jre")
   }
}

java {
   toolchain {
      languageVersion = JavaLanguageVersion.of(21)
   }
}

// The test app runs inside every bundled JRE, including Java 8, so its bytecode must stay at Java 8
tasks.named<JavaCompile>(JavaPlugin.COMPILE_JAVA_TASK_NAME) {
   options.release = 8
   // Java 8 is intentionally targeted, so don't warn that it's obsolete
   options.compilerArgs.add("-Xlint:-options")
}

/**
 * Configuration for consuming all the artifacts produced by TestAppJreDist
 */
val jdksAndJresFromJreDist: NamedDomainObjectProvider<Configuration> = configurations.register("jdksAndJresFromJreDist")

/**
 * The configuration for depending on the Packr Launcher executables
 */
val packrAllArchive: NamedDomainObjectProvider<Configuration> = configurations.register("packrAllArchive")
dependencies {
   // logging
   val log4jVersion = "2.26.1"
   implementation("org.slf4j:slf4j-api:2.0.20")
   runtimeOnly("org.apache.logging.log4j:log4j-slf4j2-impl:$log4jVersion")
   runtimeOnly("org.apache.logging.log4j:log4j-core:$log4jVersion")

   add(packrAllArchive.name, project(":Packr", "packrAll"))

   add(jdksAndJresFromJreDist.name, project(":TestAppJreDist", "jdksAndCurrentPlatformJlinkedJres"))
}

application {
   mainClass.set("com.badlogicgames.packrtestapp.PackrAllTestApplication")
}

/**
 * Creates the Jar for this application
 */
val jarTask: TaskProvider<Jar> = tasks.named<Jar>(JavaPlugin.JAR_TASK_NAME) {
   manifest {
      attributes["Main-Class"] = application.mainClass.get()
   }
}

tasks.withType(Test::class).configureEach {
   useJUnitPlatform()
}

/**
 * Creates build/testApp directory with all the content that will be distributed/published to distribution platforms such as Steam.
 */
val createTestDirectory: TaskProvider<Task> = tasks.register("createTestDirectory") {
   dependsOn(configurations[JavaPlugin.RUNTIME_CLASSPATH_CONFIGURATION_NAME])
   dependsOn(jarTask)
   dependsOn(packrAllArchive)
   dependsOn(jdksAndJresFromJreDist)

   val outputDirectoryPath = layout.buildDirectory.get().asFile.toPath().resolve("testApp")
   outputs.dir(outputDirectoryPath.toFile())

   inputs.files(configurations[JavaPlugin.RUNTIME_CLASSPATH_CONFIGURATION_NAME])
   inputs.files(packrAllArchive)
   inputs.dir(jarTask.get().destinationDirectory)

   doFirst {
      configurations[JavaPlugin.RUNTIME_CLASSPATH_CONFIGURATION_NAME].resolve().forEach {
         logger.info("runtime classpath=$it")
      }
   }

   doLast {
      val jvmArchivesToRunPackrOn = CopyOnWriteArrayList<Path>()
      jdksAndJresFromJreDist.get().resolve().parallelStream().forEach {
         val path = it.toPath()
         if (Files.isSameFile(jdkArchiveDirectory, path)) return@forEach
         val pathnameLowerCase = path.fileName.toString().lowercase()
         if (!(pathnameLowerCase.endsWith(".zip") || pathnameLowerCase.endsWith(".gz")) || !pathnameLowerCase.contains("jdk")) {
            logger.info("Skipping path=$path in jdksAndJresFromJreDist")
            return@forEach
         }
         jvmArchivesToRunPackrOn.add(path)
      }
      // Sequential because Gradle's ExecOperations can't be called from non-Gradle threads such as a parallel stream's
      jvmArchivesToRunPackrOn.forEach { path ->
         logger.info("Running packr against $path")
         val fileNameNoExtension = path.fileName.toString().substring(0, path.fileName.toString().indexOf('.'))
         // Add the Ä to test unicode paths
         val packrOutputDirectory = outputDirectoryPath.resolve("${fileNameNoExtension}Ä")
         val osFamily = when {
            fileNameNoExtension.contains("linux") -> FAMILY_UNIX
            fileNameNoExtension.contains("mac") -> FAMILY_MAC
            fileNameNoExtension.contains("windows") -> FAMILY_WINDOWS
            else -> throw GradleException("Not sure how to test $path from ${project(":TestAppJreDist").name}")
         }
         createPackrContent(path, osFamily, packrOutputDirectory)

         if (isFamily(FAMILY_UNIX)) {
            Files.walkFileTree(packrOutputDirectory, object : SimpleFileVisitor<Path>() {
               override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                  if (file.fileName.toString() == "java") {
                     execOperations.exec {
                        executable = "chmod"
                        args("+x")
                        args(file.toAbsolutePath().toString())
                     }
                  }
                  return super.visitFile(file, attrs)
               }
            })
         }

         // Execute each generated packr bundle that is compatible with the current OS
         if (isFamily(osFamily) && !(isFamily(FAMILY_MAC) && Objects.equals(osFamily, FAMILY_UNIX))) {
            logger.info("Executing packr in ${packrOutputDirectory.toAbsolutePath()}")
            val standardOutputCapture = ByteArrayOutputStream()
            val errorOutputCapture = ByteArrayOutputStream()
            val execResult = execOperations.exec {
               workingDir = packrOutputDirectory.toFile()
               environment("PATH", "")
               environment("LD_LIBRARY_PATH", "")
               @Suppress("SpellCheckingInspection") environment("DYLD_LIBRARY_PATH", "")

               // run packr exe
               executable = if (isFamily(FAMILY_MAC)) {
                  workingDir.toPath().resolve("Contents").resolve("MacOS").resolve("PackrAllTestAppÄ").toAbsolutePath().toString()
               } else {
                  workingDir.toPath().resolve("PackrAllTestAppÄ").toAbsolutePath().toString()
               }
               args("-c")
               args("--verbose")
               args("--")

               standardOutput = standardOutputCapture
               errorOutput = errorOutputCapture
               isIgnoreExitValue = true
            }
            val outputAsString = standardOutputCapture.toByteArray().toString(Charsets.UTF_8)
            logger.info("Captured standard output:\n$outputAsString")
            val errorAsString = errorOutputCapture.toByteArray().toString(Charsets.UTF_8)
            logger.info("Captured error output:\n$errorAsString")

            if (!outputAsString.contains("Hello world!")) {
               throw GradleException("Packr bundle in $packrOutputDirectory didn't execute properly, output did not contain hello world")
            }
            if (!outputAsString.contains("Loaded resource line: My resource!")) {
               throw GradleException("Packr bundle in $packrOutputDirectory didn't execute properly, output did not contain My resource!")
            }
            if (!outputAsString.contains("Received uncaught exception")) {
               throw GradleException("Packr bundle in $packrOutputDirectory didn't catch an unchecked exception with setDefaultUncaughtExceptionHandler")
            }
            if (!outputAsString.contains("Testing uncaught exception handler.")) {
               throw GradleException("Packr bundle in $packrOutputDirectory didn't throw \"Testing uncaught exception handler.\"")
            }
            val javaMajorVersion = getJavaMajorVersion(path)
            if (isUsingZgc(javaMajorVersion) && !outputAsString.contains("Using The Z Garbage Collector")) {
               throw GradleException("Packr bundle in $packrOutputDirectory didn't execute using the Z garbage collector")
            }
            // Only JREs with a "release" file are detected, which excludes the Java 8 JDK whose nested jre directory is bundled
            if (javaMajorVersion >= 11 && !outputAsString.contains("Detected Java major version $javaMajorVersion ")) {
               throw GradleException("Packr launcher in $packrOutputDirectory didn't detect Java version $javaMajorVersion")
            }
            if (minimizeJreProfile(path) != null) {
               val bundledJrePath = packrOutputDirectory.resolve(if (isFamily(FAMILY_MAC)) "Contents/Resources" else ".").resolve("jre/123456Ä")
               val releaseFileContent = Files.readString(bundledJrePath.resolve("release"))
               if (Files.exists(bundledJrePath.resolve("jmods")) || releaseFileContent.contains("jdk.compiler") || !releaseFileContent.contains("java.desktop")) {
                  throw GradleException("Packr didn't minimize the JDK in $bundledJrePath with jlink, its release file is:\n$releaseFileContent")
               }
            }
            if (errorAsString.contains("A restricted method in java.lang.System has been called")) {
               throw GradleException("Packr bundle in $packrOutputDirectory printed a native access warning, --enable-native-access wasn't applied")
            }
            if (!errorAsString.contains("Runtime Environment")) {
               throw GradleException("Packr bundle in $packrOutputDirectory didn't print java information to error output.")
            }
            execResult.assertNormalExitValue()
         }
      }
   }
}

tasks.named("check") {
   dependsOn(createTestDirectory)
}

/**
 * Parses the Java major version from a Temurin archive name such as OpenJDK21U-jlink-jre_x64_linux_hotspot_21.tar.gz, or 0 if it isn't recognized.
 */
fun getJavaMajorVersion(jvmArchivePath: Path): Int =
   Regex("openjdk(\\d+)u", RegexOption.IGNORE_CASE).find(jvmArchivePath.fileName.toString())?.groupValues?.get(1)?.toInt() ?: 0

/**
 * Full JDKs for Java 21+ are minimized by Packr with jlink, testing both profiles. Returns null for archives that shouldn't be minimized.
 */
fun minimizeJreProfile(jvmArchivePath: Path): String? {
   val javaMajorVersion = getJavaMajorVersion(jvmArchivePath)
   return when {
      !jvmArchivePath.fileName.toString().contains("-jdk_") || javaMajorVersion < 21 -> null
      javaMajorVersion == 21 -> "soft"
      else -> "hard"
   }
}

/**
 * Bundles for the newest Java versions are tested with ZGC so that the launcher's version specific ZGC options get exercised.
 */
fun isUsingZgc(javaMajorVersion: Int): Boolean = javaMajorVersion >= 21

/**
 * Gradle property specifying where the JDK archives directory is
 */
val jdkArchiveProperty: String? = findProperty("jdk.archive.directory") as String?

/**
 * Path to a directory containing any number of JDK archives to test.
 */
val jdkArchiveDirectory: Path = if (jdkArchiveProperty == null) {
   Paths.get(System.getProperty("java.io.tmpdir")).resolve(System.getProperty("user.name")).resolve("jdk-archives")
} else {
   Paths.get(jdkArchiveProperty)
}

/**
 * The Java 21 launcher used to run the Packr jar
 */
val packrJavaLauncher: Provider<JavaLauncher> = javaToolchains.launcherFor {
   languageVersion = JavaLanguageVersion.of(21)
}

/**
 *  Run libGdx Packr which creates minimized JREs and platform specific executables for running PackrAllTestApp.
 *  @param osFamily The OS to generate Packr files for. Either [Os.FAMILY_MAC], [Os.FAMILY_UNIX], or [Os.FAMILY_WINDOWS]
 *  @param destination The directory to write the files in
 *
 */
fun createPackrContent(jdkPath: Path, osFamily: String, destination: Path) {
   project.delete(destination.toFile())
   execOperations.exec {
      executable = packrJavaLauncher.get().executablePath.asFile.absolutePath

      args("-jar")
      args(packrAllArchive.get().resolve().first().absolutePath)

      when (osFamily) {
         FAMILY_MAC -> {
            args("--platform")
            args("mac")
         }
         FAMILY_UNIX -> {
            args("--platform")
            args("linux64")
         }
         FAMILY_WINDOWS -> {
            args("--platform")
            args("windows64")
         }
      }
      args("--jdk")
      args(jdkPath.toFile())
      args("--executable")
      // Tests unicode file name for default configuration PackrAllTestAppÄ.json.
      args("PackrAllTestAppÄ")
      // Tests a custom jre path.
      args("--jrePath")
      args("jre/123456Ä/")
      args("--classpath")
      Files.walk(jarTask.get().destinationDirectory.asFile.get().toPath()).use { pathStream ->
         pathStream.forEach { path ->
            if (Files.isSameFile(jarTask.get().destinationDirectory.asFile.get().toPath(), path)) return@forEach
            args(path.toAbsolutePath().toString())
         }
      }
      configurations[JavaPlugin.RUNTIME_CLASSPATH_CONFIGURATION_NAME].resolve().forEach {
         args(it.absolutePath)
      }
      args("--resources")
      args(projectDir.toPath().resolve("application-resources").toAbsolutePath().toString())

      args("--mainclass")
      args("com.badlogicgames.packrtestapp.PackrAllTestApplication")
      args("--vmargs")
      args("Xms64M")
      args("--vmargs")
      args("Xmx128M")
      args("--vmargs")
      args("Dsun.java2d.noddraw=true")
      args("--vmargs")
      args("Djava.awt.headless=true")
      args("--vmargs")
      args("XstartOnFirstThread")
      minimizeJreProfile(jdkPath)?.let { profile ->
         args("--minimizejre")
         args(profile)
      }
      if (isUsingZgc(getJavaMajorVersion(jdkPath))) {
         args("--useZgcIfSupportedOs")
         args("--vmargs")
         args("Xlog:gc")
      }
      args("--output")
      args(destination.toAbsolutePath().toString())
   }
}
