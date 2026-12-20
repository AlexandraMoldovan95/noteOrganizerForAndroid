// Top-level build file where you can add configuration options common to all sub-projects/modules.

// The build tools' own libraries, raised past the versions with known
// vulnerabilities. They run only on the machine that builds the app and
// none of them reaches the APK; AGP 9.5.3 still asks for the older ones.
// The smallest fixed version of each, so the tools get as little change
// as possible. Drop a line once AGP asks for that version or newer
// (`gradlew buildEnvironment` shows what it asks for).
buildscript {
    dependencies {
        constraints {
            classpath("org.bouncycastle:bcprov-jdk18on:1.85")
            classpath("org.bouncycastle:bcpkix-jdk18on:1.85")
            classpath("org.bouncycastle:bcutil-jdk18on:1.85")
            classpath("com.google.guava:guava:33.7.2-jre")
            classpath("org.bitbucket.b_c:jose4j:0.9.6")
            classpath("org.jdom:jdom2:2.0.6.1")
            classpath("org.apache.commons:commons-lang3:3.18.0")
        }
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
