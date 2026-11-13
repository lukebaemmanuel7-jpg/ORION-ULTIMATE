pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); maven { url = uri("https://maven.wso2.org/nexus/content/groups/public/"); content { includeGroup("com.tom-roush") } }; mavenCentral() } }
rootProject.name = "ORION-ULTIMATE"
include(":android-app:app")
