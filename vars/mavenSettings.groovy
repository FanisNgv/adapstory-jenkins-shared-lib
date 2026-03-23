// mavenSettings.groovy
// Generates /root/.m2/settings.xml with Nexus + GitHub Packages auth.
// Credentials sourced via withAdapstoryCredentials (Vault → Jenkins fallback).
//
// Usage:
//   mavenSettings()

import ru.adapstory.jenkins.Constants

def call(Map config = [:]) {
    container('maven') {
        withAdapstoryCredentials('nexus') { nexusCreds ->
            withAdapstoryCredentials('github') { ghCreds ->
                def githubToken = ghCreds.packagesToken ?: ghCreds.token
                sh """
                    mkdir -p /root/.m2
                    cat > /root/.m2/settings.xml << 'SETTINGS'
<?xml version="1.0" encoding="UTF-8"?>
<settings>
  <servers>
    <server>
      <id>github</id>
      <username>adapstory</username>
      <password>${githubToken}</password>
    </server>
    <server>
      <id>nexus</id>
      <username>${nexusCreds.username}</username>
      <password>${nexusCreds.password}</password>
    </server>
    <server>
      <id>nexus-releases</id>
      <username>${nexusCreds.username}</username>
      <password>${nexusCreds.password}</password>
    </server>
    <server>
      <id>nexus-snapshots</id>
      <username>${nexusCreds.username}</username>
      <password>${nexusCreds.password}</password>
    </server>
    <server>
      <id>nexus-public</id>
      <username>${nexusCreds.username}</username>
      <password>${nexusCreds.password}</password>
    </server>
  </servers>
  <mirrors>
    <mirror>
      <id>nexus</id>
      <mirrorOf>central,jboss-public-repository</mirrorOf>
      <url>${Constants.NEXUS_INTERNAL}</url>
    </mirror>
  </mirrors>
</settings>
SETTINGS
                """
            }
        }
    }
}
