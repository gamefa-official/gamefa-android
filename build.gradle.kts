// (F246: LiteRT-LM is built with Kotlin 2.4: AGP's own compiler, 2.2, cannot read it)
buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.0")
    }
}

plugins {
    id("com.android.application") version "9.5.1" apply false
}
