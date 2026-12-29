plugins { kotlin("jvm") version "2.0.21" }
kotlin { jvmToolchain(21) }
val appSrc = rootDir.resolve("../../app/src/main/java").canonicalPath
sourceSets {
  main { kotlin.srcDirs(appSrc) }
  test { kotlin.srcDirs(rootDir.resolve("test").canonicalPath, rootDir.resolve("../bkjob/test").canonicalPath) }
}
dependencies {
  compileOnly("org.robolectric:android-all:15-robolectric-14663667-2")
  testImplementation("org.robolectric:android-all:15-robolectric-14663667-2")
  testImplementation("junit:junit:4.13.2")
}
tasks.test { testLogging { events("failed"); showStandardStreams = true }; outputs.upToDateWhen { false } }
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile> { compilerOptions { suppressWarnings.set(true) } }
